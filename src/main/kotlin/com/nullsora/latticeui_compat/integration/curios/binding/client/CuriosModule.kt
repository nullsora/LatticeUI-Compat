package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.mojang.blaze3d.systems.RenderSystem
import com.nullsora.latticeui.api.client.ClientModule
import com.nullsora.latticeui.api.client.ClientModuleFactory
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInputReply
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverArea
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverPart
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotAppearance
import com.nullsora.latticeui_compat.integration.curios.binding.client.CuriosStripWindow.Companion.PITCH
import com.nullsora.latticeui_compat.integration.curios.binding.client.CuriosStripWindow.Projection
import com.nullsora.latticeui_compat.integration.curios.binding.client.CuriosStripWindow.Strip
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import java.util.Locale

internal class CuriosModule(
    private val context: ModuleClientContext,
    appearance: (String, ItemStack, CuriosCellFlags) -> ModuleSlotAppearance? = CuriosAppearance::of,
    hasTexture: (ResourceLocation) -> Boolean = CuriosAppearance::hasTexture,
) : ClientModule {
    private val window = CuriosStripWindow(context, appearance, hasTexture)
    private var closed = false

    override fun tick(state: ModuleClientSnapshot) {
        if (!closed && state.contentVisible) window.update(state)
    }

    override fun render(frame: ModuleRenderFrame) {
        if (closed || !frame.state.contentVisible) return
        val current = window.current(frame.state)
        if (current != null) drawCosmeticCells(frame, current, current.base)
        val message = message(current) ?: return
        drawStatus(frame, current?.strip ?: Strip(frame.state), current)
        if (frame.hovered) tooltip(frame, message)
    }

    private fun drawStatus(frame: ModuleRenderFrame, strip: Strip, current: Projection?) {
        val unavailable = window.failure != null || window.status == ModuleInventoryStatus.UNAVAILABLE
        val color = when {
            window.busy -> 0xFFE4BE66
            unavailable -> 0xFFE69183
            else -> 0xFFB6C0CE
        }.toInt()
        val blank = current?.base?.size ?: 0
        if (blank < strip.tracks) {
            val bounds = strip.bounds(blank * PITCH, 0, PITCH, PITCH)
            val glyph = when {
                window.busy -> "..."
                unavailable -> "!"
                current == null || window.status == ModuleInventoryStatus.WAITING -> "..."
                else -> "-"
            }
            frame.gui.drawCenteredString(Minecraft.getInstance().font, glyph, bounds.x + 9, bounds.y + 5, color)
        } else {
            // A status indicator may touch the frame, but never covers a live slot.
            val y = if (current?.hover?.forward == false && strip.horizontal) PITCH - 1 else 0
            frame.gui.fill(1, y, 6, y + 1, color)
        }
    }

    override fun renderInventoryHover(frame: ModuleRenderFrame, area: ModuleInventoryHoverArea, part: ModuleInventoryHoverPart) {
        if (closed || !frame.state.contentVisible) return
        val current = window.current(frame.state)?.takeIf { it.hover == area } ?: return
        when (part) {
            ModuleInventoryHoverPart.BACKGROUND -> drawCosmeticCells(frame, current, current.overflow)
            ModuleInventoryHoverPart.CONTROLS -> {
                val status = message(current)
                val label = drawModeButton(frame, current)
                if (frame.hovered) {
                    val hint = if (!area.controls && current.stock.hasCosmetics) curiosText("compact_controls") else null
                    (status ?: label ?: hint)?.let { tooltip(frame, it) }
                }
            }
        }
    }

    private fun drawCosmeticCells(frame: ModuleRenderFrame, current: Projection, cells: List<CuriosStripWindow.Cell>) {
        if (cells.isEmpty() || !current.stock.selected.cosmetic) return
        val gui = frame.gui
        blended {
            for (cell in cells) {
                val placement = cell.placement
                if (!placement.key.startsWith("c:")) continue
                val x = placement.x - 1
                val y = placement.y - 1
                if (current.hasInventoryTexture) gui.blit(CuriosAppearance.INVENTORY_TEXTURE, x, y, 32, 50, PITCH, PITCH)
                else gui.fill(x + 1, y + PITCH - 4, x + PITCH - 1, y + PITCH - 1, 0xA0871FC4.toInt())
            }
        }
    }

    private fun drawModeButton(frame: ModuleRenderFrame, current: Projection): Component? {
        val (bounds, texture) = current.modeButton ?: return null
        val hovered = frame.hovered && bounds.contains(frame.mouseX, frame.mouseY)
        val enabled = window.canSwitchMode
        val cosmetic = current.stock.selected.cosmetic
        val background = when {
            !enabled -> 0xFF282C32
            hovered -> 0xFF566372
            else -> 0xFF3B424B
        }
        val gui = frame.gui
        gui.fill(bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height, background.toInt())
        if (texture != null) blended {
            gui.blit(texture, bounds.x, bounds.y, bounds.width, bounds.height, 0f, 0f, 20, 17, 20, 17)
        } else {
            gui.drawCenteredString(Minecraft.getInstance().font, if (cosmetic) "C" else "F",
                bounds.x + bounds.width / 2, bounds.y + (bounds.height - 9) / 2, if (enabled) 0xFFFFFF else 0x929AA8)
        }
        return if (hovered) curiosText("switch_mode", curiosText(if (cosmetic) "cosmetic" else "functional")) else null
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        if (closed) return ModuleInputReply()
        val state = context.snapshot() ?: return ModuleInputReply()
        return window.input(state, event)
    }

    private fun message(current: Projection?): Component? {
        val rejected = window.failure
        return when {
            window.busy -> curiosText("pending")
            rejected != null -> curiosText("rejected", Component.translatable(
                "screen.latticeui_compat.command.${rejected.name.lowercase(Locale.ROOT)}"))
            window.status == ModuleInventoryStatus.UNAVAILABLE -> curiosText("unavailable")
            window.status == ModuleInventoryStatus.WAITING || current == null -> curiosText("waiting")
            current.stock.total == 0 -> curiosText("empty")
            else -> null
        }
    }

    override fun invalidated(reason: ModuleInvalidation) {
        window.invalidated(reason)
    }

    override fun close() {
        closed = true
        window.reset()
    }

    companion object {
        val factory = ClientModuleFactory { CuriosModule(it) }

        private fun tooltip(frame: ModuleRenderFrame, message: Component) {
            frame.tooltip { it.renderTooltip(Minecraft.getInstance().font, message, frame.screenMouseX.toInt(), frame.screenMouseY.toInt()) }
        }

        private inline fun blended(draw: () -> Unit) {
            RenderSystem.defaultBlendFunc()
            RenderSystem.enableBlend()
            try {
                draw()
            } finally {
                RenderSystem.disableBlend()
            }
        }
    }
}
