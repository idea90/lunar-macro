package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Properties

/**
 * The config migrations (Settings.seedProfiles, v2..v19) rewrite users' config files once. These tests
 * check that they add what they should, keep what the user tuned, and never run twice.
 */
class SettingsMigrationTest {
    private lateinit var dir: File
    private val ctx = android.content.ContextWrapper(null)   // only passed through: files go to `dir`
    private val profiles get() = File(dir, "profiles")

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private fun props(name: String) = Properties().apply { File(profiles, "$name.properties").inputStream().use { load(it) } }
    private fun write(name: String, vararg kv: Pair<String, String>) {
        profiles.mkdirs()
        File(profiles, "$name.properties").writeText(kv.joinToString("\n") { "${it.first}=${it.second}" })
    }

    @Test fun upgradeFromV5KeepsUserTuningAndAddsNewConfigs() {
        write("Default", "accelHold" to "0.6", "accelRelease" to "1.5", "latency" to "0.05")   // old defaults
        write("Tryhard", "castHoldMs" to "1234", "fishColors" to "481416:30")               // user-tuned
        for (v in 2..5) File(profiles, ".configs_v$v").writeText("1")
        File(dir, "active_profile.txt").writeText("Default")

        Settings.load(ctx)

        // v6: Default moved to steady pulses + measured physics (it still had the old defaults)
        assertEquals("pulse", Settings.text("reelStyle"))
        assertEquals("0.56", Settings.text("accelRelease"))
        // the user's own value in another config is untouched
        assertEquals("1234", props("Tryhard").getProperty("castHoldMs"))
        assertEquals("Tryhard Rod", props("Tryhard").getProperty("rodNames"))   // v19
        // v7..v14: new rod configs exist, Glorp got its fish-edge setting
        for (n in listOf("Halibut Harpoon", "Bellonas Waraxe", "Astraeus Serenade", "Castbound", "Blade Of Glorp", "Masterline Rod", "Duskwire"))
            assertTrue("$n missing", File(profiles, "$n.properties").exists())
        assertEquals("on", props("Halibut Harpoon").getProperty("noteChase"))
        assertEquals("280", props("Blade Of Glorp").getProperty("fishRim"))
        // v15: smart bar tracking in every config, the user's other values kept
        assertTrue(props("Tryhard").getProperty("barTracking") in listOf(null, "smart"))   // missing = default = smart
        assertEquals("481416:30", props("Tryhard").getProperty("fishColors"))
        for (v in 6..19) assertTrue("marker v$v", File(profiles, ".configs_v$v").exists())

        // A later edit by the user survives the next load: migrations don't run again.
        Settings.save(ctx, Settings.fields.associate { it.key to Settings.text(it.key) } + ("accelHold" to "0.33"))
        Settings.load(ctx)
        assertEquals("0.33", Settings.text("accelHold"))
    }

    @Test fun upgradeFromV14TurnsOnSmartBar() {
        write("Default", "barTracking" to "classic", "castHoldMs" to "777")
        for (v in 2..14) File(profiles, ".configs_v$v").writeText("1")
        File(dir, "active_profile.txt").writeText("Default")
        Settings.load(ctx)
        assertEquals("smart", Settings.text("barTracking"))
        assertEquals("777", Settings.text("castHoldMs"))
        // Chosen again by the user afterwards: stays (v15 runs once).
        Settings.save(ctx, Settings.fields.associate { it.key to Settings.text(it.key) } + ("barTracking" to "classic"))
        Settings.load(ctx)
        assertEquals("classic", Settings.text("barTracking"))
    }

    @Test fun upgradeFromV17SpeedsUpHarpoonButKeepsUserValues() {
        write("Halibut Harpoon", "lostMs" to "1500", "afterCatchMs" to "2500", "castHoldMs" to "800")
        for (v in 2..17) File(profiles, ".configs_v$v").writeText("1")
        Settings.load(ctx)
        val p = props("Halibut Harpoon")
        assertEquals("700", p.getProperty("lostMs"))          // was the old default: updated
        assertEquals("2500", p.getProperty("afterCatchMs"))   // the user's own value: kept
        assertEquals("800", p.getProperty("castHoldMs"))
    }

    @Test fun freshInstallCreatesEveryBuiltInConfig() {
        Settings.load(ctx)
        val names = profiles.listFiles { f -> f.name.endsWith(".properties") }!!.map { it.name.removeSuffix(".properties") }.toSet()
        for (n in listOf("Default", "Tryhard", "Pinion Aria", "Rhythm rod", "Lullaby Rod", "Stellarwave Melody",
                "Halibut Harpoon", "Bellonas Waraxe", "Astraeus Serenade", "Castbound", "Blade Of Glorp", "Masterline Rod", "Duskwire"))
            assertTrue("$n missing", n in names)
        assertEquals("pulse", Settings.text("reelStyle"))
        for (v in 2..19) assertTrue("marker v$v", File(profiles, ".configs_v$v").exists())
    }
}
