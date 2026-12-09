package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File

/**
 * Noiseform zones replayed from the hand videos (tune/noiseform/frames/zone_h*.bin, local only; made by
 * tune/zone_grid.py: the warning box and the track band of 1212x540 frames at 10 fps, from 1 s before each
 * warning's 1st flash to 3.6 s after). Expected: the warning's shape, the 1st flash at the logged time, and the
 * target = the matching zone's centre, read by eye from the frames (x of its white icon).
 */
class ZoneWatchTest {
    private val dir = File(File("../..").canonicalFile, "tune/noiseform/frames")

    /** Full-res (2424x1080) view of the two half-res crops; black elsewhere. */
    private class Crops(val warn: ByteArray, val band: ByteArray) : Pixels {
        override val w = 2424; override val h = 1080
        override fun pixel(x: Int, y: Int): Int {
            val hx = x / 2; val hy = y / 2
            val (buf, i) = when {
                hx in 556..655 && hy in 258..357 -> warn to ((hy - 258) * 100 + (hx - 556)) * 3
                hx in 360..859 && hy in 430..469 -> band to ((hy - 430) * 500 + (hx - 360)) * 3
                else -> return 0
            }
            return (buf[i].toInt() and 0xFF shl 16) or (buf[i + 1].toInt() and 0xFF shl 8) or (buf[i + 2].toInt() and 0xFF)
        }
    }

    private class Event(val t0: Double, val frames: List<Pair<Int, Crops>>)

    private fun load(name: String): List<Event> {
        val f = File(dir, "$name.bin"); assumeTrue("missing $f", f.exists())
        val inp = DataInputStream(f.inputStream().buffered(1 shl 20))
        val magic = ByteArray(4); inp.readFully(magic)
        return List(inp.readInt()) {
            val t0 = inp.readFloat().toDouble(); val n = inp.readInt()
            Event(t0, List(n) {
                val t = inp.readInt()
                val w = ByteArray(100 * 100 * 3); inp.readFully(w)
                val b = ByteArray(500 * 40 * 3); inp.readFully(b)
                t to Crops(w, b)
            })
        }
    }

    private data class Result(val kind: ZoneWatch.Kind?, val firstAt: Double?, val target: Float?, val strikeAt: Double?)

    private fun replay(e: Event): Result {
        val z = ZoneWatch(0.833f, 0.323f, 0.677f)
        var firstAt: Double? = null; var target: Float? = null; var kind: ZoneWatch.Kind? = null; var strike: Double? = null
        for ((t, px) in e.frames) {
            z.update(px, t * 1_000_000L)
            if (z.active && firstAt == null) { firstAt = t / 1000.0; strike = z.strikeNs / 1e9 }
            if (z.active) kind = z.kind
            z.target?.let { target = it }
        }
        return Result(kind, firstAt, target, strike)
    }

    // (file, first flash, shape, expected target or null when the catch ended before the zones showed)
    private val cases = listOf(
        Triple("zone_h1", 8.65, ZoneWatch.Kind.CIRCLE) to 0.601f,
        Triple("zone_h1", 24.25, ZoneWatch.Kind.TRIANGLE) to null,
        Triple("zone_h1", 41.1, ZoneWatch.Kind.TRIANGLE) to 0.3585f,
        Triple("zone_h1", 50.35, ZoneWatch.Kind.SQUARE) to 0.4245f,
        Triple("zone_h1", 72.55, ZoneWatch.Kind.SQUARE) to 0.4975f,
        Triple("zone_h2", 31.05, ZoneWatch.Kind.TRIANGLE) to 0.4517f,  // 1st flash really at 30.75 (seen mid-fade)
        Triple("zone_h2", 40.1, ZoneWatch.Kind.TRIANGLE) to 0.4381f,
        Triple("zone_h2", 49.4, ZoneWatch.Kind.CIRCLE) to 0.3577f,
        Triple("zone_h2", 54.95, ZoneWatch.Kind.SQUARE) to null,
        Triple("zone_h2", 60.1, ZoneWatch.Kind.CIRCLE) to 0.5214f,
        Triple("zone_h2", 71.05, ZoneWatch.Kind.SQUARE) to null,
        Triple("zone_h2", 85.4, ZoneWatch.Kind.CIRCLE) to 0.4493f,
        Triple("zone_h3", 10.35, ZoneWatch.Kind.SQUARE) to 0.606f,
        Triple("zone_h3", 21.65, ZoneWatch.Kind.CIRCLE) to null,
    )

    private val firstFlash = mapOf("zone_h2@31.05" to 30.75)
    private fun first(file: String, t0: Double) = firstFlash["$file@%.2f".format(t0)] ?: t0

