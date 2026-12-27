package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.Color
import com.nullsora.latticeui_compat.integration.bd.shared.BdVersion
import com.wintercogs.beyonddimensions.client.ui.kit.BdIcons
import dev.compixel.ui.theme.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal fun bdTestTheme() = BdTheme(Bd080Art { Schemes.Empty })

class BdThemeTest {
    @Test fun `pack selection and per-role player edits recolor an existing frame and slots together`() {
        val namespace = "beyonddimensions"
        val catalog = SchemeCatalog.create(mapOf(
            SchemeId(namespace, "casing") to listOf(SchemeFile("base", mapOf("format" to 1,
                "colors" to mapOf("window" to "#2C3B4C", "slot" to "#101924")))),
            SchemeId(namespace, "glass") to listOf(SchemeFile("pack", mapOf("format" to 1,
                "colors" to mapOf("window" to "#0C1018A3", "slot" to "#00000052")))),
        ), emptyMap()) { error(it) }
        var current = Schemes(catalog, SchemeSettings())
        val theme = BdTheme(Bd080Art { current })
        val frame = theme.frameTint
        theme.refresh()
        assertEquals(0xff2c3b4c.toInt(), frame.argb)
        assertEquals(0xff101924.toInt(), theme.colors.slot)
        val edits = mapOf("glass" to mapOf("slot" to Color(0x754321AB), "accent" to Color(0xffac4723)))
        current = Schemes(catalog, SchemeSettings(mapOf(namespace to SchemeSettings.Choice("glass", edits))))
        theme.refresh()
        assertEquals(0xa30c1018.toInt(), frame.argb)
        assertEquals(0x754321ab, theme.colors.slot)
        assertEquals(0xffac4723.toInt(), theme.colors.marker)
        current = Schemes(catalog, SchemeSettings())
        theme.refresh()
        assertEquals(0xff2c3b4c.toInt(), frame.argb)
        assertEquals(0xff101924.toInt(), theme.colors.slot)
    }

    @Test fun `legacy adapter loads every original pixel glyph without launching Minecraft`() {
        val art = loadBdClientArt(BdVersion.V080)
        assertEquals(Bd080Art::class.java, art.javaClass)
        assertEquals(BdIcons.Main.width, art.glyph(BdIcon.Main).width)
        assertEquals(BdIcons.ChevronDown.height, art.glyph(BdIcon.ChevronDown).height)
        for (icon in BdIcon.entries) {
            val glyph = art.glyph(icon)
            assertTrue(glyph.runs.isNotEmpty(), icon.name)
            assertEquals(0, glyph.runs.size % 4)
            for (i in glyph.runs.indices step 4) {
                assertTrue(glyph.runs[i] + glyph.runs[i + 2] <= glyph.width)
                assertTrue(glyph.runs[i + 1] + glyph.runs[i + 3] <= glyph.height)
            }
            art.resourcesReloaded()
            assertSame(glyph, art.glyph(icon))
        }
    }
}
