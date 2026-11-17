package net.mspanc.twinsenradio.playback

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import net.mspanc.twinsenradio.data.StationRepository
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Cover art fetched by us, kept on disk, and handed out as a `content://`
 * address - the way presenters' photos and logos already go.
 *
 * Why not just pass the catalogue's https address on, as we used to: then the
 * picture is fetched by Media3, for the head unit and the notification, and
 * Media3 1.11 wraps every session's loader in a CacheBitmapLoader that keeps
 * the last request **including a failed one** - asked for the same address
 * again, it hands back the same failure without trying. In an underground car
 * park (17.11.2026) a download that timed out left the track without a cover
 * until the next track brought a new address; the minute's clock update asked
 * again and got the old failure back. Nor did any of it reach the trace: the
 * download happened inside the library. And the phone's own screens fetched
 * the same picture a second time over the same weak signal.
 *
 * Fetched here, the download is ours: it is retried while the track lasts
 * (see RadioService), written to the trace, and what the session reads is a
 * local file that cannot fail.
 */
object CoverImages {

    private const val TAG = "CoverImages"
    private const val DIR = "covers"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    /** A few hours of listening; a cover file is 50-150 kB. */
    private const val KEEP_FILES = 80

    /** How a download ended. */
    sealed class Result {
        /** On disk, at [uri]. */
        data class Ready(val uri: Uri) : Result()

        /** The address answered that there is no such picture - final. */
        object Missing : Result()

        /** Could not be fetched this time - worth another try. */
        object Failed : Result()
    }

    private val inFlight = HashMap<String, Deferred<Result>>()
    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The local address of a cover already on disk, without fetching anything. */
    fun ready(context: Context, url: String): Uri? =
        fileFor(context, url).takeIf { it.length() > 0 }?.let { uriOf(context, it) }

    /**
     * The cover at [url], from disk or the network. Two callers asking for the
     * same address share one download; a caller that stops waiting does not
     * stop it.
     */
    suspend fun fetch(context: Context, url: String): Result {
        ready(context, url)?.let { return Result.Ready(it) }
        val app = context.applicationContext
        val job = synchronized(inFlight) {
            inFlight[url] ?: downloads.async(start = CoroutineStart.LAZY) { download(app, url) }.also { d ->
                inFlight[url] = d
                d.invokeOnCompletion { synchronized(inFlight) { inFlight.remove(url) } }
                d.start()
            }
        }
        return job.await()
    }

    private fun download(context: Context, url: String): Result {
        val startedAt = SystemClock.elapsedRealtime()
        val file = fileFor(context, url)
        var code = 0
        var bytes = 0L
        val result = runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", StationRepository.USER_AGENT)
            }
            try {
                code = conn.responseCode
                when (code) {
                    in 200..299 -> {
                        file.parentFile?.mkdirs()
                        val tmp = File(file.parentFile, file.name + ".tmp")
                        conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                        bytes = tmp.length()
                        // A page in place of a picture, or half a picture: a
                        // file the session cannot decode is a cover that never
                        // shows, kept for good.
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(tmp.path, bounds)
                        if (bounds.outWidth <= 0) {
                            tmp.delete()
                            Result.Missing
                        } else if (tmp.renameTo(file)) {
                            Result.Ready(uriOf(context, file))
                        } else {
                            tmp.delete()
                            Result.Failed
                        }
                    }
                    404, 410 -> Result.Missing
                    else -> Result.Failed
                }
            } finally {
                conn.disconnect()
            }
        }
        val error = result.exceptionOrNull()
        val outcome = result.getOrDefault(Result.Failed)
        if (error != null) Log.w(TAG, "$url: ${error.message}")
        Trace.write("okladka-pobranie") {
            put("url", url)
            put("ms", SystemClock.elapsedRealtime() - startedAt)
            put(
                "wynik",
                when (outcome) {
                    is Result.Ready -> "jest"
                    Result.Missing -> "brak"
                    Result.Failed -> "blad"
                }
            )
            put("http", code.takeIf { it != 0 })
            put("bajty", bytes.takeIf { it > 0 })
            put("blad", error?.let { "${it.javaClass.simpleName}: ${it.message}" })
        }
        if (outcome is Result.Ready) prune(file.parentFile)
        return outcome
    }

    /**
     * Named after the address, so the same cover is fetched once however many
     * times the station plays the song. The modification time goes into the
     * content address and the head unit caches by address - so a file is
     * never rewritten in place, only created.
     */
    private fun fileFor(context: Context, url: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, DIR), "$name.jpg")
    }

    private fun uriOf(context: Context, file: File): Uri =
        LogoProvider.fileUri(context, "cover-${file.nameWithoutExtension.take(12)}", file)

    /** Oldest first, past [KEEP_FILES]. */
    private fun prune(dir: File?) {
        val files = dir?.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }
            ?.sortedBy { it.lastModified() } ?: return
        files.take((files.size - KEEP_FILES).coerceAtLeast(0)).forEach { it.delete() }
    }
}
