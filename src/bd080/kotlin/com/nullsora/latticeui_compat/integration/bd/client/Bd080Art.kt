package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.toArgb
import com.wintercogs.beyonddimensions.client.ui.kit.BdIcons
import com.wintercogs.beyonddimensions.client.ui.theme.BdColors
import com.wintercogs.beyonddimensions.client.ui.theme.BdDesign
import dev.compixel.ui.theme.Schemes

class Bd080Art(private val schemes: () -> Schemes = Bd080Bridge::schemes) : BdClientArt {
    private val icons = BdIcon.entries.associateWith { icon ->
        Bd080Bridge.glyph(when (icon) {
            BdIcon.Main -> BdIcons.Main
            BdIcon.Crafting -> BdIcons.Crafting
            BdIcon.Switch -> BdIcons.Switch
            BdIcon.Close -> BdIcons.Close
            BdIcon.Info -> BdIcons.Info
            BdIcon.Search -> BdIcons.Search
            BdIcon.Funnel -> BdIcons.Funnel
            BdIcon.Pencil -> BdIcons.Pencil
            BdIcon.ToStorage -> BdIcons.ToStorage
            BdIcon.ArrowUp -> BdIcons.ArrowUp
            BdIcon.ArrowDown -> BdIcons.ArrowDown
            BdIcon.ArrowRight -> BdIcons.ArrowRight
            BdIcon.ChevronLeft -> BdIcons.ChevronLeft
            BdIcon.ChevronRight -> BdIcons.ChevronRight
            BdIcon.ChevronDown -> BdIcons.ChevronDown
        })
    }

    override fun glyph(icon: BdIcon) = icons.getValue(icon)
    override fun resourcesReloaded() = Unit // The pixel runs are constants, not pack resources.

    override fun colors(): BdFrameColors {
        val colors = schemes().colors(BdDesign.owner)
        return with(BdColors) {
            BdFrameColors(
                outline = colors[outline].toArgb(), light = colors[bevelLight].toArgb(), dark = colors[bevelDark].toArgb(),
                window = colors[window].toArgb(), screen = colors[screen].toArgb(),
                sunken = colors[sunken].toArgb(), surface = colors[surface].toArgb(),
                text = colors[text].toArgb(), muted = colors[muted].toArgb(),
                accent = colors[accent].toArgb(), bright = colors[accentDeep].toArgb(), online = colors[online].toArgb(),
                activeEdge = colors[activeEdge].toArgb(), hoverEdge = colors[hoverEdge].toArgb(),
                slot = colors[slot].toArgb(), shadow = colors[slotShadow].toArgb(),
                highlight = colors[slotHighlight].toArgb(), marker = colors[marker].toArgb(),
                amountColor = colors[amount].toArgb(), amountShadow = colors[amountShadow].toArgb(),
            )
        }
    }
}
