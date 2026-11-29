package tv.vanilla.launcher

import android.content.Context
import android.graphics.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.ui.graphics.Color as C

/** Landscape wallpapers drawn on the box from the theme's colours. A wallpaper is stored as "scene:<kind>:<seed>", so it can be copied to other TVs and redrawn there. */
object Scenery {
    val KINDS = linkedMapOf("mix" to "Mix", "mountains" to "Mountains", "lake" to "Lake", "river" to "River", "dunes" to "Dunes", "hills" to "Forest hills", "ocean" to "Ocean", "aurora" to "Aurora")

    fun spec(kind: String, seed: Int) = "scene:$kind:$seed"
    private fun parse(spec: String): Pair<String, Int>? {
        val p = spec.split(":"); if (p.size != 3 || p[0] != "scene") return null
        val seed = p[2].toIntOrNull() ?: return null
        val kind = if (p[1] == "mix") KINDS.keys.drop(1)[Math.floorMod(seed, KINDS.size - 1)] else p[1]
        return kind to seed
    }
    fun label(spec: String?) = spec?.let(::parse)?.let { KINDS[it.first] } ?: "None (theme colors)"

    /** Full-size wallpaper file for this theme, drawn once and cached. */
    fun file(ctx: Context, spec: String, t: VanillaTheme): String? {
        val key = (spec + t.background.joinToString { it.toArgb().toString() } + t.accent.toArgb()).hashCode().toUInt().toString(16)
        val dir = File(ctx.filesDir, "scenes").apply { mkdirs() }
        val f = File(dir, "$key.jpg")
        if (!f.exists()) {
            val bmp = render(spec, t, 1920, 1080) ?: return null
            dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(12)?.forEach { it.delete() }
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        }
        return f.toURI().toString()
    }

    /** Copies the wallpaper Home shows to the file Live TV reads through WallpaperProvider. */
    fun share(ctx: Context, uri: String?) {
        val out = File(ctx.filesDir, WallpaperProvider.FILE)
        runCatching { if (uri == null) out.delete() else File(java.net.URI(uri)).copyTo(out, overwrite = true) }
    }

