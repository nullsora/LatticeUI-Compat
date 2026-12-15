package com.nullsora.latticeui_compat.integration.bd.client

import androidx.compose.ui.graphics.toArgb
import com.mojang.blaze3d.systems.RenderSystem
import com.nullsora.latticeui.api.client.ModuleFrameTint
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.api.client.ModuleSlotSheet.Companion.PITCH
import com.nullsora.latticeui_compat.integration.bd.shared.BD_MOD
import com.wintercogs.beyonddimensions.client.ui.kit.BdIcons
import com.wintercogs.beyonddimensions.client.ui.kit.BdPixelIcon
import com.wintercogs.beyonddimensions.client.ui.theme.BdColors
import com.wintercogs.beyonddimensions.client.ui.theme.BdDesign
import dev.compixel.ui.theme.ColorValues
import dev.compixel.ui.theme.Schemes
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** Compixel resolves the selected pack layers, derived roles and player edits, and caches the result. */
internal class BdTheme(private val schemes: () -> Schemes = BdClientArt::schemes) {
    val frameTint = ModuleFrameTint()
    lateinit var colors: ColorValues
        private set

    fun refresh() {
        colors = schemes().colors(BdDesign.owner)
        frameTint.argb = colors[BdColors.window].toArgb()
    }
}

/** BD's one-pixel bevels in the host's GUI pose rather than a Compose window. */
internal class BdSurface(val frame: ModuleRenderFrame, colors: ColorValues) {
    private val gui = frame.gui
    private val font = Minecraft.getInstance().font
    private val outline = colors[BdColors.outline].toArgb()
    private val light = colors[BdColors.bevelLight].toArgb()
    private val dark = colors[BdColors.bevelDark].toArgb()
    private val window = colors[BdColors.window].toArgb()
    private val screen = colors[BdColors.screen].toArgb()
    private val sunken = colors[BdColors.sunken].toArgb()
    private val surface = colors[BdColors.surface].toArgb()
    private val text = colors[BdColors.text].toArgb()
    private val muted = colors[BdColors.muted].toArgb()
    private val accent = colors[BdColors.accent].toArgb()
    private val bright = colors[BdColors.accentDeep].toArgb()
    private val online = colors[BdColors.online].toArgb()
    private val activeEdge = colors[BdColors.activeEdge].toArgb()
    private val hoverEdge = colors[BdColors.hoverEdge].toArgb()
    private val slot = colors[BdColors.slot].toArgb()
    private val shadow = colors[BdColors.slotShadow].toArgb()
    private val highlight = colors[BdColors.slotHighlight].toArgb()
    private val marker = colors[BdColors.marker].toArgb()
    private val amountColor = colors[BdColors.amount].toArgb()
    private val amountShadow = colors[BdColors.amountShadow].toArgb()

    private companion object {
        val terminal = ResourceLocation.fromNamespaceAndPath(BD_MOD, "textures/item/net_terminal_item.png")
    }

    private fun over(r: BdRect) = frame.hovered && r.contains(frame.mouseX, frame.mouseY)

    /** Keep the pixel runs together. Texture blits and upstream item renderers stay outside. */
    @Suppress("DEPRECATION")
    fun chrome(draw: BdSurface.() -> Unit) = gui.drawManaged { draw() }

    private fun hint(r: BdRect, tip: Component) {
        if (over(r)) frame.tooltip {
            val lines = font.split(tip, (it.guiWidth() - 24).coerceIn(40, 240))
            it.renderTooltip(font, lines, frame.screenMouseX.toInt(), frame.screenMouseY.toInt())
        }
    }

    private fun icon(icon: BdPixelIcon, x: Int, centerY: Int, color: Int) =
        BdClientArt.draw(gui, icon, x, centerY, color)

    // Draw disjoint strips: opaque underpainting would turn BD's glass preset into solid buttons.
    private fun bevel(r: BdRect, edge: Int, face: Int, inset: Boolean = false) = with(r) {
        gui.fill(x + 1, y, right - 1, y + 1, edge)
        gui.fill(x + 1, bottom - 1, right - 1, bottom, edge)
        gui.fill(x, y + 1, x + 1, bottom - 1, edge)
        gui.fill(right - 1, y + 1, right, bottom - 1, edge)
        val topLeft = if (inset) dark else light
        val bottomRight = if (inset) light else dark
        gui.fill(x + 1, y + 1, right - 1, y + 2, topLeft)
        gui.fill(x + 1, y + 2, x + 2, bottom - 2, topLeft)
        gui.fill(x + 1, bottom - 2, right - 1, bottom - 1, bottomRight)
        gui.fill(right - 2, y + 2, right - 1, bottom - 2, bottomRight)
        gui.fill(x + 2, y + 2, right - 2, bottom - 2, face)
    }

    private fun fit(value: String, width: Int): String = if (font.width(value) <= width) value
        else font.plainSubstrByWidth(value, width - font.width("…")) + "…"

    private fun drawText(value: String, x: Int, y: Int, color: Int) {
        // Font.adjustColor treats alpha 0..3 as a legacy opaque RGB value.
        if (color ushr 24 >= 4) gui.drawString(font, value, x, y, color, false)
    }

