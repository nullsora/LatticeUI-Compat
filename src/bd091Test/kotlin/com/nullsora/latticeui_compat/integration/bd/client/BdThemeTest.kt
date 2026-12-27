package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.Color
import com.nullsora.latticeui_compat.integration.bd.shared.BdVersion
import dev.compixel.ui.theme.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException

internal fun bdTestTheme() = BdTheme(Bd091Art { ColorSchemes.Empty })

class BdThemeTest {
    @Test fun `layered packs and user edits update the same frame slots and quantity ink`() {
        val namespace = "beyonddimensions"
        fun layer(source: String, vararg colors: Pair<String, String>) =
            SchemeFile(source, mapOf("format" to 1, "extends" to "default", "colors" to mapOf(*colors)))
        val catalog = ColorSchemeCatalog.create(mapOf(
            SchemeId(namespace, "casing") to listOf(layer("base", "panel" to "#2C3B4C", "slot" to "#101924")),
            SchemeId(namespace, "glass") to listOf(
                layer("base", "panel" to "#000000", "slot" to "#00000052", "canvas" to "#01020304"),
                layer("pack", "panel" to "#0C1018A3", "slotAmountShadow" to "#11121303"),
            ),
        ), mapOf(namespace to listOf(SchemeFile("index", mapOf("format" to 1, "default" to "casing"))))) { error(it) }
        var current = ColorSchemes(catalog, ColorSchemeSettings())
        val theme = BdTheme(Bd091Art { current })
        val frame = theme.frameTint
        theme.refresh()
        assertEquals(0xff2c3b4c.toInt(), frame.argb)
        assertEquals(0xff101924.toInt(), theme.colors.slot)

        fun glass(edits: Map<String, Color>) = ColorSchemes(catalog, ColorSchemeSettings(mapOf(
            namespace to ColorSchemeSettings.Choice("glass", mapOf("glass" to edits)),
        )))
        current = glass(emptyMap())
        theme.refresh()
        assertEquals(0xa30c1018.toInt(), frame.argb)
        assertEquals(0x04010203, theme.colors.screen)
        assertEquals(0x52000000, theme.colors.slot)
        assertEquals(0x03111213, theme.colors.amountShadow)
        current = glass(mapOf("indicator" to Color(0x33010203)))
        theme.refresh()
        assertEquals(0x33010203, theme.colors.marker) // Derived until the player overrides slotHoverEdge.
        current = glass(mapOf(
            "slot" to Color(0x754321ab), "primary" to Color(0xffac4723), "indicator" to Color(0xff314159),
            "slotAmount" to Color(0x60112233), "slotHoverEdge" to Color(0x44010203),
        ))
        theme.refresh()
        assertEquals(0xa30c1018.toInt(), frame.argb)
        assertEquals(0x754321ab, theme.colors.slot)
        assertEquals(0xffac4723.toInt(), theme.colors.accent)
        assertEquals(0xff314159.toInt(), theme.colors.bright)
        assertEquals(0x60112233, theme.colors.amountColor)
        assertEquals(0x03111213, theme.colors.amountShadow)
        assertEquals(0x44010203, theme.colors.marker)
        current = ColorSchemes(catalog, ColorSchemeSettings())
        theme.refresh()
        assertEquals(0xff2c3b4c.toInt(), frame.argb)
        assertEquals(0xff101924.toInt(), theme.colors.slot)
    }

    @Test fun `every mapped icon resolves from the installed jars into disjoint GUI pixels`() {
        assertEquals(Bd091Art::class.java, loadBdClientArt(BdVersion.V091).javaClass)
        val paths = mutableSetOf<String>()
        val art = Bd091Art(open = {
            val path = "/assets/${it.namespace}/${it.path}"
            paths += path
            requireNotNull(javaClass.getResourceAsStream(path)) { path }
        })
        for (icon in BdIcon.entries) {
            val glyph = art.glyph(icon)
            assertTrue(glyph.runs.isNotEmpty(), "$icon (${paths.last()})")
            assertTrue(glyph.width in 1..10 && glyph.height in 1..10, icon.name)
            val pixels = mutableSetOf<Pair<Int, Int>>()
            for (i in glyph.runs.indices step 4) {
                val y = glyph.runs[i + 1]
                assertEquals(1, glyph.runs[i + 3])
                for (x in glyph.runs[i] until glyph.runs[i] + glyph.runs[i + 2]) {
                    assertTrue(x in 0 until glyph.width && y in 0 until glyph.height, icon.name)
                    assertTrue(pixels.add(x to y), icon.name)
                }
            }
            assertSame(glyph, art.glyph(icon))
        }
        assertEquals(BdIcon.entries.size, paths.size)
        assertEquals(3, paths.count { it.startsWith("/assets/beyonddimensions/") })
    }

    private fun svg(path: String) =
        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" shape-rendering="crispEdges">""" +
            """<path fill="currentColor" d="$path"/></svg>"""

    @Test fun `missing invalid and oversized resources use cached labels until reload repairs them`() {
        var document: String? = null
        var opens = 0
        val art = Bd091Art(open = {
            opens++
            document?.byteInputStream() ?: throw FileNotFoundException()
        })
        val valid = svg("M2 2H10V10H2ZM4 4v4h4v-4z")
        for (bad in listOf(null, "", "<!DOCTYPE svg>$valid", valid.replace("currentColor", "url(other.svg)"),
            valid.replace("</svg>", "<use href=\"other.svg\"/></svg>"), valid + " ".repeat(4096),
            svg("M0 0h24v24H0z"), svg("M0 0h24v25H0z"), svg("M0 0h-1v2H0z"), svg("M2 2h4v4z"), svg("M2 2L4 4z"),
            svg("M2 2h4v4H2"), svg("M2 2z"))) {
            document = bad
            art.resourcesReloaded()
            val before = opens
            for (icon in listOf(BdIcon.ToStorage, BdIcon.Close)) {
                val fallback = art.glyph(icon)
                assertTrue(fallback.runs.isEmpty(), bad)
                assertTrue(icon.fallback.isNotBlank())
                assertSame(fallback, art.glyph(icon))
            }
            assertEquals(before + 2, opens)
        }
        document = valid
        assertTrue(art.glyph(BdIcon.Close).runs.isEmpty())
        art.resourcesReloaded()
        val glyph = art.glyph(BdIcon.Close)
        assertEquals(4, glyph.width)
        assertEquals(4, glyph.height)
        assertEquals(12, glyph.runs.indices.step(4).sumOf { glyph.runs[it + 2] }) // hole, opposite winding
        document = svg("M2 2h2v2H2z")
        assertSame(glyph, art.glyph(BdIcon.Close))
        art.resourcesReloaded()
        assertEquals(1, art.glyph(BdIcon.Close).width)
    }
}
