package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.toArgb
import com.wintercogs.beyonddimensions.client.ui.theme.BdDesign
import com.wintercogs.beyonddimensions.client.ui.theme.BdPalette
import dev.compixel.ui.ore.theme.OreColors
import dev.compixel.ui.theme.ColorSchemes
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import java.io.InputStream
import java.util.EnumMap

class Bd091Art(
    private val open: (ResourceLocation) -> InputStream = { Minecraft.getInstance().resourceManager.open(it) },
    private val schemes: () -> ColorSchemes = Bd091Bridge::schemes,
) : BdClientArt {
    override fun colors(): BdFrameColors {
        val colors = schemes().colors(BdDesign.colorOwner)
        return with(OreColors) {
            BdFrameColors(
                outline = colors[frameEdge].toArgb(), light = colors[highlight].toArgb(), dark = colors[shadow].toArgb(),
                window = colors[panel].toArgb(), screen = colors[canvas].toArgb(),
                sunken = colors[field].toArgb(), surface = colors[hovered].toArgb(),
                text = colors[text].toArgb(), muted = colors[mutedText].toArgb(),
                accent = BdPalette.conduitEnd(colors).toArgb(), bright = BdPalette.conduitStart(colors).toArgb(),
                online = colors[success].toArgb(), activeEdge = colors[focus].toArgb(), hoverEdge = colors[border].toArgb(),
                slot = colors[slot].toArgb(), shadow = colors[slotEdge].toArgb(),
                highlight = colors[slotRim].toArgb(), marker = colors[slotHoverEdge].toArgb(),
                amountColor = colors[slotAmount].toArgb(), amountShadow = colors[slotAmountShadow].toArgb(),
            )
        }
    }

    private val icons = EnumMap<BdIcon, BdGlyph>(BdIcon::class.java)

    override fun resourcesReloaded() = icons.clear()

    override fun glyph(icon: BdIcon): BdGlyph = icons.getOrPut(icon) {
        try {
            open(location(icon)).use(BdPixelSvg::read).also {
                // The network status and picker reserve at most ten pixels for ink.
                require(it.width <= 10 && it.height <= 10)
            }
        } catch (_: Exception) {
            // Missing and unsupported resources also stay cached until the next pack reload.
            BdGlyph(7, 7, intArrayOf())
        }
    }

    private fun location(icon: BdIcon): ResourceLocation {
        fun svg(name: String, namespace: String = "compixel") =
            ResourceLocation.fromNamespaceAndPath(namespace, "icons/16/$name.svg")
        return when (icon) {
            BdIcon.Main -> svg("storage", "beyonddimensions")
            BdIcon.Crafting -> svg("workbench", "beyonddimensions")
            BdIcon.Switch -> svg("switch_network", "beyonddimensions")
            BdIcon.Close -> svg("close")
            BdIcon.Info -> svg("information")
            BdIcon.Search -> svg("search")
            BdIcon.Funnel -> svg("filter")
            BdIcon.Pencil -> svg("edit")
            BdIcon.ToStorage -> svg("upload")
            BdIcon.ArrowUp -> svg("arrow-up")
            BdIcon.ArrowDown -> svg("arrow-down")
            BdIcon.ArrowRight -> svg("arrow-right")
            BdIcon.ChevronLeft -> svg("chevron-left")
            BdIcon.ChevronRight -> svg("chevron-right")
            BdIcon.ChevronDown -> svg("chevron-down")
        }
    }
}
