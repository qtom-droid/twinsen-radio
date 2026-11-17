package net.mspanc.twinsenradio.playback

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture

/**
 * The session's picture loader, made to keep trying a remote address instead
 * of failing once.
 *
 * Media3 1.11 wraps whatever loader the session is given in a CacheBitmapLoader
 * (checked in its bytecode, MediaSession.BuilderBase), and that one keeps the
 * last request **with its outcome**: asked for the same address again, it hands
 * back the same failed future without trying. A picture that failed to download
 * on a weak signal therefore never showed until the address changed. Covers no
 * longer travel this way (see [CoverImages]); what still does is a station logo
 * from the network - a station added from radio-browser.
 *
 * So a remote load does not fail at the first error: the future stays pending
 * while it is retried, and completes with the first success - which the cache
 * above then holds, and the session puts on screen when it arrives. Local
 * addresses (`content://`, files) go straight through: they do not come and go
 * with the signal.
 */
@androidx.media3.common.util.UnstableApi
class PatientBitmapLoader(private val inner: BitmapLoader) : BitmapLoader {

    private val handler = Handler(Looper.getMainLooper())

    override fun supportsMimeType(mimeType: String): Boolean = inner.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = inner.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        if (uri.scheme != "http" && uri.scheme != "https") return inner.loadBitmap(uri)
        val result = SettableFuture.create<Bitmap>()
        attempt(uri, result, 0)
        return result
    }

    private fun attempt(uri: Uri, result: SettableFuture<Bitmap>, n: Int) {
        if (result.isDone) return
        Futures.addCallback(
            inner.loadBitmap(uri),
            object : FutureCallback<Bitmap> {
                override fun onSuccess(bitmap: Bitmap) {
                    if (n > 0) Trace.write("obrazek") { put("uri", uri.toString()); put("proba", n); put("wynik", "jest") }
                    result.set(bitmap)
                }

                override fun onFailure(t: Throwable) {
                    Log.w(TAG, "$uri (proba $n): ${t.message}")
                    Trace.write("obrazek") {
                        put("uri", uri.toString())
                        put("proba", n)
                        put("wynik", "blad")
                        put("blad", "${t.javaClass.simpleName}: ${t.message}")
                    }
                    if (n >= RETRY_MS.size) {
                        result.setException(t)
                    } else {
                        handler.postDelayed({ attempt(uri, result, n + 1) }, RETRY_MS[n])
                    }
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private companion object {
        const val TAG = "PatientBitmap"

        /** About four minutes in all, then the failure is let through. */
        val RETRY_MS = longArrayOf(3_000L, 10_000L, 20_000L, 30_000L, 60_000L, 60_000L, 60_000L)
    }
}
