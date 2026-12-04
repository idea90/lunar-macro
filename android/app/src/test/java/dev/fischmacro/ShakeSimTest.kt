package dev.fischmacro

import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Simulation: paste a SHAKE button (modelled from real screenshots) at a grid of positions over
 * real background screenshots, put the game UI that is drawn ABOVE the button back on top (hotbar,
 * outlined bait text), and run the real ShakeDetector. Writes a map per background to tune/shake_sim/.
 *
 * Run:  ./gradlew testDebugUnitTest --tests '*ShakeSimTest*'
 * Backgrounds: calib/ screenshots listed in BACKGROUNDS (2424x1080, no SHAKE on them).
 */
class ShakeSimTest {
    private val root = File("../..").canonicalFile          // gradle runs tests in android/app
    private val out = File(root, "tune/shake_sim").apply { mkdirs() }

    // Raw RGB copies (made with Pillow, see tune/shake_sim/README) - the Android test classpath has no ImageIO.
    // Local-only data (not in git): the test just skips when it isn't there (fresh clone).
    private val BACKGROUNDS = (File(root, "tune/shake_sim/bg").listFiles { f -> f.name.endsWith(".rgb") } ?: emptyArray()).sorted().map { it.path }

    class Img(override val w: Int, override val h: Int, val px: IntArray) : Pixels {
        override fun pixel(x: Int, y: Int): Int = px[y * w + x] and 0xFFFFFF
    }

    private fun load(f: File): Img {
        val d = f.readBytes()
        val w = java.nio.ByteBuffer.wrap(d, 0, 4).int; val h = java.nio.ByteBuffer.wrap(d, 4, 4).int
        val px = IntArray(w * h) { i -> val o = 8 + i * 3
            ((d[o].toInt() and 0xFF) shl 16) or ((d[o + 1].toInt() and 0xFF) shl 8) or (d[o + 2].toInt() and 0xFF) }
        return Img(w, h, px)
    }
    private fun saveRgb(f: File, w: Int, h: Int, px: IntArray) {
        val b = java.nio.ByteBuffer.allocate(8 + w * h * 3).putInt(w).putInt(h)
        for (c in px) { b.put((c shr 16).toByte()); b.put((c shr 8).toByte()); b.put(c.toByte()) }
        f.writeBytes(b.array())
    }

    // ---- the SHAKE button model (measured 2026-12-02): black fill at 60% to r=88, a ~2 px white ring
    // at 72% around r=86, pure-white letters (ShakeTemplate), antialiased ring edge.
    private fun lerp(c: Int, t: Int, a: Float): Int {
        fun ch(s: Int) = ((c shr s and 0xFF) * (1 - a) + (t shr s and 0xFF) * a).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun paste(img: Img, base: IntArray, cx: Int, cy: Int, overlay: BooleanArray) {
        val w = img.w
        for (y in cy - 92..cy + 92) for (x in cx - 92..cx + 92) {
            if (x < 0 || y < 0 || x >= w || y >= img.h) continue
            val d = hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
            var c = base[y * w + x]
            if (d <= 88f) c = lerp(c, 0, 0.60f)
            val ring = (1f - abs(d - 86f) / 1.6f).coerceIn(0f, 1f) * 0.72f
            if (ring > 0f) c = lerp(c, 0xFFFFFF, ring)
            img.px[y * w + x] = c
        }
        val ox = cx - ShakeTemplate.W / 2; val oy = cy - ShakeTemplate.H / 2
        for (ty in 0 until ShakeTemplate.H) for (tx in 0 until ShakeTemplate.W) if (ShakeTemplate.ROWS[ty][tx] == '#') {
            val x = ox + tx; val y = oy + ty
            if (x in 0 until w && y in 0 until img.h) img.px[y * w + x] = 0xFFFFFF
        }
        // Game UI drawn above the button: put the original pixels back.
        for (y in cy - 92..cy + 92) for (x in cx - 92..cx + 92) {
            if (x < 0 || y < 0 || x >= w || y >= img.h) continue
            if (overlay[y * w + x]) img.px[y * w + x] = base[y * w + x]
        }
    }

    private fun restore(img: Img, base: IntArray, cx: Int, cy: Int) {
        for (y in (cy - 92).coerceAtLeast(0)..(cy + 92).coerceAtMost(img.h - 1))
            System.arraycopy(base, y * img.w + (cx - 92).coerceAtLeast(0), img.px, y * img.w + (cx - 92).coerceAtLeast(0),
                (cx + 92).coerceAtMost(img.w - 1) - (cx - 92).coerceAtLeast(0) + 1)
    }

    /** UI that Fisch draws over the SHAKE button: the hotbar, and outlined bait text in its area. */
    private fun overlayMask(img: Img): BooleanArray {
        val w = img.w; val h = img.h; val m = BooleanArray(w * h)
        fun mx(c: Int) = maxOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
        for (y in (0.845f * h).toInt() until h) for (x in (0.22f * w).toInt() until (0.78f * w).toInt()) m[y * w + x] = true
        val y0 = (0.66f * h).toInt(); val y1 = (0.845f * h).toInt(); val x0 = (0.28f * w).toInt(); val x1 = (0.76f * w).toInt()
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = img.px[y * w + x]
            if (mx(c) < 150) continue
            var outline = false
            loop@ for (dy in -2..2) for (dx in -2..2) if (mx(img.px[(y + dy) * w + x + dx]) < 45) { outline = true; break@loop }
            if (outline) for (dy in -2..2) for (dx in -2..2) m[(y + dy) * w + x + dx] = true
        }
        return m
    }

