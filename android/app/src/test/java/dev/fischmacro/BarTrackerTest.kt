package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlin.math.abs

/**
 * BarTracker on a simulated reel (drawn frames, the bar moved with the measured Pixel 9 physics from
 * our presses) and on the real screenshots in tune/reel_cases (local only; skipped without them).
 */
class BarTrackerTest {
    private lateinit var dir: File
    private val ctx = android.content.ContextWrapper(null)

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir; Settings.load(ctx) }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private class Img(override val w: Int, override val h: Int, val px: IntArray) : Pixels {
        override fun pixel(x: Int, y: Int) = px[y * w + x]
    }

    /** A Default-style reel frame: dark track, white bar, black fish line. null bar/fish = not drawn. */
    private fun frame(bar: Float?, barW: Float, fish: Float?, barColour: Int = 0xF0F0F0): Img {
        val w = 2424; val h = 1080; val px = IntArray(w * h) { 0x507080 }     // scenery
        val y = (Settings.reelY * h).toInt()
        fun box(x0: Int, x1: Int, y0: Int, y1: Int, c: Int) { for (yy in y0..y1) for (x in x0..x1) px[yy * w + x] = c }
        box((Settings.reelXStart * w).toInt() - 10, (Settings.reelXEnd * w).toInt() + 10, y - 22, y + 32, 0x282828)
        if (bar != null) box(((bar - barW / 2) * w).toInt(), ((bar + barW / 2) * w).toInt(), y - 20, y + 30, barColour)
        if (fish != null) box((fish * w).toInt() - 3, (fish * w).toInt() + 3, y - 30, y + 50, 0x000000)
        return Img(w, h, px)
    }

    /** The true bar: Pixel 9 physics, reacting to the presses [latency] late, stopped by the track ends. */
    private class Sim(val barW: Float, val invert: Boolean = false) {
        var bar = 0.5f; var v = 0f
        val presses = ArrayList<Pair<Long, Boolean>>()
        fun step(tNs: Long, dt: Float) {
            val seen = presses.lastOrNull { it.first <= tNs - 100_000_000L }?.second ?: false
            val h = seen != invert
            v += (if (h) Settings.accelHold else -Settings.accelRelease) * dt; bar += v * dt
            val lo = Settings.reelXStart + barW / 2; val hi = Settings.reelXEnd - barW / 2
            if (bar < lo) { bar = lo; v = 0f }; if (bar > hi) { bar = hi; v = 0f }
        }
    }

    private fun tracker() = BarTracker(Settings.reelXStart, Settings.reelXEnd, Settings.accelHold, Settings.accelRelease, Settings.latency)

    /** Runs [n] frames at 60 fps holding 0.4 s / releasing 0.4 s. [draw] picks what frame i shows. */
    private fun run(n: Int, sim: Sim, draw: (Int, Float) -> Img, check: (Int, ReelReader.Reel?, BarTracker) -> Unit) {
        val t = tracker(); var tNs = 1_000_000_000L
        for (i in 0 until n) {
            val hold = (i / 24) % 2 == 0
            sim.presses += tNs to hold
            sim.step(tNs, 1 / 60f)
            check(i, t.update(draw(i, sim.bar), tNs, hold), t)
            tNs += 16_666_667L
        }
    }

    @Test fun followsTheBar() {
        val sim = Sim(0.2f)
        run(240, sim, { _, b -> frame(b, 0.2f, 0.45f) }) { i, r, _ ->
            assertNotNull("frame $i", r); assertEquals("frame $i", sim.bar, r!!.bar, 0.003f)
        }
    }

    @Test fun fillsShortGapsWithThePrediction() {
        val sim = Sim(0.2f); var notClassicAfter = 0
        run(200, sim, { i, b -> if (i in 100..106) frame(null, 0.2f, null) else frame(b, 0.2f, 0.45f) }) { i, r, t ->
            assertNotNull("frame $i (${t.info})", r)
            assertEquals("frame $i (${t.info})", sim.bar, r!!.bar, 0.01f)
            if (i >= 107 && "src=classic" !in t.info) notClassicAfter++
        }
        // Back to trusting the reading right after the gap (no loop of rejected good readings).
        assertTrue("frames not classic after the gap: $notClassicAfter", notClassicAfter <= 2)
    }

    @Test fun ignoresAOneFrameMisread() {
        val sim = Sim(0.2f)
        run(200, sim, { i, b -> frame(if (i == 150) b + 0.08f else b, 0.2f, 0.45f) }) { i, r, t ->
            assertEquals("frame $i (${t.info})", sim.bar, r!!.bar, 0.01f)
        }
    }

    /** A slash flash: 25 frames whose reading would be a fake bar 4x too wide, read blind = stays on the real bar. */
    @Test fun flashFramesAreIgnored() {
        val sim = Sim(0.08f)
        val t = tracker(); var tNs = 1_000_000_000L
        for (i in 0 until 200) {
            val hold = (i / 24) % 2 == 0
            sim.presses += tNs to hold; sim.step(tNs, 1 / 60f)
            val flash = i in 100..124
            t.blind = flash
            val img = if (flash) frame(0.55f, 0.30f, 0.34f) else frame(sim.bar, 0.08f, 0.45f)
            val r = t.update(img, tNs, hold)
            assertNotNull("frame $i", r)
            assertEquals("frame $i (${t.info})", sim.bar, r!!.bar, if (flash) 0.02f else 0.01f)
            if (flash) assertEquals("fish kept, frame $i", 0.45f, r.fish, 0.005f)
            tNs += 16_666_667L
        }
    }

    @Test fun flashWatchSeesTheSlashFlash() {
        val fw = FlashWatch(); var ns = 0L; val blind = ArrayList<Boolean>()
        // steady 68, then the slash: black 11 for 2 frames, 68 for 12, bright 93 for 2, dim 55 for 15, back to 68
        val seq = List(60) { 68f } + List(2) { 11f } + List(12) { 68f } + List(2) { 93f } + List(15) { 55f } + List(60) { 68f }
        for (l in seq) { blind += fw.update(l, ns); ns += 16_666_667L }
        assertTrue("steady before", blind.take(60).none { it })
        assertTrue("blind from the black frame through the dim tail", blind.subList(60, 91).all { it })
        assertTrue("seeing again later", blind.takeLast(20).none { it })
        // a lasting change (a new scene) is taken as the new level, not a 1 s+ blackout
        val fw2 = FlashWatch(); ns = 0L; var last = true
        for (i in 0 until 200) { last = fw2.update(if (i < 30) 68f else 20f, ns); ns += 16_666_667L }
        assertTrue("new scene accepted", !last)
    }

    /** A bar too dim for its colour rule (R+G+B 210 < 215: a flash, a dark scene) is still found by its shape. */
    @Test fun dimBarFoundByShape() {
        val sim = Sim(0.2f); var boxes = 0
        run(200, sim, { i, b -> frame(b, 0.2f, 0.45f, if (i in 100..140) 0x464646 else 0xF0F0F0) }) { i, r, t ->
            assertEquals("frame $i (${t.info})", sim.bar, r!!.bar, 0.005f)
            if (i in 100..140 && "src=box" in t.info) boxes++
        }
        assertTrue("box frames $boxes", boxes >= 35)
    }

    /**
     * Live 2026-12-02 (Masterline video): after the catch the fish line is gone but the box search kept
     * finding "bar ends" in the scenery, so the macro reeled a ghost for 3-16 s. A box needs a visible fish.
     */
    @Test fun noGhostReelAfterTheFishIsGone() {
        val sim = Sim(0.2f); var lastNonNull = -1
        run(260, sim, { i, b -> frame(b, 0.2f, if (i < 150) 0.45f else null) }) { i, r, _ -> if (r != null) lastNonNull = i }
        // Fish gone from frame 150: at most the 150 ms gap fill (~9 frames at 60 fps), then no reading.
        assertTrue("reading until frame $lastNonNull", lastNonNull <= 150 + 10)
    }

    @Test fun barFollowingOurPressesIsProved() {
        val sim = Sim(0.2f); var info = ""
        run(400, sim, { _, b -> frame(b, 0.2f, 0.45f) }) { _, _, t -> info = t.info }
        val (a, n) = Regex("proved=(\\d+)/(\\d+)").find(info)!!.destructured
        assertTrue(info, n.toInt() >= 6 && a.toFloat() / n.toFloat() >= 0.8f)
    }

    @Test fun aBarNotFollowingUsIsFlaggedButTheReelGoesOn() {
        val sim = Sim(0.2f, invert = true); var flagged = false
        run(400, sim, { _, b -> frame(b, 0.2f, 0.45f) }) { i, r, t ->
            assertNotNull("frame $i: a visible bar must always give a reading", r)
            if ("proved=NO" in t.info) flagged = true
        }
        assertTrue(flagged)
    }

    /**
     * Real motion: redraws logged reel rounds (FischReel lines in the tune/ logs: classic bar, width, fish and
     * our hold per frame, local only) and checks the tracker overrules the logged reading in <= 1.5% of
     * frames. The logged readings are almost all right (jumps < 0.6%), so overruling more = a tracker bug
     * (e.g. the old speed estimate, which looped on real motion but not in the simulation).
     */
    @Test fun rarelyOverrulesRealLoggedReels() {
        val root = File("../..").canonicalFile
        val logs = listOf("tune/reel_pulse_live.log", "tune/live_word.log", "tune/glorp/glorp.log").map { File(root, it) }.filter { it.exists() }
        org.junit.Assume.assumeTrue(logs.isNotEmpty())
        val line = Regex("""^\d\d-\d\d (\d\d):(\d\d):(\d\d\.\d+) .*FischReel.* fish=([\d.]+) .*bar=([\d.]+) w=([\d.]+) .*hold=(true|false)""")
        val w = 2424; val h = 1080; val px = IntArray(w * h) { 0x507080 }; val img = Img(w, h, px)
        val y = (Settings.reelY * h).toInt()
        val x0 = (Settings.reelXStart * w).toInt() - 10; val x1 = (Settings.reelXEnd * w).toInt() + 10
        fun box(a: Int, b: Int, y0: Int, y1: Int, c: Int) { for (yy in y0..y1) for (x in maxOf(a, x0)..minOf(b, x1)) px[yy * w + x] = c }
        for (log in logs) {
            var t: BarTracker? = null; var lastS = -1.0; var n = 0; var over = 0
            for (l in log.readLines()) {
                val m = line.find(l) ?: continue
                val (hh, mm, ss, fish, bar, bw, hold) = m.destructured
                val sec = hh.toInt() * 3600 + mm.toInt() * 60 + ss.toDouble()
                if (t == null || sec - lastS > 1.0) t = tracker()                       // a new round
                lastS = sec
                box(x0, x1, y - 22, y + 32, 0x282828)
                box(((bar.toFloat() - bw.toFloat() / 2) * w).toInt(), ((bar.toFloat() + bw.toFloat() / 2) * w).toInt(), y - 20, y + 30, 0xF0F0F0)
                box((fish.toFloat() * w).toInt() - 3, (fish.toFloat() * w).toInt() + 3, y - 30, y + 50, 0x000000)
                val r = t.update(img, (sec * 1e9).toLong(), hold == "true")
                n++; if (r == null || abs(r.bar - bar.toFloat()) > 0.005f) over++
            }
            println("${log.name}: $n frames, overruled $over")
            assertTrue("${log.name}: overruled $over of $n", over <= 0.015 * n)
        }
    }

    /** On the real screenshots the first frame (search afresh) gives exactly the classic reading. */
    @Test fun firstFrameMatchesClassicOnScreenshots() {
        val cases = File(File("../..").canonicalFile, "tune/reel_cases")
        val rods = mapOf("default_user1" to "Default", "default_s8" to "Default", "castbound_151432" to "Castbound",
            "astraeus_151616" to "Astraeus Serenade", "glorp_154224" to "Blade Of Glorp", "glorp_153733" to "Blade Of Glorp",
            "harpoon_user_shot" to "Halibut Harpoon")
        org.junit.Assume.assumeTrue(File(cases, "default_user1.rgb").exists())
        for ((case, rod) in rods) {
            File(dir, "active_profile.txt").writeText(rod); Settings.load(ctx)
            val b = ByteBuffer.wrap(File(cases, "$case.rgb").readBytes()); val w = b.int; val h = b.int
            val f = Img(w, h, IntArray(w * h) { (b.get().toInt() and 0xFF shl 16) or (b.get().toInt() and 0xFF shl 8) or (b.get().toInt() and 0xFF) })
            val classic = ReelReader.read(f)!!
            val t = tracker(); val r = t.update(f, 1_000_000_000L, false)!!
            println("$case: ${t.info}")
            assertTrue(case, abs(r.bar - classic.bar) < 1e-6f && abs(r.barWidth - classic.barWidth) < 1e-6f && abs(r.fish - classic.fish) < 1e-6f)
        }
    }
}
