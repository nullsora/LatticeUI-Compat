package com.nullsora.latticeui_compat.integration.jei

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
    fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit): Boolean
}

fun interface JeiBrowserTooltipSurface {
    fun ingredient(result: QueryResult.Ready, index: Int, screenX: Int, screenY: Int): EntryCallResult<Unit>
}

/** Only instantiated for the borrowed core frame; no Minecraft or graphics in static init. */
internal class NativeJeiBrowserSurface(private val frame: ModuleRenderFrame, private val queries: JeiBrowserQueries) : JeiBrowserSurface {
    override val state get() = frame.state
    override val pointer get() = if (frame.hovered) ModulePointer(frame.mouseX, frame.mouseY) else null
    override val screenMouseX get() = frame.screenMouseX.toInt()
    override val screenMouseY get() = frame.screenMouseY.toInt()

    override fun chrome(view: JeiBrowserView) {
        val gui = frame.gui
        val font = Minecraft.getInstance().font
        val right = (state.width - 54).coerceAtLeast(12).coerceAtMost(state.width - 4)
        gui.fill(0, 0, state.width, state.height, 0xE0202429.toInt())
        gui.fill(4, 4, right, 20, if (view.textFocused) 0xFF738B9F.toInt() else 0xFF4C5860.toInt())
        gui.fill(5, 5, right - 1, 19, 0xFF101418.toInt())
        var end = view.textStart
        while (end < view.query.length) {
            val next = Character.offsetByCodePoints(view.query, end, 1)
            if (font.width(view.query.substring(view.textStart, next)) > right - 10) break
            end = next
        }
        val start = view.textStart
        val a = minOf(view.caret, view.anchor).coerceIn(start, end)
        val b = maxOf(view.caret, view.anchor).coerceIn(start, end)
        if (a != b) gui.fill(6 + font.width(view.query.substring(start, a)), 6, 6 + font.width(view.query.substring(start, b)), 18, 0xFF365B85.toInt())
        gui.drawString(font, view.query.substring(start, end), 6, 8, 0xFFE5EDF5.toInt(), false)
        if (view.textFocused) {
            val caret = 6 + font.width(view.query.substring(start, view.caret.coerceIn(start, end)))
            gui.fill(caret, 6, caret + 1, 18, 0xFFE5EDF5.toInt())
        }
        val pages = "${view.page + 1}/${view.pages}${if (view.unsaved) "*" else ""}"
        gui.drawString(font, pages, state.width - 4 - font.width(pages), 8, 0xFFCBD4DB.toInt(), false)
        val message = view.saveError ?: view.notice
        if (message != null) {
            var y = 24
            for (line in font.split(Component.literal(message), (state.width - 8).coerceAtLeast(1))) {
                if (y + font.lineHeight > state.height - 4) break
                gui.drawString(font, line, 4, y, if (view.saveError != null) 0xFFFF9E80.toInt() else 0xFFCBD4DB.toInt())
                y += font.lineHeight
            }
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

    override fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit): Boolean = frame.tooltip(ModuleTooltip { gui ->
        draw(JeiBrowserTooltipSurface { result, index, x, y -> queries.tooltip(result, index, gui, x, y) })
    })
}