    fun header(r: BdRect, title: Component, craft: Boolean, connected: Boolean, picking: Boolean, busy: Boolean,
               receipt: Component?) {
        val active = over(r) && !busy
        bevel(r, if (active) activeEdge else outline, if (active) surface else window)
        icon(when {
            receipt != null -> BdIcons.Info
            picking -> BdIcons.Switch
            craft -> BdIcons.Crafting
            else -> BdIcons.Main
        }, 5, 9, if (busy) muted else bright)
        val name = fit((receipt ?: title).string, r.width - 45)
        drawText(name, 20, 5, text)
        if (connected && !picking) gui.fill(r.right - 22, 7, r.right - 18, 11, if (busy) muted else online)
        icon(if (picking) BdIcons.Close else BdIcons.ChevronDown, r.right - 13, 9, if (active) bright else muted)
        val tip = receipt?.copy()?.append("\n")?.append(title) ?: title.copy()
        if (connected && !picking && !busy) tip.append("\n").append(bdText("select"))
        hint(r, tip)
    }

    fun standby(layout: BdLayout, title: Component, enabled: Boolean) {
        val r = layout.select
        val center = layout.header.width / 2
        RenderSystem.defaultBlendFunc()
        RenderSystem.enableBlend()
        try {
            gui.blit(terminal, center - 8, r.y - 22, 0f, 0f, 16, 16, 16, 16)
        } finally {
            RenderSystem.disableBlend()
        }
        chrome { button(r, title, BdIcons.Switch, enabled = enabled) }
    }

    fun panel(y: Int, end: Int) = gui.fill(0, y, frame.state.width, end, screen)

    fun slots(left: Int, top: Int, columns: Int, rows: Int) {
        repeat(rows * columns) { i ->
            val x = left + i % columns * PITCH
            val y = top + i / columns * PITCH
            val right = x + PITCH
            val bottom = y + PITCH
            gui.fill(x + 1, y + 1, right - 1, bottom - 1, slot)
            gui.fill(x, y, right - 1, y + 1, shadow)
            gui.fill(x, y + 1, x + 1, bottom - 1, shadow)
            gui.fill(x + 1, bottom - 1, right, bottom, highlight)
            gui.fill(right - 1, y + 1, right, bottom - 1, highlight)
        }
    }

    fun crafting(hovered: BdRect?) {
        val first = BdLayout.ingredient(0)
        val result = BdLayout.result
        slots(first.x, first.y, 3, 3)
        slots(result.x, result.y, 1, 1)
        gui.renderOutline(result.x - 2, result.y - 2, PITCH + 4, PITCH + 4, accent)
        icon(BdIcons.ArrowRight, 71, result.y + PITCH / 2, bright)
        if (hovered != null) highlight(hovered.x, hovered.y, PITCH)
    }

    fun highlight(x: Int, y: Int, pitch: Int) {
        for (dx in 0..1) for (dy in 0..1) {
            val left = x + dx * (pitch - 1)
            val top = y + dy * (pitch - 1)
            val arm = if (dx == 0) left else left - 3
            gui.fill(arm, top, arm + 4, top + 1, marker)
            val side = if (dy == 0) top + 1 else top - 3
            gui.fill(left, side, left + 1, side + 3, marker)
        }
    }

    /** Same compact text and 2/3 font scale as IStackRender, with BD's editable amount roles. */
    fun amount(value: String, x: Int, y: Int) {
        if (value.isEmpty()) return
        val scale = 2f / 3f
        val pose = gui.pose()
        pose.pushPose()
        try {
            pose.translate(x + 16 - font.width(value) * scale, y + 16 - 8 * scale, 200f)
            pose.scale(scale, scale, 1f)
            drawText(value, 1, 1, amountShadow)
            drawText(value, 0, 0, amountColor)
        } finally {
            pose.popPose()
        }
    }

    fun button(r: BdRect, label: Component, glyph: BdPixelIcon? = null, tip: Component? = null,
               enabled: Boolean = true, selected: Boolean = false, left: Boolean = false) {
        val active = enabled && over(r)
        bevel(r, if (active || selected) activeEdge else outline, when {
            !enabled -> dark
            active -> surface
            selected -> screen
            else -> window
        })
        val mark = glyph?.takeIf { left || font.width(label) + it.width + 9 <= r.width }
        val gap = if (mark == null) 0 else mark.width + 3
        val value = fit(label.string, r.width - gap - 6)
        val x = r.x + if (left) 5 else (r.width - font.width(value) - gap) / 2
        if (mark != null) icon(mark, x, r.y + r.height / 2, if (enabled) bright else light)
        drawText(value, x + gap, r.y + (r.height - 8) / 2,
            if (!enabled) muted else if (active || selected) bright else text)
        if (tip != null || value != label.string) hint(r, tip ?: label)
    }

    fun field(r: BdRect, glyph: BdPixelIcon, value: String, placeholder: Component, focused: Boolean, tip: Component) {
        bevel(r, if (focused) activeEdge else if (over(r)) hoverEdge else outline, sunken, inset = true)
        icon(glyph, r.x + 4, r.y + 8, if (focused) bright else muted)
        val x = r.x + glyph.width + 7
        val width = r.right - x - 4
        val shown = when {
            value.isEmpty() -> fit(placeholder.string, width)
            font.width(value) <= width -> value
            focused -> "…" + font.plainSubstrByWidth(value, width - font.width("…"), true)
            else -> fit(value, width)
        }
        drawText(shown, x, r.y + 4, if (value.isEmpty()) muted else text)
        if (focused && frame.state.clientTick % 12 < 6) {
            val caret = x + if (value.isEmpty()) 0 else font.width(shown)
            gui.fill(caret, r.y + 3, caret + 1, r.bottom - 3, bright)
        }
        hint(r, tip)
    }

    fun status(r: BdRect, label: Component) {
        val value = fit(label.string, r.width - 20)
        icon(BdIcons.Info, 5, r.y + r.height / 2, accent)
        drawText(value, 16, r.y + (r.height - 8) / 2, muted)
        hint(r, label)
    }
}
