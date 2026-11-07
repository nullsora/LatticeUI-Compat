package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.ClientHostGeometry
import com.nullsora.latticeui.api.client.HostGuiRect
import com.nullsora.latticeui.api.client.ClientUiDiagnostics
import com.nullsora.latticeui.api.client.ClientUiDiagnostics.Stage
import mezz.jei.api.gui.handlers.IGlobalGuiHandler
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.Rect2i
import kotlin.math.ceil
import kotlin.math.floor

/** Public presentation-only seam, independent of the query runtime and its availability. */
class JeiExtraAreas(
    private val currentScreen: () -> Screen? = { Minecraft.getInstance()?.screen },
    private val occupiedAreas: (Screen) -> List<HostGuiRect> = ClientHostGeometry::occupiedAreas,
) : IGlobalGuiHandler {
    override fun getGuiExtraAreas(): Collection<Rect2i> {
        val screen = currentScreen() ?: return emptyList()
        val diagnostic = ClientUiDiagnostics.begin(Stage.JEI_EXTRA_AREAS, screen)
        try {
            return occupiedAreas(screen).mapNotNull { area ->
                val left = floor(area.x)
                val top = floor(area.y)
                val right = ceil(area.x + area.width)
                val bottom = ceil(area.y + area.height)
                // The public publisher clips to an Int viewport. Reject unrepresentable external
                // snapshots instead of overflowing Rect2i or rounding their edges inward.
                if (left < Int.MIN_VALUE || top < Int.MIN_VALUE || right > Int.MAX_VALUE || bottom > Int.MAX_VALUE ||
                    right - left !in 1.0..Int.MAX_VALUE.toDouble() || bottom - top !in 1.0..Int.MAX_VALUE.toDouble()) null
                else Rect2i(left.toInt(), top.toInt(), (right - left).toInt(), (bottom - top).toInt())
            }
        } finally { diagnostic?.close() }
    }
}
