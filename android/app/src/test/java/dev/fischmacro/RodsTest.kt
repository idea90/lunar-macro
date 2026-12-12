package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The rod picker (Settings → Rods): every rod maps to the right config, and a pick switches to it. */
class RodsTest {
    private lateinit var dir: File
    private val ctx = android.content.ContextWrapper(null)

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir; Settings.load(ctx) }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private fun rods() = Rods.list(ctx).associateBy { it.name }

    @Test fun builtInRodsGetTheirConfig() {
        val r = rods()
        assertEquals("Tryhard", r.getValue("Tryhard Rod").config)
        assertEquals("Duskwire", r.getValue("Duskwire").config)
        assertEquals("Fabulous Rod", r.getValue("Fabulous Rod").config)
        assertEquals("Rainbow Cluster Rod", r.getValue("Rainbow Cluster Rod").config)
        assertEquals("Dreambreaker", r.getValue("Dreambreaker").config)
        // not in the wiki list, but a built-in config names them, so they still show
        assertEquals("Pinion Aria", r.getValue("Pinion Aria").config)
        assertEquals("Masterline Rod", r.getValue("Masterline Rod").config)
    }

    @Test fun plainRodsUseDefault() {
        val r = rods()
        for (n in listOf("Flimsy Rod", "Lucky Rod", "Poseidon Rod", "Kings Rod", "Rod Of The Depths", "Trident Rod"))
            assertEquals(n, Settings.DEFAULT_CONFIG, r.getValue(n).config)
    }

    /** Every config that names a rod gets at least one row, and names show once. */
    @Test fun everyConfigIsReachable() {
        val list = Rods.list(ctx)
        assertEquals(list.size, list.map { Rods.key(it.name) }.toSet().size)
        for (c in Settings.profileNames(ctx)) if (Settings.rodNamesOf(ctx, c).isNotEmpty())
            assertTrue(c, list.any { it.config == c })
    }

    @Test fun pickingSwitchesConfigAndIsRemembered() {
        val harpoon = rods().getValue("Halibut Harpoon")
        assertEquals(null, Rods.choose(ctx, harpoon))
        assertEquals("Halibut Harpoon", Settings.activeProfile(ctx))
        assertEquals("Halibut Harpoon", Rods.pickedFor(ctx, "Halibut Harpoon"))
        // switching config another way hides the pick
        Settings.loadProfile(ctx, Settings.DEFAULT_CONFIG)
        assertEquals(null, Rods.pickedFor(ctx, Settings.DEFAULT_CONFIG))
    }
}
