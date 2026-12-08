package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File

/**
 * Oppressor's falling ball, replayed from grey grids of the two videos (tune/oppressor/frames/ball_*.bin, local only;
 * 139x105 cells over x 0.28-0.74, y 0.06-0.84, i.e. BallWatch's own grid).
 * hand2: the user's 5 parries, times = the "PARRY!" flash; the tap must come before it, during the fall.
 * macro3: the macro's 4 MISS taps (old rule) at time 0; the ball only started falling 0.19-0.24 s later, so the new
 * tap must come after that.
 */
class BallWatchTest {
    private val dir = File(File("../..").canonicalFile, "tune/oppressor/frames")

    private class Grid(val nx: Int, val ny: Int, val cells: ByteArray) : Pixels {
        override val w = 2424; override val h = 1080
        override fun pixel(x: Int, y: Int): Int {
            val i = (((x.toFloat() / w - BallWatch.X0) / (BallWatch.X1 - BallWatch.X0)) * nx).toInt().coerceIn(0, nx - 1)
            val j = (((y.toFloat() / h - BallWatch.Y0) / (BallWatch.Y1 - BallWatch.Y0)) * ny).toInt().coerceIn(0, ny - 1)
            val g = cells[j * nx + i].toInt() and 0xFF
            return (g shl 16) or (g shl 8) or g
        }
    }

    /** Taps (times) per event: each event = the frames within [from, to] of its time, replayed through a fresh BallWatch. */
    private fun taps(name: String, events: List<Double>, from: Double, to: Double): List<Double?> =
        taps(name, events.map { it to from }, to)

    private fun taps(name: String, events: List<Pair<Double, Double>>, to: Double): List<Double?> {
        val f = File(dir, "$name.bin"); assumeTrue("missing $f", f.exists())
        val inp = DataInputStream(f.inputStream().buffered(1 shl 20))
        val n = inp.readInt(); val nx = inp.readInt(); val ny = inp.readInt(); repeat(4) { inp.readFloat() }
        val frames = ArrayList<Pair<Double, ByteArray>>()
        repeat(n) { val t = inp.readDouble(); val b = ByteArray(nx * ny); inp.readFully(b); frames += t to b }
        return events.map { (e, from) ->
            val bw = BallWatch(); var tap: Double? = null
            for ((t, b) in frames) if (t in e + from..e + to) {
                val fire = bw.update(Grid(nx, ny, b), (t * 1e9).toLong())
                if (fire && tap == null) tap = t - e
            }
            tap
        }
    }

    @Test fun handParriesTapDuringTheFall() {
        val r = taps("ball_hand2", listOf(10.54, 17.61, 64.23, 70.88, 77.43), -1.6, 0.1)
        println("hand2 taps vs PARRY flash: $r")
        // before the flash (the parry's result) and not before the fall (~0.45 s); Python twin: 4/5
        val hit = r.filterNotNull()
        assertTrue("taps $r", hit.size >= 4)
        for (t in hit) assertTrue("tap $t", t in -0.45..0.02)
    }

    @Test fun macroRunTapsAfterTheFallStarts() {
        val r = taps("ball_macro3", listOf(13.75, 21.16, 39.86, 82.69), -1.6, 0.6)
        println("macro3 taps vs the old (early) tap: $r")
        // never before the fall (it started 0.19-0.24 s after the old tap); Python twin: 2/4 (no tap = like before)
        val hit = r.filterNotNull()
        assertTrue("taps $r", hit.size >= 2)
        for (t in hit) assertTrue("tap $t", t in 0.15..0.45)
    }

    @Test fun macroRun5BallUnderThePanel() {
        // rec5 (2026-12-08, tune/rec/rec5.mp4): 7 projectiles, each replayed from its box; times ~ impact.
        // 20.22 = the ball's streak hung below the dark TAP HERE panel (old rule: no tap, MISS);
        // 55.46 = dark scene, a creeping dark shape (old rule in the replay: a tap 0.9 s early); no tap is fine there
        val ev = listOf(10.75 to -1.39, 20.22 to -1.75, 30.55 to -1.42, 37.28 to -1.38, 55.46 to -1.75, 63.6 to -1.38, 72.88 to -1.46)
        val r = taps("ball_rec5", ev, 0.2)
        println("rec5 taps vs impact: $r")
        assertTrue("taps $r", r[1] != null)
        for ((i, t) in r.withIndex()) if (i != 4) assertTrue("event $i tap $t", t != null && t in -0.35..0.1)
        assertTrue("early ${r[4]}", r[4] == null || r[4]!! > -0.35)
    }

    @Test fun nothingWithoutABall() {
        val bw = BallWatch(); val blank = Grid(4, 4, ByteArray(16) { 90 })
        for (k in 0 until 60) assertEquals(false, bw.update(blank, k * 16_000_000L))
    }
}
