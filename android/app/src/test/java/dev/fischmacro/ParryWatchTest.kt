package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File

/**
 * Oppressor parries replayed from the full-res hand-played clip (tune/oppressor/frames/NAME.bin: two bands of each
 * frame at 15 fps - the TAP HERE edge rows and the track rows; local only, skipped without them).
 * Expected values measured frame by frame on the video (2026-12-04): when the box shows, the bracket centre
 * (= the landing marker) and the impact (the marker vanishes).
 */
class ParryWatchTest {
    private val dir = File(File("../..").canonicalFile, "tune/oppressor/frames")

    /** A frame where only the two saved bands have pixels (black elsewhere). */
    private class Bands(override val w: Int, override val h: Int, val y0: IntArray, val hh: IntArray, val px: Array<IntArray>) : Pixels {
        override fun pixel(x: Int, y: Int): Int {
            for (k in y0.indices) if (y >= y0[k] && y < y0[k] + hh[k]) return px[k][(y - y0[k]) * w + x]
            return 0
        }
    }

    private fun replay(name: String, delay: Long = 0): Triple<Double?, Double?, List<Float>> {
        val f = File(dir, "$name.bin"); assumeTrue("missing $f", f.exists())
        val inp = DataInputStream(f.inputStream().buffered(1 shl 20))
        val n = inp.readInt(); val w = inp.readInt(); val h = inp.readInt()
        val y0 = intArrayOf(inp.readInt(), 0); val hh = intArrayOf(inp.readInt(), 0); y0[1] = inp.readInt(); hh[1] = inp.readInt()
        val t0 = inp.readDouble(); val dt = inp.readDouble()
        val pw = ParryWatch(delay)
        var boxAt: Double? = null; var tapAt: Double? = null; val targets = ArrayList<Float>()
        val buf = ByteArray(w * maxOf(hh[0], hh[1]) * 3)
        repeat(n) { i ->
            val px = Array(2) { k ->
                val len = w * hh[k] * 3; inp.readFully(buf, 0, len)
                IntArray(w * hh[k]) { j -> (buf[3 * j].toInt() and 0xFF shl 16) or (buf[3 * j + 1].toInt() and 0xFF shl 8) or (buf[3 * j + 2].toInt() and 0xFF) }
            }
            val t = t0 + i * dt
            val tap = pw.update(Bands(w, h, y0, hh, px), (t * 1e9).toLong())
            if (pw.active && boxAt == null) boxAt = t
            if (tap) tapAt = t
            pw.target?.let { targets += it }
            val raw = pw.marker(Bands(w, h, y0, hh, px))
            println("%s %.2f box=%b raw=%s active=%b target=%s w=%.3f tap=%b".format(name, t, pw.boxShowing(Bands(w, h, y0, hh, px)),
                raw?.let { "%.3f/%.3f".format(it.first, it.second) } ?: "-", pw.active,
                pw.target?.let { "%.3f".format(it) } ?: "-", pw.markerW, tap))
        }
        return Triple(boxAt, tapAt, targets)
    }

    private fun check(name: String, boxSeen: Double, impact: Double, markerX: Float) {
        val (boxAt, tapAt, targets) = replay(name)
        assertEquals("$name box seen", boxSeen, boxAt!!, 0.2)
        // (the tap itself is BallWatch's job now, tested in BallWatchTest: these clips only hold the box and track rows)
        assertTrue("$name marker found", targets.isNotEmpty())
        assertEquals("$name marker x (median)", markerX, targets.sorted()[targets.size / 2], 0.01f)
    }

    @Test fun box1Tapped() = check("box1_tapped", 15.3, 16.65, 0.622f)
    @Test fun box2Skipped() = check("box2_skipped", 21.95, 23.03, 0.451f)   // impact: the marker vanished at 23.03 (not parried)
    /** Live macro run 2026-12-05 (opp_macro1.mp4, 30 fps): printed only, for diagnosing. */
    /** Live macro run 2026-12-05 (opp_macro1.mp4, 30 fps): the macro was holding when the ball came and got MISS at
     *  ~22.55 (an early press). Seen at ~22.43 (brackets), and no blind tap may follow before the slow window. */
    @Test fun live1NoBlindTap() {
        val (seen, tapAt, _) = replay("live1_box")
        assertEquals("live1 seen", 22.43, seen!!, 0.05)
        assertTrue("live1 must not tap: $tapAt", tapAt == null)
    }
    @Test fun box9Tapped() = check("box9_tapped", 80.05, 81.5, 0.365f)
}
