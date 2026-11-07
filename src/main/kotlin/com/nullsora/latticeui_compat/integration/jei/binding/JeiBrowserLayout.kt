package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.ModulePointer

/** One local geometry vocabulary for drawing and the current input event. */
data class JeiBrowserRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
    fun contains(pointer: ModulePointer): Boolean = width > 0 && height > 0 &&
        pointer.x.isFinite() && pointer.y.isFinite() && pointer.x >= x && pointer.x < right && pointer.y >= y && pointer.y < bottom
}

data class JeiBrowserLayout(
    val search: JeiBrowserRect,
    val catalogue: JeiBrowserRect,
    val counter: JeiBrowserRect,
    val previous: JeiBrowserRect?,
    val next: JeiBrowserRect?,
    val cellWidth: Long,
    val cellHeight: Long,
    val columns: Long,
    val capacity: Int,
) {
    companion object {
        fun calculate(variantId: String?, width: Int, height: Int, nativeWidth: Int, nativeHeight: Int): JeiBrowserLayout? {
            val roomy = when (variantId) {
                "compact_top", "compact_bottom" -> false
                "roomy_top", "roomy_bottom" -> true
                else -> return null
            }
            val bottom = variantId.endsWith("bottom")
            val w = width.coerceAtLeast(0)
            val h = height.coerceAtLeast(0)
            fun rect(x: Int, y: Int, right: Int, end: Int): JeiBrowserRect =
                if (x < 0 || y < 0 || right > w || end > h || right <= x || end <= y) JeiBrowserRect(0, 0, 0, 0)
                else JeiBrowserRect(x, y, right - x, end - y)
            val searchY = if (bottom) h - if (roomy) 40 else 20 else if (roomy) 24 else 4
            val navY = if (bottom) h - 20 else 4
            val searchRight = if (roomy) w - 4 else (w - 54).coerceAtLeast(12).coerceAtMost(w - 4)
            val search = rect(4, searchY, searchRight, searchY + 16)
            val catalogue = if (bottom) rect(4, 4, w - 4, h - if (roomy) 44 else 24)
                else rect(4, if (roomy) 44 else 24, w - 4, h - 4)
            val previous = if (roomy) rect(4, navY, 20, navY + 16) else null
            val next = if (roomy) rect(w - 20, navY, w - 4, navY + 16) else null
            val counter = if (roomy) rect(24, navY, w - 24, navY + 16)
                else rect(searchRight + 4, searchY, w - 4, searchY + 16)
            val cellWidth = nativeWidth.toLong().coerceAtLeast(1) + 2
            val cellHeight = nativeHeight.toLong().coerceAtLeast(1) + 2
            val columns = catalogue.width.toLong() / cellWidth
            val rows = catalogue.height.toLong() / cellHeight
            return JeiBrowserLayout(search, catalogue, counter, previous, next, cellWidth, cellHeight, columns,
                (columns * rows).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }
}
