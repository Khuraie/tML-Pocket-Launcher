package app.com.tmlpocket.feature.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerrariaRichTextTest {

    @Test
    fun parsesTerrariaColorTagsWithSpacesAndPunctuation() {
        val sample = """
            [c/FFE900:This mod allows you to zoom in and out much]
            [c/FFE900:further than what's possible in Vanilla.]

            [c/C4C4C4:   Changing the Zoom slider or Pressing the]
            [c/C4C4C4:   (not the ones on the numpad) will zoom your]
        """.trimIndent()

        val rich = formatTerrariaRichText(sample, darkSurface = true)
        assertFalse("Must not leak raw [c/ tags: ${rich.text}", rich.text.contains("[c/"))
        assertTrue(rich.text.contains("This mod allows you to zoom in and out much"))
        assertTrue(rich.text.contains("(not the ones on the numpad) will zoom your"))
        assertTrue("Expected colored SpanStyles", rich.spanStyles.size >= 4)
    }

    @Test
    fun stripsItemGlyphAndNestedTagsInsideColor() {
        val sample = "[c/FF5555:Boost [i:123] [i/s5:Wood] damage [n:Player1] [g:0]]"
        val plain = stripTerrariaAndBbCode(sample)
        assertEquals("Boost   damage Player1", plain)
    }

    @Test
    fun handlesInterleavedBbCodeAndTerrariaColorWithoutCrashing() {
        val sample = "[b][c/FFE900:Gold bold[/b] tail] normal"
        val rich = formatTerrariaRichText(sample, darkSurface = true)
        assertEquals("Gold bold tail normal", rich.text)
    }

    @Test
    fun parsesSteamBbCodeAndStripsGithubVersionSummary() {
        val sample = """
            [h1]BetterZoom[/h1]
            [b]Bold[/b] and [i]italic[/i] with [url=https://github.com/example]GitHub[/url]
            [list][*]First item[*]Second item[/list]
            [img]https://example.com/shot.png[/img]
            [quote=GithubActions(Don't Modify)]Version Summary: 2024.11:5.2.3[/quote]
        """.trimIndent()

        val rich = formatTerrariaRichText(sample, darkSurface = true)
        assertFalse(rich.text.contains("[h1]"))
        assertFalse(rich.text.contains("[b]"))
        assertFalse(rich.text.contains("[url"))
        assertFalse(rich.text.contains("[img]"))
        assertFalse(rich.text.contains("Version Summary"))
        assertTrue(rich.text.contains("BetterZoom"))
        assertTrue(rich.text.contains("• First item"))
        assertTrue(rich.text.contains("• Second item"))
        assertTrue(rich.text.contains("GitHub"))
    }

    @Test
    fun handlesMalformedOrUnclosedTagsWithoutCrashing() {
        val sample = "[c/FFE900:Unclosed gold text with [b]bold"
        val rich = formatTerrariaRichText(sample, darkSurface = true)
        assertEquals("Unclosed gold text with bold", rich.text)
    }

    @Test
    fun ranksRealFlagshipModsAboveZeroSubClonesAndMatchesInternalName() {
        val fakeClone = scoreWorkshopMatch("Calamity", "", subs = 0, votes = 0, query = "calamity")
        val unrelatedGiant = scoreWorkshopMatch("Unrelated Giant Mod", "", subs = 2_000_000, votes = 40_000, query = "calamity")
        val realCalamity = scoreWorkshopMatch("[c/FF4444:Calamity Mod]", "CalamityMod", subs = 3_000_000, votes = 80_000, query = "calamity")
        val wrath = scoreWorkshopMatch("Calamity: Wrath of the Gods", "NoxusBoss", subs = 1_500_000, votes = 25_000, query = "calamity")

        assertTrue("Real Calamity Mod should outrank 0-sub exact clone", realCalamity > fakeClone)
        assertTrue("Real Calamity Mod should outrank unrelated giant", realCalamity > unrelatedGiant)
        assertTrue("Wrath of the Gods should outrank unrelated giant", wrath > unrelatedGiant)

        val wrathByInternal = scoreWorkshopMatch("Calamity: Wrath of the Gods", "NoxusBoss", subs = 1_500_000, votes = 25_000, query = "NoxusBoss")
        val calamityByInternal = scoreWorkshopMatch("Calamity Mod", "CalamityMod", subs = 3_000_000, votes = 80_000, query = "NoxusBoss")
        assertTrue("Internal name NoxusBoss should rank Wrath of the Gods #1", wrathByInternal > calamityByInternal)
    }
}
