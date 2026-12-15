package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui_compat.integration.jei.target.*
import net.minecraft.network.chat.Component

data class JeiBookmarksView(
    val page: Int,
    val pages: Int,
    val cells: List<JeiBookmarkCell>,
    val layout: JeiBookmarksLayout?,
    val notice: Component?,
    val navigationPressed: Int? = null,
)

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
    override fun editPlaceholder(title: Component) = frame.drawJeiEditPlaceholder(title, JeiPanel.BOOKMARKS)
    override fun chrome(view: JeiBookmarksView) {
        JeiPanel.BOOKMARKS.draw(frame, view.layout?.catalogue)
        val plan = view.layout ?: return
        frame.drawJeiNavigation(plan.previous, plan.next, plan.counter, view.page, view.pages, view.navigationPressed)
        view.notice?.let { frame.gui.drawJeiNotice(plan.catalogue, it) }
    }
    override fun entry(snapshot: BookmarkSnapshot, cell: JeiBookmarkCell): EntryCallResult<Unit> {
        val gui = frame.gui
        gui.flush(); gui.pose().pushPose()
        return try { bookmarks.render(snapshot, cell.entry, gui, cell.x, cell.y) }
        finally { try { gui.flush() } finally { gui.pose().popPose() } }
    }
    override fun highlight(cell: JeiBookmarkCell) {
        frame.gui.fill(cell.x, cell.y, cell.x + cell.width, cell.y + cell.height, 0x80FFFFFF.toInt())
    }
    override fun tooltip(draw: (JeiBookmarksTooltipSurface) -> Unit): Boolean = frame.tooltip(ModuleTooltip { gui ->
        draw(JeiBookmarksTooltipSurface { snapshot, entry, x, y -> bookmarks.tooltip(snapshot, entry, gui, x, y) })
    })
}
