package com.nullsora.latticeui_compat.integration.jei.binding

import com.mojang.blaze3d.systems.RenderSystem
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.layout.LayoutMode
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

// JEI 19.69.0.456 GUI atlas. Keep only IDs so resource reloads pick up sprites and nine-slice metadata.
private fun sprite(path: String) = ResourceLocation.fromNamespaceAndPath("jei", path)

internal enum class JeiPanel(prefix: String) {
    BROWSER("ingredient_list"),
    BOOKMARKS("bookmark_list");

    private val background = sprite("${prefix}_background_v2")
    private val slots = sprite("${prefix}_slot_background_v2")

    fun draw(frame: ModuleRenderFrame, catalogue: JeiBrowserRect? = null) {
        val gui = frame.gui
        // The host scopes blend state and clips to the module, including during edit preview.
        gui.setColor(1f, 1f, 1f, 1f)
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
        // Lattice owns the outer rim (including joins and the title). Align JEI's
        // nine-slice center to the content clip so its own rim stays outside it.
        val atlas = Minecraft.getInstance().guiSprites
        val scaling = atlas.getSpriteScaling(atlas.getSprite(background))
        if (scaling is GuiSpriteScaling.NineSlice) {
            val border = scaling.border()
            gui.blitSprite(background, -border.left(), -border.top(),
                frame.state.width + border.left() + border.right(),
                frame.state.height + border.top() + border.bottom())
        }
        // IngredientGridBackgroundRenderer draws one inset for the whole grid, not a tile per entry.
        if (catalogue != null && catalogue.width > 0 && catalogue.height > 0) {
            gui.blitSprite(slots, catalogue.x, catalogue.y, catalogue.width, catalogue.height)
        }
    }
}

private val searchBackground = sprite("search_background_v2")
private val disabled = sprite("button_disabled_v2")
private val normal = sprite("button_enabled_v2")
private val highlight = sprite("button_highlight_v2")
private val pressed = sprite("button_pressed_v2")
private val pressedHighlight = sprite("button_pressed_highlight_v2")
private val arrowPrevious = sprite("icons/arrow_previous_v2")
private val arrowNext = sprite("icons/arrow_next_v2")

internal fun GuiGraphics.drawJeiSearch(area: JeiBrowserRect, focused: Boolean) {
    RenderSystem.enableBlend()
    blitSprite(searchBackground, area.x, area.y, area.width, area.height)
    if (focused) renderOutline(area.x + 1, area.y + 1, area.width - 2, area.height - 2, 0x80FFFFFF.toInt())
}

internal fun ModuleRenderFrame.drawJeiNavigation(
    previous: JeiBrowserRect?, next: JeiBrowserRect?, counter: JeiBrowserRect,
    page: Int, pages: Int, navigationPressed: Int?, unsaved: Boolean = false,
) {
    val gui = gui
    val font = Minecraft.getInstance().font
    val label = "${page + 1}/$pages${if (unsaved) "*" else ""}"
    val textWidth = font.width(label)
    if (counter.width > 0 && counter.height > 0) {
        // PageNavigation shades the span between buttons; compact variants have only the counter.
        gui.fill(previous?.right ?: counter.x, counter.y, next?.x ?: counter.right, counter.bottom, 0x30000000)
        if (textWidth <= counter.width && font.lineHeight <= counter.height) {
            gui.drawString(font, label, counter.x + (counter.width - textWidth) / 2, counter.y + 4, -1)
        }
    }
    val using = state.mode == LayoutMode.USE
    val pointer = if (using && hovered) ModulePointer(mouseX, mouseY) else null
    fun button(area: JeiBrowserRect?, direction: Int, enabled: Boolean, icon: ResourceLocation) {
        if (area == null || area.width < 9 || area.height < 7) return
        val over = pointer != null && area.contains(pointer)
        val down = enabled && navigationPressed == direction
        val background = when {
            !enabled -> disabled
            down && over -> pressedHighlight
            down -> pressed
            over -> highlight
            else -> normal
        }
        RenderSystem.enableBlend()
        gui.blitSprite(background, area.x, area.y, area.width, area.height)
        // InternalIconButton tints the white 9x7 icon and offsets a held press by half a pixel.
        val tint = when {
            !enabled -> 160f / 255f
            over -> 1f
            else -> 224f / 255f
        }
        val offset = if (down) 0.5f else 0f
        gui.pose().pushPose()
        try {
            gui.setColor(tint, tint, tint, 1f)
            gui.pose().translate(area.x + (area.width - 9) / 2f + offset, area.y + (area.height - 7) / 2f + offset, 0f)
            gui.blitSprite(icon, 0, 0, 9, 7)
        } finally {
            gui.pose().popPose()
            gui.setColor(1f, 1f, 1f, 1f)
        }
    }
    button(previous, -1, using && page > 0, arrowPrevious)
    button(next, 1, using && page < pages - 1, arrowNext)
}

internal fun GuiGraphics.drawJeiNotice(area: JeiBrowserRect, message: Component, color: Int = -1) {
    val font = Minecraft.getInstance().font
    var y = area.y
    for (line in font.split(message, area.width.coerceAtLeast(1))) {
        if (y + font.lineHeight > area.bottom) break
        drawString(font, line, area.x, y, color)
        y += font.lineHeight
    }
}
