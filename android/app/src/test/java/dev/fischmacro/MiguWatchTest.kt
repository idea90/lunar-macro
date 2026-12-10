package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * MiguRod's Chimera's Wrath marks and counterattack meter, on the hand video (tune/migurod/migu_hand1.mp4, full res,
 * local only) streamed through ffmpeg at 30 fps. Truth measured on the frames (2026-12-09): the meter's line crosses
 * the centre diamond at 27.70, 30.28, 41.51, 54.32, 56.92, 58.99, 61.54 s (full sweeps; 43.17 was cut by the catch,
 * 63.57 is at the clip's end); the attack at 25.8 s puts marks at x 845, 1052, 1552, 1415 at 25.8, 26.0, 26.1, 26.3 s.
 */
class MiguWatchTest {
    private class Half(val buf: ByteArray) : Pixels {
        override val w = 2424; override val h = 1080
        override fun pixel(x: Int, y: Int): Int {
            val i = ((y / 2) * 1212 + x / 2) * 3
            return (buf[i].toInt() and 0xFF shl 16) or (buf[i + 1].toInt() and 0xFF shl 8) or (buf[i + 2].toInt() and 0xFF)
        }
    }

    @Test fun handVideo() {
        val f = File(File("../..").canonicalFile, "tune/migurod/migu_hand1.mp4"); assumeTrue("missing $f", f.exists()); assumeTrue("video replay: set VIDEO_TESTS=1", System.getenv("VIDEO_TESTS") != null)
        val p = try {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-threads", "1", "-i", f.path, "-vf", "fps=30,scale=1212:540",
                "-f", "rawvideo", "-pix_fmt", "rgb24", "-").redirectError(File("/dev/null")).start()
        } catch (e: java.io.IOException) { assumeTrue("no ffmpeg", false); throw e }
        val w = MiguWatch(0.323f, 0.677f, 80)
        val taps = ArrayList<Double>(); val marks = ArrayList<Pair<Double, Float>>()
        val buf = ByteArray(1212 * 540 * 3); var t = 0
        var known = emptyList<Float>()
        p.inputStream.buffered(1 shl 20).use { inp ->
            while (true) {
                var off = 0
                while (off < buf.size) { val r = inp.read(buf, off, buf.size - off); if (r < 0) break; off += r }
                if (off < buf.size) break
                val sec = t / 30.0; val ns = t * 1_000_000_000L / 30
                if (w.update(Half(buf), ns)) taps += sec
                val now = w.markXs
                for (x in now) if (known.none { abs(it - x) < MiguWatch.SAME }) marks += sec to x
                known = now
                t++
            }
        }
        p.waitFor()
        println("taps: " + taps.joinToString { "%.2f".format(it) })
        println("marks 25-27 s: " + marks.filter { it.first in 25.0..27.0 }.joinToString { "%.2f@%.0f".format(it.first, it.second * 2424) })
        for (cross in listOf(27.70, 30.28, 41.51, 54.32, 56.92, 58.99, 61.54)) {
            val tap = taps.firstOrNull { abs(it + 0.08 - cross) < 0.25 }
            assertTrue("no tap before the crossing at $cross (taps $taps)", tap != null)
            assertEquals("tap for the crossing at $cross", cross - 0.08, tap!!, 0.07)
        }
        // the fish pole's knife icon (above the track) must not read as a mark: no marks outside the attacks' x/time
        assertTrue("extra marks: ${marks.filter { it.first in 24.5..27.0 }}", marks.count { it.first in 24.5..27.0 } == 4)
        for ((sec, x) in listOf(25.8 to 845, 26.0 to 1052, 26.1 to 1552, 26.3 to 1415)) {
            val m = marks.firstOrNull { abs(it.second * 2424 - x) < 25 && abs(it.first - sec) < 0.15 }
            assertTrue("mark at $x around $sec s not found: $marks", m != null)
        }
    }

    /** The dodge: fish at 0.40, bar 0.10 wide, a mark about to be struck at 0.42 -> the bar must move so it doesn't
     *  cover 0.42 while the fish stays inside; a mark on the fish itself can't be dodged that way: no dodge. */
    @Test fun dodgeTarget() {
        val w = MiguWatch(0.323f, 0.677f, 80)
        val f = object : Pixels {   // one dark-red "!" column at x 0.42 across the mark band
            override val w = 2424; override val h = 1080
            override fun pixel(x: Int, y: Int) = if (x in 1015..1022 && y in 860..930) 0x500000 else 0x3A9070
        }
        w.update(f, 0L)
        val c = w.dodgeTarget(0.47f, 0.10f, 300_000_000L)!!
        assertTrue("bar must clear the mark: centre $c", abs(c - 0.42f) >= 0.05f + MiguWatch.MARGIN)
        assertTrue("and keep the fish inside: $c", abs(c - 0.47f) <= 0.05f - MiguWatch.KEEP)
        assertEquals(null, w.dodgeTarget(0.42f, 0.10f, 300_000_000L))   // mark on the fish: stay on the fish
    }

    /** A wide bar (0.15) and marks spread so nothing clears all of them: the earliest strikes win. Marks at 0.40
     *  (first), 0.55, 0.62, 0.35: the bar must at least clear 0.40 (and 0.55 if it can). */
    @Test fun dodgeEarliestFirst() {
        val w = MiguWatch(0.323f, 0.677f, 80)
        fun frame(vararg xs: Float) = object : Pixels {
            override val w = 2424; override val h = 1080
            override fun pixel(x: Int, y: Int) = if (y in 885..925 && xs.any { kotlin.math.abs(x - it * 2424) < 4 }) 0x500000 else 0xE85C61
        }
        w.update(frame(0.40f), 0L)
        w.update(frame(0.40f, 0.55f), 150_000_000L)
        w.update(frame(0.40f, 0.55f, 0.62f), 300_000_000L)
        w.update(frame(0.40f, 0.55f, 0.62f, 0.35f), 450_000_000L)
        val c = w.dodgeTarget(0.48f, 0.15f, 450_000_000L)!!
        assertTrue("must clear the first mark (0.40): centre $c", abs(c - 0.40f) >= 0.075f + MiguWatch.MARGIN)
    }

    /** A misread (too narrow) width right when the mark shows must not shrink the dodge: the widest of the last
     *  second counts. Bar 0.15 wide, then read 0.07 (a mark splits it); mark at 0.42, fish 0.49. */
    @Test fun dodgeUsesRecentWidestBar() {
        val w = MiguWatch(0.323f, 0.677f, 80)
        assertEquals(null, w.dodgeTarget(0.40f, 0.15f, 0L))
        w.update(object : Pixels {
            override val w = 2424; override val h = 1080
            override fun pixel(x: Int, y: Int) = if (x in 1015..1022 && y in 885..925) 0x500000 else 0xE85C61
        }, 100_000_000L)
        val c = w.dodgeTarget(0.49f, 0.07f, 200_000_000L)!!
        assertTrue("must clear the mark with the real width: centre $c", abs(c - 0.42f) >= 0.075f + MiguWatch.MARGIN)
    }
}
