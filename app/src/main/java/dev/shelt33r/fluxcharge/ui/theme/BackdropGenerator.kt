package dev.shelt33r.fluxcharge.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BackdropResult(
    val bitmap: Bitmap,
    val accentColor: Color
)

/**
 * Generates and caches a low-resolution (160x160) static blurred bitmap once per state change
 * on `Dispatchers.Default`, avoiding continuous GPU blur shaders for better battery efficiency.
 */
object BackdropGenerator {

    private val cache = object : LruCache<String, BackdropResult>(12) {}

    private val presetPalettes = listOf(
        intArrayOf(0xFF4A1026.toInt(), 0xFF1A102E.toInt(), 0xFF0D0D0F.toInt()),
        intArrayOf(0xFF0F3540.toInt(), 0xFF1A1F38.toInt(), 0xFF0D0D0F.toInt()),
        intArrayOf(0xFF3E2212.toInt(), 0xFF281228.toInt(), 0xFF0D0D0F.toInt()),
        intArrayOf(0xFF16382C.toInt(), 0xFF102032.toInt(), 0xFF0D0D0F.toInt())
    )

    suspend fun getOrCreatePreset(seedIndex: Int): BackdropResult {
        val idx = seedIndex.coerceIn(0, presetPalettes.lastIndex)
        val key = "preset_$idx"
        cache.get(key)?.let { return it }

        return withContext(Dispatchers.Default) {
            cache.get(key)?.let { return@withContext it }
            val source = renderProceduralMesh(presetPalettes[idx])
            val blurred = renderBlurredBackdrop(source)
            source.recycle()
            val accent = extractAccentColor(blurred)
            BackdropResult(blurred, accent).also { cache.put(key, it) }
        }
    }

    suspend fun getOrCreate(key: String, source: Bitmap?): BackdropResult? {
        cache.get(key)?.let { return it }
        if (source == null || source.isRecycled) return null

        return withContext(Dispatchers.Default) {
            cache.get(key)?.let { return@withContext it }
            if (source.isRecycled) return@withContext null
            try {
                val blurred = renderBlurredBackdrop(source)
                val accent = extractAccentColor(blurred)
                BackdropResult(blurred, accent).also { cache.put(key, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun renderProceduralMesh(colors: IntArray): Bitmap {
        val size = 160
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(colors[2])

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            size * 0.25f, size * 0.18f, size * 0.78f,
            colors[0], android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        paint.shader = RadialGradient(
            size * 0.82f, size * 0.42f, size * 0.72f,
            colors[1], android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return bmp
    }

    private fun extractAccentColor(blurred: Bitmap): Color {
        return try {
            val w = blurred.width
            val h = blurred.height
            if (w <= 0 || h <= 0) return TemplateTheme.Accent

            val pix = IntArray(w * h)
            blurred.getPixels(pix, 0, w, 0, 0, w, h)

            var rSum = 0.0
            var gSum = 0.0
            var bSum = 0.0
            var count = 0.0
            val step = 4
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val p = pix[y * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                    count += 1.0
                    x += step
                }
                y += step
            }
            if (count <= 0.0) return TemplateTheme.Accent
            val hsv = FloatArray(3)
            android.graphics.Color.RGBToHSV(
                (rSum / count).toInt().coerceIn(0, 255),
                (gSum / count).toInt().coerceIn(0, 255),
                (bSum / count).toInt().coerceIn(0, 255),
                hsv
            )
            if (hsv[1] < 0.14f) TemplateTheme.Accent
            else Color.hsv(hsv[0], hsv[1].coerceIn(0.35f, 0.90f), maxOf(hsv[2], 0.85f))
        } catch (_: Throwable) {
            TemplateTheme.Accent
        }
    }

    private fun renderBlurredBackdrop(source: Bitmap): Bitmap {
        val targetSize = 160
        val scaled = Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
        val working = scaled.copy(Bitmap.Config.ARGB_8888, true)

        stackBlurInPlace(working, 20)

        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val cm = ColorMatrix().apply {
            setSaturation(1.22f)
            val c = 1.04f
            val t = (1f - c) * 127.5f + (-0.04f * 255f)
            val grade = ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            postConcat(grade)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(working, 0f, 0f, paint)
        working.recycle()
        return output
    }

    private fun stackBlurInPlace(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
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
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi: Int
        var yw: Int
        val vmin = IntArray(maxOf(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        i = 0
        while (i < 256 * divsum) {
            dv[i] = i / divsum
            i++
        }

        yi = 0
        yw = 0
        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + minOf(wm, maxOf(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - kotlin.math.abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius
            x = 0
            while (x < w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = minOf(x + radius + 1, wm)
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
                x++
            }
            yw += w
            y++
        }

        x = 0
        while (x < w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = maxOf(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - kotlin.math.abs(i)
                rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 and pix[yi]) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = minOf(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w
                y++
            }
            x++
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    }
}