    @Test
    fun simulate() {
        if (BACKGROUNDS.isEmpty()) { println("ShakeSimTest: no backgrounds in tune/shake_sim/bg, skipped"); return }
        val det = ShakeDetector()
        val report = StringBuilder()
        var wordNs = 0L; var wordRuns = 0; var wordMax = 0L
        var total = 0; var word = 0; var ring = 0; var hidden = 0; var wrong = 0; var miss = 0
        for (path in BACKGROUNDS) {
            val f = File(path); if (!f.exists()) { report.append("missing $path\n"); continue }
            val img = load(f); val base = img.px.copyOf()
            val r = (Config.SHAKE_RADIUS * img.h).toInt()
            val params = ShakeDetector.Params(own = listOf(
                ShakeDetector.Box(0 - 2 * r, 236 - 2 * r, 93 + 2 * r, 456 + 2 * r),   // floating bar + margin
                ShakeDetector.Box(1212, 162, 1353, 215)))                            // status strip
            if (det.find(img, null, params) != null || det.findShakeHidden(img, null) != null) {
                report.append("SKIP $path (already finds a SHAKE/ring)\n"); continue
            }
            val mask = overlayMask(img)
            val grid = StringBuilder(); val mw = img.w / 4; val mh = img.h / 4; val map = IntArray(mw * mh)
            for (y in 0 until mh) for (x in 0 until mw) map[y * mw + x] = lerp(base[(y * 4) * img.w + x * 4], 0, 0.3f)
            var gy = 0.14f
            while (gy <= 0.821f) {
                var gx = 0.10f
                while (gx <= 0.901f) {
                    val cx = (gx * img.w).toInt(); val cy = (gy * img.h).toInt()
                    paste(img, base, cx, cy, mask)
                    fun near(p: Pair<Float, Float>?, tol: Float) = p != null && hypot(p.first * img.w - cx, p.second * img.h - cy) < tol
                    val t0 = System.nanoTime()
                    val pw = det.findShakeWord(img, null)
                    wordNs += System.nanoTime() - t0; wordRuns++; wordMax = maxOf(wordMax, System.nanoTime() - t0)
                    val pr = if (pw == null) det.findShakeRing(img, null, params) else null
                    val ph = if (pw == null && pr == null) det.findShakeHidden(img, null) else null
                    val ch = when {
                        pw != null -> if (near(pw, 25f)) '#'.also { word++ } else 'X'.also { wrong++ }
                        pr != null -> if (near(pr, 25f)) 'r'.also { ring++ } else 'X'.also { wrong++ }
                        ph != null -> if (near(ph, r * 0.8f)) 'h'.also { hidden++ } else 'X'.also { wrong++ }
                        else -> '.'.also { miss++ }
                    }
                    total++
                    grid.append(ch)
                    val col = when (ch) { '#' -> 0x22CC44; 'r' -> 0x2288FF; 'h' -> 0xFFCC00; 'X' -> 0xFF00FF; else -> 0xFF2222 }
                    for (dy in -3..3) for (dx in -3..3) { val mx = cx / 4 + dx; val my = cy / 4 + dy
                        if (mx in 0 until mw && my in 0 until mh) map[my * mw + mx] = col }
                    restore(img, base, cx, cy)
                    gx += 0.04f
                }
                grid.append('\n'); gy += 0.04f
            }
            saveRgb(File(out, f.nameWithoutExtension + "_map.rgb"), mw, mh, map)
            report.append("== $path\n").append(grid)
        }
        report.append("\ntotal $total: word $word, ring $ring, hidden $hidden, WRONG SPOT $wrong, MISSED $miss\n")
        report.append("word search on this laptop: avg %.1f ms, max %.1f ms\n".format(wordNs / 1e6 / wordRuns, wordMax / 1e6))
        report.append("legend: # word  r ring  h hidden-fallback  X tapped wrong spot  . missed\n")
        File(out, "report.txt").writeText(report.toString())
        println(report)
    }
}
