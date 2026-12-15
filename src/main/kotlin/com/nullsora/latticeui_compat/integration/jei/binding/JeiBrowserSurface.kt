package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.EntryCallResult
import com.nullsora.latticeui_compat.integration.jei.target.QueryResult

import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.api.client.ModuleTooltip
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/** Borrowed drawing seam. The production surface wraps one core frame, never a stored GUI. */
interface JeiBrowserSurface {
    val state: ModuleClientSnapshot
    val pointer: ModulePointer?
    val screenMouseX: Int
    val screenMouseY: Int
    fun chrome(view: JeiBrowserView)
    fun ingredient(result: QueryResult.Ready, cell: JeiBrowserCell): EntryCallResult<Unit>
    fun highlight(cell: JeiBrowserCell) = Unit
    fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit): Boolean
}

fun interface JeiBrowserTooltipSurface {
    fun ingredient(result: QueryResult.Ready, index: Int, screenX: Int, screenY: Int): EntryCallResult<Unit>
}

/** Only instantiated for the borrowed core frame; no Minecraft or graphics in static init. */
internal class NativeJeiBrowserSurface(private val frame: ModuleRenderFrame, private val queries: JeiBrowserQueries) :
    JeiBrowserSurface, JeiEditPlaceholderSurface {
    override val state get() = frame.state
    override val pointer get() = if (frame.hovered) ModulePointer(frame.mouseX, frame.mouseY) else null
    override val screenMouseX get() = frame.screenMouseX.toInt()
    override val screenMouseY get() = frame.screenMouseY.toInt()
    override fun editPlaceholder(title: Component) = frame.drawJeiEditPlaceholder(title, JeiPanel.BROWSER)

    override fun chrome(view: JeiBrowserView) {
        val gui = frame.gui
        val font = Minecraft.getInstance().font
        val plan = view.layout
        JeiPanel.BROWSER.draw(frame, plan?.catalogue)
        if (plan != null) {
            frame.drawJeiNavigation(plan.previous, plan.next, plan.counter, view.page, view.pages, view.navigationPressed, view.unsaved)
        }
        val search = plan?.search
        val textX = (search?.x ?: 4) + 2
        val textY = (search?.y ?: 4) + 4
        if (search != null && search.width > 2 && search.height > 2) {
            gui.drawJeiSearch(search, view.textFocused)
        }
        var end = view.textStart
        while (end < view.query.length) {
            val next = Character.offsetByCodePoints(view.query, end, 1)
            if (font.width(view.query.substring(view.textStart, next)) > ((search?.width ?: 0) - 5).coerceAtLeast(0)) break
            end = next
        }
        val start = view.textStart
        val a = minOf(view.caret, view.anchor).coerceIn(start, end)
        val b = maxOf(view.caret, view.anchor).coerceIn(start, end)
        if (search != null && search.width > 5) {
            if (a != b) gui.fill(textX + font.width(view.query.substring(start, a)), search.y + 2, textX + font.width(view.query.substring(start, b)), search.bottom - 2, 0xFF365B85.toInt())
            gui.drawString(font, view.query.substring(start, end), textX, textY, if (view.noResults) 0xFFFF0000.toInt() else -1, false)
            if (view.textFocused) {
                val caret = textX + font.width(view.query.substring(start, view.caret.coerceIn(start, end)))
                gui.fill(caret, search.y + 2, caret + 1, search.bottom - 2, -1)
            }
        }
        val message = view.saveError ?: view.notice
        if (message != null) {
            val area = plan?.catalogue ?: JeiBrowserRect(4, 4, (state.width - 8).coerceAtLeast(0), (state.height - 8).coerceAtLeast(0))
            gui.drawJeiNotice(area, Component.literal(message), if (view.saveError != null) 0xFFFF9E80.toInt() else -1)
        }
    }

    override fun ingredient(result: QueryResult.Ready, cell: JeiBrowserCell): EntryCallResult<Unit> {
        val gui = frame.gui
        // Pose and batch guard only, not a claim to sandbox arbitrary third-party GL changes.
        // Core owns the module clip and outer state restoration; real renderer state is a GUI gate.
        gui.flush()
        gui.pose().pushPose()
        return try { queries.render(result, cell.index, gui, cell.x, cell.y) }
        finally { try { gui.flush() } finally { gui.pose().popPose() } }
    }

    override fun highlight(cell: JeiBrowserCell) {
        frame.gui.fill(cell.x, cell.y, cell.x + cell.width, cell.y + cell.height, 0x80FFFFFF.toInt())
    }

    override fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit): Boolean = frame.tooltip(ModuleTooltip { gui ->
        draw(JeiBrowserTooltipSurface { result, index, x, y -> queries.tooltip(result, index, gui, x, y) })
    })
}

/** Neither the edit placeholder nor its drawing seam has access to JEI content. */
internal interface JeiEditPlaceholderSurface {
    fun editPlaceholder(title: Component)
}

internal const val JEI_EDIT_HINT = "screen.latticeui_compat.jei.edit_hint"

internal data class JeiEditLabelLayout(val textWidth: Int, val titleY: Int, val hintY: Int?)

internal fun jeiEditLabelLayout(width: Int, height: Int, lineHeight: Int, hintWidth: Int): JeiEditLabelLayout? {
    val padding = 4
    val gap = 3
    val textWidth = width - 2 * padding
    val textHeight = height - 2 * padding
    if (textWidth <= 0 || textHeight < lineHeight) return null
    val showHint = hintWidth <= textWidth && textHeight >= 2 * lineHeight + gap
    val blockHeight = if (showHint) 2 * lineHeight + gap else lineHeight
    val titleY = (height - blockHeight) / 2
    return JeiEditLabelLayout(textWidth, titleY, if (showHint) titleY + lineHeight + gap else null)
}

internal fun ModuleRenderFrame.drawJeiEditPlaceholder(title: Component, panel: JeiPanel) {
    val gui = gui
    val (width, height) = state
    panel.draw(this)
    val font = Minecraft.getInstance().font
    val hint = Component.translatable(JEI_EDIT_HINT)
    val hintWidth = font.width(hint)
    val labels = jeiEditLabelLayout(width, height, font.lineHeight, hintWidth) ?: return
    val titleText = font.plainSubstrByWidth(title.string, labels.textWidth)
    if (titleText.isEmpty()) return
    gui.drawString(font, titleText, (width - font.width(titleText)) / 2, labels.titleY, 0xFF202020.toInt(), false)
    labels.hintY?.let { gui.drawString(font, hint, (width - hintWidth) / 2, it, 0xFF484848.toInt(), false) }
}
