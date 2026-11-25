package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui_compat.integration.jei.target.*
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

data class JeiBookmarksView(val page: Int, val pages: Int, val cells: List<JeiBookmarkCell>, val layout: JeiBookmarksLayout?, val notice: Component?)

/** Borrowed graphics Adapter, not a second bookmark store or input owner. */
interface JeiBookmarksSurface {
    val state: ModuleClientSnapshot
    val pointer: ModulePointer?
    val screenMouseX: Int
    val screenMouseY: Int
    fun chrome(view: JeiBookmarksView)
    fun entry(snapshot: BookmarkSnapshot, cell: JeiBookmarkCell): EntryCallResult<Unit>
    fun highlight(cell: JeiBookmarkCell) {}
    fun tooltip(draw: (JeiBookmarksTooltipSurface) -> Unit): Boolean
}

fun interface JeiBookmarksTooltipSurface {
    fun entry(snapshot: BookmarkSnapshot, entry: BookmarkEntry, screenX: Int, screenY: Int): EntryCallResult<Unit>
}

internal class NativeJeiBookmarksSurface(private val frame: ModuleRenderFrame, private val bookmarks: JeiBookmarks) :
    JeiBookmarksSurface, JeiEditPlaceholderSurface {
    override val state get() = frame.state
    override val pointer get() = if (frame.hovered) ModulePointer(frame.mouseX, frame.mouseY) else null
    override val screenMouseX get() = frame.screenMouseX.toInt()
    override val screenMouseY get() = frame.screenMouseY.toInt()
    override fun editPlaceholder(title: Component) = frame.drawJeiEditPlaceholder(title)
    override fun chrome(view: JeiBookmarksView) {
        val gui = frame.gui
        gui.drawJeiPanelBackground(state.width, state.height)
        val font = Minecraft.getInstance().font
        val plan = view.layout ?: return
        fun button(rect: JeiBrowserRect, label: String, enabled: Boolean) {
            gui.fill(rect.x, rect.y, rect.right, rect.bottom, 0xFF38434B.toInt())
            gui.drawString(font, label, rect.x + (rect.width - font.width(label)) / 2, rect.y + 4,
                if (enabled) 0xFFE5EDF5.toInt() else 0xFF737B82.toInt(), false)
        }
        val using = state.mode == com.nullsora.latticeui.layout.LayoutMode.USE
        button(plan.previous, "<", using && view.page > 0)
        button(plan.next, ">", using && view.page < view.pages - 1)
        val counter = "${view.page + 1}/${view.pages}"
        if (font.width(counter) <= plan.counter.width) gui.drawString(font, counter,
            plan.counter.x + (plan.counter.width - font.width(counter)) / 2, plan.counter.y + 4, 0xFFCBD4DB.toInt(), false)
        val message = view.notice ?: return
        var y = plan.catalogue.y
        for (line in font.split(message, plan.catalogue.width.coerceAtLeast(1))) {
            if (y + font.lineHeight > plan.catalogue.bottom) break
            gui.drawString(font, line, plan.catalogue.x, y, 0xFFCBD4DB.toInt())
            y += font.lineHeight
        }
    }
    override fun entry(snapshot: BookmarkSnapshot, cell: JeiBookmarkCell): EntryCallResult<Unit> {
        val gui = frame.gui
        gui.flush(); gui.pose().pushPose()
        return try { bookmarks.render(snapshot, cell.entry, gui, cell.x, cell.y) }
        finally { try { gui.flush() } finally { gui.pose().popPose() } }
    }
    override fun highlight(cell: JeiBookmarkCell) {
        frame.gui.fill(cell.x, cell.y, cell.x + cell.width, cell.y + cell.height, 0x60FFFFFF)
    }
    override fun tooltip(draw: (JeiBookmarksTooltipSurface) -> Unit): Boolean = frame.tooltip(ModuleTooltip { gui ->
        draw(JeiBookmarksTooltipSurface { snapshot, entry, x, y -> bookmarks.tooltip(snapshot, entry, gui, x, y) })
    })
}
