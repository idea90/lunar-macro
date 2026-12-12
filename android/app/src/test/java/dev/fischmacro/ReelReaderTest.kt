package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files

/**
 * ReelReader on saved screenshots (tune/reel_cases/ (.rgb files: 8-byte w,h header + RGB bytes), local only
 * not in git - the test is skipped without them). Each case is read with its rod's built-in config.
 */
class ReelReaderTest {
    private val cases = File(File("../..").canonicalFile, "tune/reel_cases")   // gradle runs tests in android/app
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private class Rgb(override val w: Int, override val h: Int, val px: IntArray) : Pixels {
        override fun pixel(x: Int, y: Int) = px[y * w + x]
    }

    private fun load(name: String): Rgb {
        val f = File(cases, "$name.rgb")
        assumeTrue("missing $f", f.exists())
        val b = ByteBuffer.wrap(f.readBytes()); val w = b.int; val h = b.int
        return Rgb(w, h, IntArray(w * h) { (b.get().toInt() and 0xFF shl 16) or (b.get().toInt() and 0xFF shl 8) or (b.get().toInt() and 0xFF) })
    }

    private fun read(case: String, config: String): ReelReader.Reel? {
        val f = load(case)
        val ctx = android.content.ContextWrapper(null)
        Settings.load(ctx)                                      // creates the built-in configs
        File(dir, "active_profile.txt").writeText(config)
        Settings.load(ctx)
        assertEquals(config, Settings.activeProfile(ctx))
        return ReelReader.read(f).also { println("$case [$config]: " + (it?.let { r -> "fish %.3f bar %.3f w %.3f".format(r.fish, r.bar, r.barWidth) } ?: "none")) }
    }

    /** A reel is found, with fish and bar where they are on the screenshot (fractions of width). */
    private fun reel(case: String, config: String, fish: Float, bar: Float) {
        val r = read(case, config); assertNotNull("$case: no reel", r)
        assertEquals("$case fish", fish, r!!.fish, 0.01f)
        assertEquals("$case bar", bar, r.bar, if (config == "Oppressor") 0.03f else 0.01f)
    }

    @Test fun defaultReels() { reel("default_user1", "Default", 0.500f, 0.500f); reel("default_s8", "Default", 0.524f, 0.469f) }
    @Test fun castbound() = reel("castbound_151432", "Castbound", 0.490f, 0.426f)
    @Test fun astraeus() = reel("astraeus_151616", "Astraeus Serenade", 0.500f, 0.501f)
    @Test fun glorp() { reel("glorp_154224", "Blade Of Glorp", 0.487f, 0.395f); reel("glorp_153733", "Blade Of Glorp", 0.500f, 0.495f) }
    /** Dark rock behind Glorp's see-through track (x ~0.351-0.356) also matches the fish colours. It used to be
     *  averaged in with the real fish line (0.500); now the tall thin line wins (2026-12-04). */
    /** Tryhard (2026-12-04): bright red bar 1139..1284 px, fish pill at ~1212; the live run found no reel. */
    @Test fun tryhard() = reel("tryhard_175100", "Tryhard", 0.500f, 0.500f)

    /** Pinion Aria (2026-12-04): pastel bar ~1070..1355 px with a cyan glow, cyan->violet fish line at ~1211. */
    @Test fun pinion() = reel("pinion_175117", "Pinion Aria", 0.500f, 0.500f)

    /** Fabulous Rod (2026-12-04): pink-white bar 984..1439 px, pink fish line at 1211. */
    @Test fun fabulous() = reel("fabulous_220032", "Fabulous Rod", 0.500f, 0.500f)

    /** Requiem (2026-12-04): teal-green bar 923..1491 px, dark teal fish line at ~1211. */
    @Test fun requiem() = reel("requiem_223525", "Requiem", 0.500f, 0.498f)

    /** Oppressor frames from the full-res clip (2026-12-04, checked by eye): the dagger sits at ~0.500 (0.58 in the
     *  dark-bar frame, not readable), the bar 0.499 wide 0.16. Frets, teal water and ink must not be the fish; slash
     *  and ink frames may shift the bar a little (the tracker's jump check covers that). Red (stunned) and dark bars
     *  aren't read. Each frame is read cold (no last fish). */
    @Test fun oppressorFrames() {
        for (c in listOf("opp_143", "opp_209", "opp_290", "opp_309", "opp_360", "opp_376", "opp_430", "opp_443", "opp_500", "opp_562", "opp_626")) {
            ReelReader.resetFish(); reel(c, "Oppressor", 0.500f, 0.499f)
        }
    }

