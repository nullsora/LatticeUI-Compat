package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.BookmarkEntry

data class JeiBookmarkCell(val entry: BookmarkEntry, val x: Int, val y: Int, val width: Int, val height: Int) {
    fun contains(x: Double, y: Double): Boolean = x.isFinite() && y.isFinite() &&
        x >= this.x && y >= this.y && x < this.x.toLong() + width && y < this.y.toLong() + height
}

data class JeiBookmarksLayout(
    val catalogue: JeiBrowserRect,
    val previous: JeiBrowserRect,
    val next: JeiBrowserRect,
    val counter: JeiBrowserRect,
    val columns: Long,
    val capacity: Int,
    val cellWidth: Long,
    val cellHeight: Long,
) {
    companion object {
        fun calculate(variant: String?, width: Int, height: Int, nativeWidth: Int, nativeHeight: Int): JeiBookmarksLayout? {
            if (variant != "pages_top" && variant != "pages_bottom") return null
            val bottom = variant == "pages_bottom"
            val y = if (bottom) height - 20 else 4
            val catalogue = if (bottom) JeiBrowserRect(4, 4, (width - 8).coerceAtLeast(0), (height - 28).coerceAtLeast(0))
                else JeiBrowserRect(4, 24, (width - 8).coerceAtLeast(0), (height - 28).coerceAtLeast(0))
            val cw = nativeWidth.toLong().coerceAtLeast(1) + 2
            val ch = nativeHeight.toLong().coerceAtLeast(1) + 2
            val columns = catalogue.width / cw
            val capacity = (columns * (catalogue.height / ch)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            return JeiBookmarksLayout(catalogue, JeiBrowserRect(4, y, 16, 16), JeiBrowserRect(width - 20, y, 16, 16),
                JeiBrowserRect(24, y, (width - 48).coerceAtLeast(0), 16), columns, capacity, cw, ch)
        }
    }
}
