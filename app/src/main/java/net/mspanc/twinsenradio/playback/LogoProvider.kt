package net.mspanc.twinsenradio.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import net.mspanc.twinsenradio.R
import net.mspanc.twinsenradio.data.Station
import net.mspanc.twinsenradio.data.StationRepository
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Serves station logos under a **stable** `content://.../logo/<id>` address.
 *
 * Why this exists at all: logos used to go to Android Auto as
 * `android.resource://net.mspanc.twinsenradio/2131165359`. That kind of
 * address embeds a numeric resource ID, and that ID changes on almost every
 * app rebuild - adding a single file to res/drawable is enough. Android Auto
 * caches downloaded artwork by address, so after an update the same number
 * would already point to a different station, and the head unit would draw
 * the logo from its own cache - hence "RMF FM" appearing under Radio Nowy
 * Swiat's logo.
 *
 * Here the address describes the station, not the resource, so it's stable
 * across versions. The resource number is appended as a `?v=` parameter, so
 * that when the artwork itself is swapped (same station ID, different file)
 * the cache is invalidated exactly once.
 */
class LogoProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    /** A presenter's photo is a JPEG - see [OnAirGuide]; everything else here is rendered to PNG. */
    override fun getType(uri: Uri): String =
        if (uri.getQueryParameter(PARAM_PATH)?.endsWith(".jpg") == true) "image/jpeg" else "image/png"

    /**
     * We hand back the image from a cached file rather than a pipe: readers
     * on the other side (Android Auto, Glide) can query the size and seek,
     * which a pipe doesn't support.
     */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val context = context ?: return null
        val file = renderToCache(context, uri) ?: return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val context = context ?: return null
        val file = renderToCache(context, uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(
                columns.map { column ->
                    when (column) {
                        OpenableColumns.DISPLAY_NAME -> file.name
                        OpenableColumns.SIZE -> file.length()
                        else -> null
                    }
                }.toTypedArray()
            )
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0

    /**
     * Turns a resource into a PNG file. We render once - subsequent reads
     * come from disk, and since the file name contains the resource number,
     * a rebuild produces a new file.
     */
    private fun renderToCache(context: Context, uri: Uri): File? = runCatching {
        // The user's own custom artwork already sits ready in the app's
        // directory - there's nothing to render, just hand it back.
        if (uri.pathSegments.firstOrNull() == "custom") {
            val path = uri.getQueryParameter(PARAM_PATH) ?: return@runCatching null
            return@runCatching servable(context, File(path))
        }
        if (uri.pathSegments.firstOrNull() == "muted") return@runCatching renderMuted(context, uri)
        val resId = uri.getQueryParameter(PARAM_VERSION)?.toIntOrNull()
            ?: R.drawable.logo_placeholder
        val dir = File(context.cacheDir, "logo").apply { mkdirs() }
        val file = File(dir, "${uri.lastPathSegment}-$resId.png")
        if (file.exists() && file.length() > 0) return@runCatching file

        val bitmap = resourceBitmap(context, resId) ?: return@runCatching null
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        file
    }.onFailure { Log.w(TAG, "nie udalo sie przygotowac logo dla $uri: ${it.message}") }
        .getOrNull()

    /**
     * [file], if it lies in one of the directories that hold pictures - and
     * nothing otherwise.
     *
     * The provider is exported (Android Auto must read it) and the path comes
     * from the address, so whoever builds the address chooses the file. Before
     * this check any app on the phone could have asked for
     * `custom/x?p=/data/user/0/net.mspanc.twinsenradio/shared_prefs/twinsen_radio.xml`
     * and been handed the settings. Canonical paths, so `..` cannot climb out.
     */
    private fun servable(context: Context, file: File): File? {
        val target = file.canonicalFile
        val allowed = listOf(
            File(context.filesDir, "logo-custom"),
            File(context.filesDir, "onair"),
            File(context.filesDir, "standby"),
            File(context.cacheDir, "covers")
        ).map { it.canonicalFile }
        if (allowed.none { target.parentFile == it }) {
            Log.w(TAG, "odmowa: ${file.path} nie lezy w zadnym katalogu z obrazkami")
            return null
        }
        return target.takeIf { it.isFile }
    }

    private fun resourceBitmap(context: Context, resId: Int): Bitmap? {
        val drawable = ContextCompat.getDrawable(context, resId) ?: return null
        return (drawable as? BitmapDrawable)?.bitmap ?: run {
            Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { bmp ->
                drawable.setBounds(0, 0, SIZE, SIZE)
                drawable.draw(Canvas(bmp))
            }
        }
    }

    /**
     * The station's logo faded back, for the head unit - see [mutedUriFor].
     *
     * Faded by alpha rather than towards a colour: the phone's screens fade the
     * view, over a background that is dark or light with the system theme, and
     * a transparent picture lands on the head unit's background the same way.
     *
     * A remote logo is fetched here, once - the head unit reads this on a
     * binder thread, and the result is kept on disk under its source.
     */
    private fun renderMuted(context: Context, uri: Uri): File? {
        val src = uri.getQueryParameter(PARAM_SRC) ?: return null
        val dir = File(context.cacheDir, "logo").apply { mkdirs() }
        val file = File(dir, "muted-${Integer.toHexString(src.hashCode())}.png")
        if (file.exists() && file.length() > 0) return file

        val source = Uri.parse(src)
        val own = when (source.scheme) {
            "file" -> BitmapFactory.decodeFile(source.path)
            "http", "https" -> download(src)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            else -> resourceBitmap(context, source.schemeSpecificPart.toIntOrNull() ?: R.drawable.logo_placeholder)
        }
        // An unreadable logo - a favicon.ico, which Android can't decode - is
        // shown as the placeholder unfaded too, so the faded one follows suit.
        if (own == null) Log.w(TAG, "wyblakle logo: nie da sie odczytac $src, zastepcze")
        val logo = own ?: resourceBitmap(context, R.drawable.logo_placeholder) ?: return null

        val faded = Bitmap.createBitmap(logo.width, logo.height, Bitmap.Config.ARGB_8888)
        Canvas(faded).drawBitmap(logo, 0f, 0f, Paint().apply { alpha = (MUTED_ALPHA * 255).toInt() })
        val tmp = File(dir, file.name + ".tmp")
        tmp.outputStream().use { faded.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(file)
        return file
    }

    private fun download(url: String): ByteArray? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", StationRepository.USER_AGENT)
        }
        try {
            if (conn.responseCode !in 200..299) null else conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    companion object {
        private const val TAG = "LogoProvider"
        private const val PARAM_VERSION = "v"
        private const val PARAM_PATH = "p"
        private const val PARAM_SRC = "src"
        private const val SIZE = 512

        /**
         * How far a logo is faded when nothing plays - the same on the phone's
         * screens, which fade the view by it, and on the head unit, which gets
         * [mutedUriFor].
         */
        const val MUTED_ALPHA = 0.3f

        /**
         * The station's logo faded back, as a picture the head unit can fetch.
         *
         * @param source where the logo itself is: a `file://` custom logo, an
         *   http(s) one from the catalogue, or `res:<id>` for a bundled one. It
         *   is the whole cache key - a new logo is a new address, and the head
         *   unit's cache lets go of the old one.
         */
        fun mutedUriFor(context: Context, station: Station, source: Uri): Uri =
            Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath("muted")
                .appendPath(station.id)
                .appendQueryParameter(PARAM_SRC, source.toString())
                .build()

        /** Must match android:authorities in the manifest. */
        fun authority(context: Context): String = "${context.packageName}.logos"

        /**
         * @param resId the resource number from this version of the app -
         *   included in the address solely to invalidate the cache when the
         *   artwork is swapped.
         */
        fun uriFor(context: Context, station: Station, resId: Int): Uri =
            build(context, "logo", station.id, resId)

        /**
         * Address of a button icon in Android Auto. The reason is the same as
         * for the logo, just the symptom differs: buttons used to get a
         * resource number, and the head unit remembers the icon it drew under
         * that number. After an app rebuild the numbers shift (adding a
         * single file to res/drawable is enough), and where a filled star
         * should be, whatever previously had that number would show up
         * instead - an empty star, or even a plain square.
         */
        fun iconUri(context: Context, name: String, resId: Int): Uri =
            build(context, "icon", name, resId)

        /**
         * Artwork uploaded by the user. The file's modification time is
         * included in the address, so that replacing the logo invalidates
         * what the head unit has cached.
         */
        fun customUriFor(context: Context, station: Station, file: File): Uri =
            fileUri(context, station.id, file)

        /**
         * Any picture the app keeps in its own directory - a custom logo, a
         * presenter's photo - under a name of its own, with the file's
         * modification time to invalidate what the head unit cached.
         */
        fun fileUri(context: Context, name: String, file: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath("custom")
                .appendPath(name)
                .appendQueryParameter(PARAM_PATH, file.absolutePath)
                .appendQueryParameter(PARAM_VERSION, file.lastModified().toString())
                .build()

        private fun build(context: Context, kind: String, name: String, resId: Int): Uri =
            Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath(kind)
                .appendPath(name)
                .appendQueryParameter(PARAM_VERSION, resId.toString())
                .build()
    }
}
