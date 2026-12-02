package dev.fischmacro

import org.junit.Test
import java.io.DataInputStream
import java.io.File

/**
 * Replays a recorded rhythm round (tune/rhythm/lanes.bin: lane strips + frame times, made from a
 * screen recording) through the real RhythmTracker. Writes tune/rhythm/replay_taps.tsv (video time, lane).
 *   ./gradlew testDebugUnitTest --tests '*RhythmReplayTest*'
 */
class RhythmReplayTest {
    private val root = File("../..").canonicalFile

    @Test
    fun replay() = run(1.0, Settings.rhythmOffsetMs, "replay_taps.tsv")

    /** The same round played 2x and 3x faster (time compressed: faster, denser notes, fewer frames per note). */
    @Test
    fun fasterSongs() {
        run(1.0, 0L, "scaled_1x.tsv"); run(2.0, 0L, "scaled_2x.tsv"); run(3.0, 0L, "scaled_3x.tsv")
    }

    private fun run(scale: Double, offsetMs: Long, outName: String) {
        val f = File(root, "tune/rhythm/lanes.bin"); if (!f.exists()) return
        DataInputStream(f.inputStream().buffered()).use { inp ->
            val n = inp.readInt(); val w = inp.readInt(); val h = inp.readInt(); val half = inp.readInt()
            val xs = IntArray(4) { inp.readInt() }
            val sw = 2 * half + 1
            val strips = Array(4) { IntArray(h * sw) }
            val frame = object : Pixels {
                override val w = w; override val h = h
                override fun pixel(x: Int, y: Int): Int {
                    for (k in 0 until 4) { val dx = x - (xs[k] - half); if (dx in 0 until sw) return strips[k][y * sw + dx] }
                    return 0
                }
            }
            val tracker = RhythmTracker(Settings.rhythmLanes, Settings.rhythmY, Config.RHYTHM_RING_COLORS, offsetMs)
            var t0 = -1.0
            val out = StringBuilder("t\tlane\n")
            val buf = ByteArray(h * sw * 3)
            repeat(n) {
                val raw = inp.readDouble(); if (t0 < 0) t0 = raw
                val t = t0 + (raw - t0) / scale   // time compressed: the song plays [scale]x faster
                for (k in 0 until 4) {
                    inp.readFully(buf)
                    for (j in 0 until h * sw) strips[k][j] = ((buf[3 * j].toInt() and 0xFF) shl 16) or
                        ((buf[3 * j + 1].toInt() and 0xFF) shl 8) or (buf[3 * j + 2].toInt() and 0xFF)
                }
                for (lane in tracker.update(frame, (t * 1e9).toLong())) out.append("%.3f\t%d\n".format(java.util.Locale.ROOT, t, lane))
            }
            File(root, "tune/rhythm/$outName").writeText(out.toString())
        }
    }
}