    @Test fun handVideos() {
        val events = listOf("zone_h1", "zone_h2", "zone_h3").associateWith { load(it) }
        var hits = 0; var expected = 0
        for ((c, want) in cases) {
            val (file, t0, shape) = c
            val e = events.getValue(file).first { kotlin.math.abs(it.t0 - t0) < 0.01 }
            val r = replay(e)
            println("$file %.2f: kind=${r.kind} first=${r.firstAt} target=${r.target} strike=${r.strikeAt} (want $shape $want)".format(t0))
            assertNotNull("$file $t0: no warning seen", r.firstAt)
            assertEquals("$file $t0 first flash", first(file, t0), r.firstAt!!, 0.15)
            assertEquals("$file $t0 shape", shape, r.kind)
            if (want != null) {
                expected++
                assertNotNull("$file $t0: zones not found", r.target)
                assertEquals("$file $t0 target", want, r.target!!, 0.012f)
                hits++
            }
        }
        assertTrue(hits == expected)
    }

    /** Nothing happens on frames without a warning: 1 s of lead-in before every event. */
    @Test fun noFalseWarnings() {
        for (name in listOf("zone_h1", "zone_h2", "zone_h3")) for (e in load(name)) {
            val z = ZoneWatch(0.833f, 0.323f, 0.677f)
            for ((t, px) in e.frames) {
                if (t / 1000.0 > first(name, e.t0) - 0.15) break
                z.update(px, t * 1_000_000L)
                assertTrue("$name ${e.t0}: warning at ${t / 1000.0} before the 1st flash", !z.active)
            }
        }
    }

    /** Full-res frames of the live run's zone windows (tune/zone_ends.py): the bar's end lines, read near a prediction
     *  that is off by up to 0.06 (then no reading is fine, a wrong one is not). Truth = the bar box's ends measured by hand on the frames. */
    @Test fun barEndsDuringZones() {
        class Rows(val buf: ByteArray) : Pixels {
            override val w = 2424; override val h = 1080
            override fun pixel(x: Int, y: Int): Int {
                if (x !in 712..1711 || y !in 880..925) return 0x808080
                val i = ((y - 880) * 1000 + (x - 712)) * 3
                return (buf[i].toInt() and 0xFF shl 16) or (buf[i + 1].toInt() and 0xFF shl 8) or (buf[i + 2].toInt() and 0xFF)
            }
        }
        // (file, event index, frame index (20 = 0.3 s before the strike, 22 = 0.1 s), bar centre)
        val truth = listOf(Triple("ends_m1", 0, 20) to 0.394f, Triple("ends_m1", 0, 22) to 0.3998f, Triple("ends_m1", 1, 20) to 0.4204f,
            Triple("ends_m2", 3, 20) to 0.6019f, Triple("ends_m2", 3, 22) to 0.6056f)
        val data = listOf("ends_m1", "ends_m2").associateWith { name ->
            val f = File(dir, "$name.bin"); assumeTrue("missing $f", f.exists())
            val inp = DataInputStream(f.inputStream().buffered(1 shl 20)); inp.skipBytes(4)
            List(inp.readInt()) {
                val strike = inp.readFloat(); val tri = inp.readFloat(); val n = inp.readInt()
                Triple(strike, tri, List(n) { ByteArray(46 * 1000 * 3).also { b -> inp.readFully(b) } })
            }
        }
        for ((k, want) in truth) {
            val (name, ev, i) = k
            val (_, tri, frames) = data.getValue(name)[ev]
            val z = ZoneWatch(0.833f, 0.323f, 0.677f); z.zones = floatArrayOf(tri, 0f, 0f)
            for (off in listOf(0f, -0.06f, 0.06f)) {
                val got = z.readEnds(Rows(frames[i]), want + off)
                println("$name ev$ev frame $i pred ${"%.3f".format(want + off)}: ${got?.let { "%.4f".format(it) }} (want $want)")
                if (off == 0f) assertNotNull("$name ev$ev frame $i: no reading", got)
                if (got != null) assertEquals("$name ev$ev frame $i pred off $off", want, got, 0.012f)   // never a wrong reading
            }
        }
        var n = 0; var read = 0
        for ((_, evs) in data) for ((_, tri, frames) in evs) {
            val z = ZoneWatch(0.833f, 0.323f, 0.677f); z.zones = floatArrayOf(tri, 0f, 0f)
            for (b in frames) { n++; if (z.readEnds(Rows(b), 0.5f) != null) read++ }
        }
        println("ends read in $read of $n zone-window frames (pred 0.5)")
    }
}