    /** Onirifalx (2026-12-05): light blue bar 984..1439 px, solid black fish line at 1211 (reads like Default). */
    @Test fun onirifalx() = reel("onirifalx_090454", "Onirifalx", 0.500f, 0.500f)

    /** Darkheart (2026-12-05): near-black bar 1114..1309 px with white arrows, black fish line at ~1211. */
    @Test fun darkheart() = reel("darkheart_091735", "Darkheart", 0.500f, 0.500f)

    /** Noiseform (2026-12-08): bright green bar 1059..1364 px with dark arrows on a green-lit track, dark fish line at 1208..1215. */
    @Test fun noiseform() = reel("noiseform_195808", "Noiseform", 0.500f, 0.500f)
    @Test fun noiseformIdle() { assertNull(read("fake_noiseform_idle", "Noiseform")) }

    /** 2026-12-09 screenshots: Poseidon's Lance (white bar 1071..1352, blue glowing middle, grey fish line 434B5B),
     *  Rainbow Cluster (pastel bar 971..1452, white fish line), Chrysalis (lilac bar 1014..1409, black fish line). */
    @Test fun poseidonsLance() = reel("poseidon_184059", "Poseidon's Lance", 0.500f, 0.500f)
    @Test fun rainbowCluster() = reel("rainbow_184116", "Rainbow Cluster Rod", 0.500f, 0.500f)
    @Test fun chrysalis() = reel("chrysalis_184132", "Chrysalis", 0.500f, 0.500f)
    /** Polaris Serenade: the wiki's "Polaris UI" picture scaled onto the track (tune/reel_cases/polaris_wiki.rgb). */
    @Test fun polaris() {
        reel("polaris_wiki", "Polaris Serenade", 0.500f, 0.500f)
        assertTrue("Default must not read it right", read("polaris_wiki", "Default")?.let { kotlin.math.abs(it.bar - 0.5f) > 0.01f || it.barWidth > 0.3f } ?: true)
    }
    /** Dreambreaker (hand video 2026-12-09, full-res frames): white bar 971..1452 with the fish inside; brown bar
     *  784..1264 with the fish (1609..1618) outside. Progress bar: 19% and 43%. */
    @Test fun dreambreaker() {
        reel("dreambreaker_t16", "Dreambreaker", 0.500f, 0.4998f)
        reel("dreambreaker_t26", "Dreambreaker", 0.6656f, 0.4224f)
        assertNull("Default can't see the brown bar", read("dreambreaker_t26", "Default"))
        assertEquals(0.19f, ReelReader.progress(load("dreambreaker_t16"))!!, 0.02f)
        assertEquals(0.43f, ReelReader.progress(load("dreambreaker_t26"))!!, 0.02f)
        assertNull("no progress bar on an idle screen", ReelReader.progress(load("fake_noiseform_idle")))
    }

    /** MiguRod (hand video 2026-12-09, full res): tan bar 1390..1636 / 1070..1316 on a red track, fish pole 1326 / 1234. */
    @Test fun migurod() {
        reel("migurod_t2565", "MiguRod", 0.5476f, 0.6242f)
        reel("migurod_t270", "MiguRod", 0.5091f, 0.4922f)
        for (c in listOf("fake_hotbar", "fake_b0", "fake_noiseform_idle")) assertNull(c, read(c, "MiguRod"))
    }

    /** A white fish colour must not turn menus/hotbar text into a "reel". */
    @Test fun rainbowNotAReel() { for (c in listOf("fake_hotbar", "fake_b0", "fake_noiseform_idle", "fake_duskwire_idle")) assertNull(c, read(c, "Rainbow Cluster Rod")) }

    @Test fun glorpScreenshotLime() = reel("glorp_175136", "Blade Of Glorp", 0.500f, 0.495f)

