package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Blade Of Glorp's laser warning, replayed from the hand-played video (tune/glorp/glorp_hand.mp4, 2026-12-04):
 * the lime "!" flash times and the beam (strike) times measured there.
 */
class LaserWatchTest {
    private val w = 2424; private val h = 1080
    private class Img(override val w: Int, override val h: Int, val c: (Int, Int) -> Int) : Pixels {
        override fun pixel(x: Int, y: Int) = c(x, y)
    }
    private val dark = Img(w, h) { _, _ -> 0x203040 }
    private val lime = 0xB9EB76   // the "!" disc colour (185,235,118)
    private val bang = Img(w, h) { x, y ->
        val dx = x - LaserWatch.CX * w; val dy = y - LaserWatch.CY * h; val r = 0.14f * h
        if (dx * dx + dy * dy <= r * r) lime else 0x203040
    }
    /** Flash windows (s) from the video: 4 per warning, ~60 ms each. Beams at 9.77 and 48.98. */
    private val flashes = listOf(8.42 to 8.49, 8.72 to 8.77, 9.03 to 9.08, 9.34 to 9.40,
        26.92 to 26.98, 27.22 to 27.26, 27.53 to 27.58, 27.85 to 27.91,
        47.67 to 47.72, 47.97 to 48.02, 48.29 to 48.34, 48.58 to 48.65)

    private fun run(fps: Double): Map<Double, LaserWatch.Phase> {
        val lw = LaserWatch(); val out = LinkedHashMap<Double, LaserWatch.Phase>()
        var t = 0.0
        while (t < 52.0) {
            val f = if (flashes.any { (a, b) -> t in a..b }) bang else dark
            out[t] = lw.update(f, (t * 1e9).toLong())
            t += 1.0 / fps
        }
        return out
    }

    @Test fun litShareSeparatesTheDisc() {
        val lw = LaserWatch()
        assertTrue(lw.litShare(bang) > 0.9f)
        assertEquals(0f, lw.litShare(dark), 0f)
    }

    @Test fun strikeLandsOnTheBeam() {
        for (fps in listOf(60.0, 30.0)) {
            val ph = run(fps)
            fun at(t: Double) = ph.entries.minByOrNull { kotlin.math.abs(it.key - t) }!!.value
            for ((first, beam) in listOf(8.42 to 9.77, 47.67 to 48.98)) {
                assertEquals("fps=$fps before $first", LaserWatch.Phase.NONE, at(first - 0.2))
                assertEquals("fps=$fps warning after first flash", LaserWatch.Phase.WARNING, at(first + 0.1))
                assertEquals("fps=$fps still parking", LaserWatch.Phase.WARNING, at(beam - 0.15))
                assertEquals("fps=$fps beam on", LaserWatch.Phase.STRIKE, at(beam))
                assertEquals("fps=$fps 0.3 s of low control", LaserWatch.Phase.STRIKE, at(beam + 0.3))
                assertEquals("fps=$fps over", LaserWatch.Phase.NONE, at(beam + 0.6))
            }
            // nothing between warnings
            assertTrue(ph.filterKeys { it in 12.0..26.5 || it in 30.0..47.5 }.values.all { it == LaserWatch.Phase.NONE })
        }
    }
}
