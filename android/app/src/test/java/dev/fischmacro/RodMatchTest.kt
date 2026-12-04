package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Auto-pick: hotbar text (ML Kit OCR, which makes small mistakes) -> config. Real OCR lines from the logs. */
class RodMatchTest {
    private lateinit var dir: File
    private val ctx = android.content.ContextWrapper(null)

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir; Settings.load(ctx) }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private fun pick(text: String) = Settings.configForRod(ctx, text)

    @Test fun readsRightNames() {
        assertEquals("Halibut Harpoon", pick("Starforged Spirit Halibut Harpoon"))
        assertEquals("Masterline Rod", pick("Empyrean | Sea Prince Masterline Rod"))
        assertEquals("Bellonas Waraxe", pick("Herculean Invincible Bellona's Waraxe"))
        assertEquals("Duskwire", pick("Tropical Invincible Duskwire"))
    }

    /** Live 2026-12-03: one misread letter switched Halibut Harpoon to Default between catches. */
    @Test fun toleratesSmallOcrMistakes() {
        assertEquals("Halibut Harpoon", pick("Śtarforged Spirit Halibut LHarpoon"))
        assertEquals("Halibut Harpoon", pick("Starforged Spirit Halbut Harpoon"))
        assertEquals("Blade Of Glorp", pick("Blade 0f Glorp"))
    }

    @Test fun otherRodsDontMatch() {
        assertNull(pick("Stable Reinforced Crystal Crasher"))
        assertNull(pick("Equipment Bag"))
        assertNull(pick("Sundial Totem"))
    }
}