    /** Synthetic Glorp frame like the 2026-12-04 video: lime bar 0.55-0.675, thin tall fish line at 0.608,
     *  and a wide, tall rock-coloured blob at 0.346 on the track. The old average read ~0.42. */
    @Test fun glorpRockIsNotTheFish() {
        val ctx = android.content.ContextWrapper(null)
        Settings.load(ctx); File(dir, "active_profile.txt").writeText("Blade Of Glorp"); Settings.load(ctx)
        val w = 2424; val h = 1080; val y = (0.833f * h).toInt()
        val px = IntArray(w * h) { 0x1C2425 }                                    // dark track (28,36,37)
        fun box(x0: Int, x1: Int, y0: Int, y1: Int, c: Int) { for (yy in y0..y1) for (xx in x0..x1) px[yy * w + xx] = c }
        box((0.55f * w).toInt(), (0.675f * w).toInt(), y - 18, y + 18, 0xB9EB76)  // lime bar
        val fx = (0.608f * w).toInt(); box(fx - 4, fx + 3, y - 23, y + 23, 0x566B3C) // fish line over the bar (olive)
        val rx = (0.346f * w).toInt(); box(rx - 11, rx + 10, y - 20, y + 20, 0x28312D) // rock: fish-core colour, wide
        ReelReader.resetFish()
        val r = ReelReader.read(Rgb(w, h, px)); assertNotNull(r)
        assertEquals("fish", 0.608f, r!!.fish, 0.004f)
        // and it sticks with the fish next frame
        assertEquals("fish again", 0.608f, ReelReader.read(Rgb(w, h, px))!!.fish, 0.004f)
    }
    @Test fun harpoon() = reel("harpoon_user_shot", "Halibut Harpoon", 0.500f, 0.414f)
    // Measured by eye on the screenshots: Default skin bar 958..1466 px, Lucis 885..1376, fish pill at 1211.
    @Test fun masterlineBothSkins() {
        reel("masterline_default", "Masterline Rod", 0.4996f, 0.5000f)
        // Pale mode (2026-12-07, live video): the whole cream->cyan bar 0.395-0.603, not just its brightest middle (0.15).
        val w = read("masterline_default", "Masterline Rod")!!.barWidth
        assertTrue("default width $w", w > 0.2f && w < 0.215f)
        reel("masterline_lucis", "Masterline Rod", 0.4996f, 0.4664f)
        // Live 2026-12-02 Lucis reels logged bar widths 0.045-0.064 (real 0.197); cause not found yet. Checked
        // here: with the fish visible on the middle row too (fishing line painted off the pill), Lucis still
        // reads right (the middle row's yellow pieces fail the 85% fill rule on this frame).
        reel("masterline_lucis_noline", "Masterline Rod", 0.4996f, 0.4664f)
        assertTrue("Lucis width", read("masterline_lucis_noline", "Masterline Rod")!!.barWidth > 0.15f)
    }
    // Black bar 1147..1277 px (true centre 0.5000; the grey left end is skipped, bias corrects), fish 1211.
    @Test fun duskwire() {
        reel("duskwire", "Duskwire", 0.4996f, 0.5000f)
        // Darkness mode must not take dark scenery for a bar (idle screen with bait text, other screens).
        for (fake in listOf("fake_duskwire_idle", "fake_hotbar", "fake_b0")) assertNull(fake, read(fake, "Duskwire"))
    }

    // Red bar 930..1377 px (centre 0.4760), grey fish handle 1362..1370 (0.5634). Stripes split the bar: width short.
    @Test fun recordBreaker() { reel("record_breaker", "Record Breaker", 0.5634f, 0.4760f) }

    /** Lemonade Serenade (hand video 2026-12-11, full res): yellow bar 1010..1447, fish line 1162..1169. */
    @Test fun lemonade() {
        reel("lemonade_t20", "Lemonade Serenade", 0.4808f, 0.5068f)
        for (c in listOf("fake_hotbar", "fake_b0", "fake_noiseform_idle")) assertNull(c, read(c, "Lemonade Serenade"))
    }

    /** Apollo's Sunshot (hand video 2026-12-11, full res): box edges 996 (orange) .. 1371 (yellow), fish line ~1261. */
    @Test fun apollo() {
        reel("apollo_t62", "Apollo's Sunshot", 0.5202f, 0.4882f)
        for (c in listOf("fake_hotbar", "fake_b0", "fake_noiseform_idle")) assertNull(c, read(c, "Apollo's Sunshot"))
    }

    /** Maelstrom (hand video 2026-12-11, full res): lavender bar 1076..1617 (arrows included), fish line 1208..1216
     *  (a red fishing line crosses it on row 900-905 in this frame; the bar rows above/below still read). */
    @Test fun maelstrom() {
        reel("maelstrom_t15", "Maelstrom", 0.5000f, 0.5555f)
        for (c in listOf("fake_hotbar", "fake_b0", "fake_noiseform_idle")) assertNull(c, read(c, "Maelstrom"))
    }

    @Test fun notAReel() { assertNull(read("fake_hotbar", "Default")); assertNull(read("fake_b0", "Default")) }
}
