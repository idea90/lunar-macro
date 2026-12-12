package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/** Maelstrom's charge meter: fill read on hand-video frames, and the hold/let-go decision. */
class ChargeWatchTest {
    private class Rgb(override val w: Int, override val h: Int, val px: IntArray) : Pixels {
        override fun pixel(x: Int, y: Int) = px[y * w + x]
    }
    private fun load(name: String): Rgb {
        val f = File(File("../..").canonicalFile, "tune/reel_cases/$name.rgb"); assumeTrue("missing $f", f.exists())
        val b = ByteBuffer.wrap(f.readBytes()); val w = b.int; val h = b.int
        return Rgb(w, h, IntArray(w * h) { (b.get().toInt() and 0xFF shl 16) or (b.get().toInt() and 0xFF shl 8) or (b.get().toInt() and 0xFF) })
    }

    /** mael_hand2.mp4 at 14.625 / 14.75 / 14.875 s, measured by hand on row 864: fill ends 1247, 1344, 1477 in boxes
     *  1062..1451, 1108..1497, 1174..1567 -> 0.48, 0.61, 0.77. */
    @Test fun fillOnHandFrames() {
        val w = ChargeWatch(100)
        for ((n, cx, want) in listOf(Triple("a", 0.518f, 0.48f), Triple("b", 0.537f, 0.61f), Triple("c", 0.564f, 0.77f))) {
            val v = w.readFill(load("mael_meter_$n"), cx, 0.22f)
            println("meter $n: $v")
            assertEquals("frame $n", want, v!!, 0.03f)
        }
    }

    /** Drawn meter above a bar: starts charging with the fish right of centre, lets go once it's nearly full. */
    @Test fun holdsThenLetsGo() {
        var fill = 0f
        val frame = object : Pixels {
            override val w = 2424; override val h = 1080
            override fun pixel(x: Int, y: Int): Int {
                if (y != 864) return 0x30404A
                if (x in 1100..1119 || x in 1520..1539) return 0x25273F          // dark border
                if (x in 1120..1519) return if (x < 1120 + fill * 400) 0xC8CCFF else 0x4A4F80
                return 0x30404A
            }
        }
        val w = ChargeWatch(100)
        var t = 0L
        assertEquals(true, w.step(frame, t, 0.53f, 0.5f, 0.22f))        // fish a bit right of centre: charge
        var got: Boolean? = true
        while (got == true && t < 2_000_000_000L) { t += 33_000_000L; fill = minOf(1f, fill + 0.066f); got = w.step(frame, t, 0.53f, 0.5f, 0.22f) }
        assertEquals(false, got)
        assertTrue("let go near full, at $fill", w.fill in 0.6f..0.9f)
        assertEquals(1, w.releases)
        // fish far left of the bar centre: no charging (holding would push the bar away from it)
        val w2 = ChargeWatch(100); fill = 0f
        assertFalse(w2.step(frame, 0L, 0.45f, 0.5f, 0.22f) == true)
    }
}