    fun render(spec: String, t: VanillaTheme, w: Int, h: Int): Bitmap? {
        val (kind, seed) = parse(spec) ?: return null
        val r = Random(seed.toLong() * 7919)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val u = w / 1280f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val bg0 = t.background.first(); val bg1 = t.background.getOrElse(1) { bg0 }; val acc = t.accent
        val light = bg0.luminance() > 0.5f
        val night = kind == "aurora" || (!light && r.nextFloat() < 0.45f)
        val skyTop = if (light) lerp(bg0, C.White, 0.25f) else lerp(bg0, C.Black, 0.4f)
        val skyBot = lerp(bg1, acc, if (night) 0.2f else 0.5f)
        val near = lerp(bg0, C.Black, if (light) 0.45f else 0.72f)
        val haze = lerp(skyBot, skyTop, 0.25f)
        fun c(x: C, a: Float = 1f) = x.copy(alpha = x.alpha * a).toArgb()

        // Sky
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.75f, c(skyTop), c(skyBot), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        if (night) repeat(260) {
            p.color = c(C.White, 0.25f + r.nextFloat() * 0.6f)
            cv.drawCircle(r.nextFloat() * w, r.nextFloat() * h * 0.6f, (0.5f + r.nextFloat() * 1.3f) * u, p)
        }
        if (kind == "aurora") repeat(3) { i ->
            val band = Path(); val y0 = h * (0.18f + i * 0.08f + r.nextFloat() * 0.05f); val ph = r.nextFloat() * 6f
            band.moveTo(0f, y0)
            for (x in 0..64) band.lineTo(w * x / 64f, y0 + sin(x / 64f * PI.toFloat() * 2.2f + ph) * h * 0.07f)
            for (x in 64 downTo 0) band.lineTo(w * x / 64f, y0 + h * 0.2f + sin(x / 64f * PI.toFloat() * 2.2f + ph) * h * 0.07f)
            band.close()
            val col = if (i == 1) lerp(acc, C(0xFF7CF5C8), 0.5f) else acc
            p.shader = LinearGradient(0f, y0 - h * 0.07f, 0f, y0 + h * 0.27f, c(col, 0.55f), c(col, 0f), Shader.TileMode.CLAMP)
            p.maskFilter = BlurMaskFilter(30 * u, BlurMaskFilter.Blur.NORMAL)
            cv.drawPath(band, p); p.shader = null; p.maskFilter = null
        }
        // Sun or moon
        val sx = w * (0.18f + r.nextFloat() * 0.64f); val sy = h * (0.22f + r.nextFloat() * 0.2f)
        p.shader = RadialGradient(sx, sy, 420 * u, c(lerp(acc, C.White, 0.3f), if (night) 0.18f else 0.45f), c(acc, 0f), Shader.TileMode.CLAMP)
        cv.drawCircle(sx, sy, 420 * u, p); p.shader = null
        p.color = c(lerp(acc, C.White, if (night) 0.8f else 0.55f), 0.95f)
        cv.drawCircle(sx, sy, (if (night) 26 else 38) * u, p)

        val horizon = h * (0.56f + r.nextFloat() * 0.06f)
        val water = when (kind) { "lake" -> h * 0.7f; "ocean" -> horizon + h * 0.04f; else -> h.toFloat() }

        fun ridge(base: Float, amp: Float, smooth: Boolean): FloatArray {
            val n = 129
            val y = FloatArray(n)
            if (smooth) {
                val f1 = 1.5f + r.nextFloat() * 2f; val f2 = 4f + r.nextFloat() * 4f; val p1 = r.nextFloat() * 6f; val p2 = r.nextFloat() * 6f
                for (i in 0 until n) { val x = i / (n - 1f); y[i] = base - amp * (0.5f + 0.32f * sin(x * f1 * PI.toFloat() + p1) + 0.18f * sin(x * f2 * PI.toFloat() + p2)) }
                return y
            }
            val v = FloatArray(n); v[0] = r.nextFloat(); v[n - 1] = r.nextFloat()
            var step = n - 1; var rough = 0.7f
            while (step > 1) {
                var i = step / 2
                while (i < n) { v[i] = (v[i - step / 2] + v[i + step / 2]) / 2 + (r.nextFloat() - 0.5f) * rough; i += step }
                step /= 2; rough *= 0.55f
            }
            val mn = v.min(); val mx = v.max()
            for (i in 0 until n) y[i] = base - amp * ((v[i] - mn) / (mx - mn + 1e-4f))
            return y
        }
        fun fill(y: FloatArray, color: Int, bottom: Float, trees: Boolean = false) {
            val path = Path(); path.moveTo(0f, bottom)
            y.forEachIndexed { i, v -> path.lineTo(w * i / (y.size - 1f), v) }
            path.lineTo(w.toFloat(), bottom); path.close()
            p.color = color; cv.drawPath(path, p)
            if (trees) for (i in 0 until y.size - 1 step 1) if (r.nextFloat() < 0.6f) {
                val x = w * i / (y.size - 1f) + r.nextFloat() * 6 * u; val th = (14 + r.nextFloat() * 22) * u; val b = y[i] + 4 * u
                val tr = Path(); tr.moveTo(x - th * 0.28f, b); tr.lineTo(x, b - th); tr.lineTo(x + th * 0.28f, b); tr.close(); cv.drawPath(tr, p)
            }
        }
        val layers = mutableListOf<Pair<FloatArray, Int>>()
        fun land(count: Int, top: Float, span: Float, ampTop: Float, ampNear: Float, smooth: Boolean, tint: C? = null, trees: Boolean = false, bottom: Float = h.toFloat()) {
            for (i in 0 until count) {
                val d = if (count == 1) 1f else i / (count - 1f)
                var col = lerp(haze, near, 0.25f + d * 0.75f)
                if (tint != null) col = lerp(col, tint, 0.3f * (1 - d * 0.5f))
                val y = ridge(top + d * span, ampTop + (ampNear - ampTop) * d, smooth || d > 0.7f && kind != "mountains")
                fill(y, c(col), bottom, trees && d > 0.4f)
                layers += y to c(col)
                if (i < count - 1) {
                    val my = top + d * span
                    p.shader = LinearGradient(0f, my - h * 0.06f, 0f, my + h * 0.08f, c(haze, 0f), c(haze, 0.28f), Shader.TileMode.CLAMP)
                    cv.drawRect(0f, my - h * 0.06f, w.toFloat(), bottom, p); p.shader = null
                }
            }
        }
        when (kind) {
            "mountains", "aurora" -> land(5, horizon - h * 0.08f, h * 0.3f, h * 0.3f, h * 0.12f, false)
            "hills" -> land(5, horizon, h * 0.3f, h * 0.12f, h * 0.1f, true, trees = true)
            "dunes" -> land(4, horizon, h * 0.3f, h * 0.1f, h * 0.14f, true, tint = lerp(acc, C(0xFFD9A066), 0.5f))
            "lake" -> { cv.save(); cv.clipRect(0f, 0f, w.toFloat(), water); land(4, horizon - h * 0.08f, h * 0.15f, h * 0.28f, h * 0.1f, false, bottom = water); cv.restore() }
            "river" -> {
                land(3, horizon - h * 0.06f, h * 0.14f, h * 0.26f, h * 0.1f, false)
                val gy = horizon + h * 0.16f
                fill(ridge(gy, h * 0.04f, true), c(near), h.toFloat())
                val cx = w * (0.35f + r.nextFloat() * 0.3f); val ph = r.nextFloat() * 6f
                val left = Path(); val pts = 40
                fun bank(i: Int, side: Float): Pair<Float, Float> {
                    val k = i / pts.toFloat(); val y = gy + 6 * u + (h - gy) * k
                    val x = cx + sin(k * 5f + ph) * w * 0.12f * k + side * (4 * u + k * k * w * 0.32f)
                    return x to y
                }
                bank(0, -1f).let { left.moveTo(it.first, it.second) }
                for (i in 1..pts) bank(i, -1f).let { left.lineTo(it.first, it.second) }
                for (i in pts downTo 0) bank(i, 1f).let { left.lineTo(it.first, it.second) }
                left.close()
                p.shader = LinearGradient(0f, gy, 0f, h.toFloat(), c(lerp(skyBot, C.White, 0.15f)), c(lerp(skyTop, acc, 0.25f)), Shader.TileMode.CLAMP)
                cv.drawPath(left, p); p.shader = null
            }
            "ocean" -> land(1, horizon + h * 0.01f, 0f, h * 0.05f, h * 0.05f, true)
        }
        if (water < h) {
            p.shader = LinearGradient(0f, water, 0f, h.toFloat(), c(lerp(skyBot, skyTop, 0.2f)), c(lerp(skyTop, near, 0.6f)), Shader.TileMode.CLAMP)
            cv.drawRect(0f, water, w.toFloat(), h.toFloat(), p); p.shader = null
            if (kind == "lake") {
                cv.save(); cv.clipRect(0f, water, w.toFloat(), h.toFloat()); cv.scale(1f, -1f, 0f, water)
                layers.forEach { (y, col) -> fill(y, Color.argb(90, Color.red(col), Color.green(col), Color.blue(col)), water) }
                cv.restore()
            }
            // Sun glitter and ripples
            repeat(70) {
                val k = r.nextFloat(); val y = water + (h - water) * k * k
                val half = (8 + r.nextFloat() * 50) * u * (0.4f + k)
                val x = sx + (r.nextFloat() - 0.5f) * (60 + 220 * k) * u
                p.color = c(lerp(acc, C.White, 0.6f), 0.15f + 0.35f * (1 - k)); cv.drawRect(x - half, y, x + half, y + 1.6f * u, p)
            }
        }
        // Vignette
        p.shader = RadialGradient(w / 2f, h * 0.45f, w * 0.75f, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(120, 0, 0, 0)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        return bmp
    }
}
