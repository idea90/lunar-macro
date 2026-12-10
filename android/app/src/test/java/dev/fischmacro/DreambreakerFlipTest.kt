package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Dreambreaker's progress reading on the whole hand video (tune/dreambreaker/db_hand1.mp4, full res, local only), streamed
 * through ffmpeg at 10 fps (half res, read at full-res coordinates). Compared with the values measured by eye on the
 * frames: progress swings 13-55% in the long reel (13-46 s) while the controls flip at 40%; and the macro's run.
 */
class DreambreakerFlipTest {
    private class Half(val buf: ByteArray) : Pixels {
        override val w = 2424; override val h = 1080
        override fun pixel(x: Int, y: Int): Int {
            val i = ((y / 2) * 1212 + x / 2) * 3
            return (buf[i].toInt() and 0xFF shl 16) or (buf[i + 1].toInt() and 0xFF shl 8) or (buf[i + 2].toInt() and 0xFF)
        }
    }

    private fun progressOf(video: String): List<Float?> {
        val f = File(File("../..").canonicalFile, video); assumeTrue("missing $f", f.exists()); assumeTrue("video replay: set VIDEO_TESTS=1", System.getenv("VIDEO_TESTS") != null)
        val p = try {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-threads", "1", "-i", f.path, "-vf", "fps=10,scale=1212:540",
                "-f", "rawvideo", "-pix_fmt", "rgb24", "-").redirectError(File("/dev/null")).start()
        } catch (e: java.io.IOException) { assumeTrue("no ffmpeg", false); throw e }
        val buf = ByteArray(1212 * 540 * 3); val prog = ArrayList<Float?>()
        p.inputStream.buffered(1 shl 20).use { inp ->
            while (true) {
                var off = 0
                while (off < buf.size) { val r = inp.read(buf, off, buf.size - off); if (r < 0) break; off += r }
                if (off < buf.size) break
                prog += ReelReader.progress(Half(buf))
            }
        }
        p.waitFor()
        return prog
    }

    @Test fun progressThroughTheReel() {
        val prog = progressOf("tune/dreambreaker/db_hand1.mp4")
        println((130..460 step 10).joinToString(" ") { "%d:%s".format(it / 10, prog.getOrNull(it)?.let { v -> "%.2f".format(v) } ?: "-") })
        // the python measurement at full res (tune check 2026-12-09)
        for ((sec, want) in listOf(16 to 0.19f, 19 to 0.42f, 25 to 0.53f, 29 to 0.18f, 32 to 0.53f, 37 to 0.20f, 41 to 0.42f))
            assertEquals("progress at $sec s", want, prog[sec * 10]!!, 0.05f)
    }

    /** The macro's own run (db_macro2.mp4): a sliding "/" shine and the slashes used to read as big drops
     *  (0.75 -> 0.16). Progress may not fall more than 0.15 between frames, except a new reel starting from a full one. */
    @Test fun noFakeDropsInTheMacroRun() {
        val prog = progressOf("tune/dreambreaker/db_macro2.mp4")
        val drops = (1 until prog.size).filter { i ->
            val a = prog[i - 1]; val b = prog[i]
            a != null && b != null && a < 0.99f && a - b > 0.15f
        }
        assertEquals("fake drops at ${drops.map { it / 10.0 }}", 0, drops.size)
    }
}
