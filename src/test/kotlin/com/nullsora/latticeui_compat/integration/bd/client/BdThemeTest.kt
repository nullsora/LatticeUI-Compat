package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.wintercogs.beyonddimensions.client.ui.theme.BdColors
import dev.compixel.ui.theme.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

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
        val theme = BdTheme { current }
        val frame = theme.frameTint
        theme.refresh()
        assertEquals(0xff2c3b4c.toInt(), frame.argb)
        assertEquals(0xff101924.toInt(), theme.colors[BdColors.slot].toArgb())
        val edits = mapOf("glass" to mapOf("slot" to Color(0x754321AB), "accent" to Color(0xffac4723)))
        current = Schemes(catalog, SchemeSettings(mapOf(namespace to SchemeSettings.Choice("glass", edits))))
        theme.refresh()
        assertEquals(0xa30c1018.toInt(), frame.argb)
        assertEquals(0x754321ab, theme.colors[BdColors.slot].toArgb())
        assertEquals(0xffac4723.toInt(), theme.colors[BdColors.marker].toArgb())
    }
}
