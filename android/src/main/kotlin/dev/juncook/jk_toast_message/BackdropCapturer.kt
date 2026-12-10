package dev.juncook.jk_toast_message

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import io.flutter.embedding.android.FlutterView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Ảnh chụp một dải ngang màn hình của Flutter (quanh vị trí pill), đã thu nhỏ.
 *
 * [bitmap] là bản thu nhỏ của vùng cửa sổ có góc trên-trái ở
 * ([originX], [originY]) và kích thước [width] x [height] (đều là px của window).
 */
internal class BackdropSnapshot(
    val bitmap: Bitmap,
    val originX: Int,
    val originY: Int,
    val width: Int,
    val height: Int,
)

internal sealed interface BackdropOutcome {
    class Ok(val snapshot: BackdropSnapshot) : BackdropOutcome

    /** Chụp được nhưng toàn đen (FLAG_SECURE, surface secure...). */
    data object Blank : BackdropOutcome

    /** Không chụp được (không tìm thấy surface, API quá thấp, lỗi copy...). */
    data object Failed : BackdropOutcome
}

/**
 * Chụp nền Flutter. RenderEffect không blur được nền phía sau một View nằm
 * trên SurfaceView, nên phải chụp snapshot rồi tự blur.
 *
 * - SurfaceView (FlutterSurfaceView): `PixelCopy.request(surfaceView, srcRect, ...)`.
 *   KHÔNG dùng PixelCopy theo Window vì nó không chụp được nội dung SurfaceView.
 * - TextureView (FlutterTextureView): `getBitmap()`.
 *
 * Bitmap được PixelCopy scale thẳng xuống 1/divisor nên rất rẻ.
 */
internal class BackdropCapturer(private val handler: Handler) {

    fun capture(
        decorView: View,
        regionTopPx: Int,
        regionBottomPx: Int,
        divisor: Int,
        callback: (BackdropOutcome) -> Unit,
    ) {
        val target = findCaptureTarget(decorView)
        if (target == null || target.width <= 0 || target.height <= 0) {
            callback(BackdropOutcome.Failed)
            return
        }

        val location = IntArray(2)
        target.getLocationInWindow(location)
        val originX = location[0]
        val viewTop = location[1]

        val srcWidth = target.width
        // Mép trên / dưới của vùng chụp, tính trong toạ độ của view.
        val srcTop = (regionTopPx - viewTop).coerceIn(0, target.height)
        val srcHeight = min(target.height, regionBottomPx - viewTop) - srcTop
        val originY = viewTop + srcTop
        if (srcHeight <= 0) {
            callback(BackdropOutcome.Failed)
            return
        }

        val safeDivisor = max(1, divisor)
        val bitmapWidth = max(1, srcWidth / safeDivisor)
        val bitmapHeight = max(1, srcHeight / safeDivisor)

        fun finish(bitmap: Bitmap) {
            if (isBlank(bitmap)) {
                bitmap.recycle()
                callback(BackdropOutcome.Blank)
            } else {
                callback(
                    BackdropOutcome.Ok(
                        BackdropSnapshot(bitmap, originX, originY, srcWidth, srcHeight),
                    ),
                )
            }
        }

        when (target) {
            is SurfaceView -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !target.holder.surface.isValid) {
                    callback(BackdropOutcome.Failed)
                    return
                }
                val bitmap = try {
                    Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                } catch (_: Throwable) {
                    callback(BackdropOutcome.Failed)
                    return
                }
                try {
                    PixelCopy.request(
                        target,
                        Rect(0, srcTop, srcWidth, srcTop + srcHeight),
                        bitmap,
                        { result ->
                            if (result == PixelCopy.SUCCESS) {
                                finish(bitmap)
                            } else {
                                bitmap.recycle()
                                callback(BackdropOutcome.Failed)
                            }
                        },
                        handler,
                    )
                } catch (_: Throwable) {
                    bitmap.recycle()
                    callback(BackdropOutcome.Failed)
                }
            }

            is TextureView -> {
                if (!target.isAvailable) {
                    callback(BackdropOutcome.Failed)
                    return
                }
                // TextureView.getBitmap(dest) scale TOÀN BỘ texture vào dest, nên lấy
                // cả view ở 1/divisor rồi cắt dải cần dùng.
                val fullWidth = max(1, target.width / safeDivisor)
                val fullHeight = max(1, target.height / safeDivisor)
                var full: Bitmap? = null
                try {
                    full = Bitmap.createBitmap(fullWidth, fullHeight, Bitmap.Config.ARGB_8888)
                    target.getBitmap(full)
                    val cropTop = (srcTop / safeDivisor).coerceIn(0, fullHeight - 1)
                    val cropHeight = min(fullHeight - cropTop, bitmapHeight)
                    val cropped = Bitmap.createBitmap(full, 0, cropTop, fullWidth, cropHeight)
                    if (cropped !== full) full.recycle()
                    finish(cropped)
                } catch (_: Throwable) {
                    full?.recycle()
                    callback(BackdropOutcome.Failed)
                }
            }

            else -> callback(BackdropOutcome.Failed)
        }
    }

    /** Tìm SurfaceView / TextureView bên trong FlutterView. */
    private fun findCaptureTarget(root: View): View? {
        val flutterView = findFlutterView(root) ?: return null
        return findRenderSurface(flutterView)
    }

    private fun findFlutterView(view: View): FlutterView? {
        if (view is FlutterView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findFlutterView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findRenderSurface(view: View): View? {
        if (view is SurfaceView || view is TextureView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRenderSurface(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /** Bitmap toàn đen (RGB = 0 ở mọi pixel) nghĩa là capture bị chặn. */
    private fun isBlank(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (p in pixels) {
            if ((p and 0x00FFFFFF) != 0) return false
        }
        return true
    }
}

/** Stack blur (Mario Klingemann) chạy trên bitmap nhỏ, cho API < 31. */
internal object StackBlur {

    fun blur(bitmap: Bitmap, radius: Int): Bitmap {
        if (radius < 1) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum) { it / divsum }

        val stack = Array(div) { IntArray(3) }
        val r1 = radius + 1

        var rsum: Int
        var gsum: Int
        var bsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        var p: Int
        var yi = 0
        var yw = 0

        for (y in 0 until h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            for (i in -radius..radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
            }
            stackpointer = radius

            for (x in 0 until w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]

                rsum -= routsum; gsum -= goutsum; bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                p = pix[yw + vmin[x]]

                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff

                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]

                rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]

                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]

                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            var yp = -radius * w
            for (i in -radius..radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]
                sir[1] = g[yi]
                sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
            }
            yi = x
            stackpointer = radius
            for (y in 0 until h) {
                pix[yi] = (0xff000000.toInt()) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]

                rsum -= routsum; gsum -= goutsum; bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]

                sir[0] = r[p]
                sir[1] = g[p]
                sir[2] = b[p]

                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]

                rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]

                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]

                yi += w
            }
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
    }
}
