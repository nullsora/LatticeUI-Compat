package com.nullsora.latticeui_compat.integration.bd.client

import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleSlotSheet.Companion.PITCH

internal data class BdRect(val x: Int, val y: Int, val width: Int, val height: Int = 16) {
    val right get() = x + width
    val bottom get() = y + height
    fun contains(px: Double, py: Double) = px >= x && px < right && py >= y && py < bottom
    operator fun contains(press: ModuleInput.PointerPressed) = contains(press.x, press.y)
}

internal class BdLayout(width: Int, height: Int) {
    val header = BdRect(0, 0, width, 18)
    val select = BdRect((width - 112) / 2, height / 2 + 4, 112, 18)
    val rows = ((height - 36) / 17).coerceIn(1, 8)
    fun option(index: Int) = BdRect(2, 19 + index * 17, header.width - 4)
    val prev = BdRect(2, height - 17, width / 2 - 3)
    val next = BdRect(width / 2 + 1, height - 17, width / 2 - 3)

    companion object {
        val clear = BdRect(75, 65, 48)
        val result = BdRect(90, 45, PITCH, PITCH)
        fun ingredient(i: Int) = BdRect(6 + i % 3 * PITCH, 27 + i / 3 * PITCH, PITCH, PITCH)
        val craftCells = (0..8).associate { "in$it" to ingredient(it) } + ("out" to result)
    }
}

/** Two control rows above the grid and one below. */
internal class BdBrowserLayout(val width: Int, val height: Int) {
    val columns = width / PITCH
    val rows = (height - 54) / PITCH
    val grid = BdRect((width - columns * PITCH) / 2, 36, columns * PITCH, rows * PITCH)
    val search = BdRect(1, 19, width - 104)
    val filter = BdRect(width - 102, 19, 46)
    val order = BdRect(width - 55, 19, 54)
    val amount = BdRect(width - width / 5 - 1, height - 17, width / 5)
    val actions = List(4) { i ->
        val x = 1 + i * (amount.x - 1) / 4
        BdRect(x, amount.y, (i + 1) * (amount.x - 1) / 4 - x)
    }

    fun cellAt(x: Double, y: Double): Int? {
        if (!grid.contains(x, y)) return null
        return (y.toInt() - grid.y) / PITCH * columns + (x.toInt() - grid.x) / PITCH
    }

    fun lastRow(size: Int) = ((size + columns - 1) / columns - rows).coerceAtLeast(0)

    // Edit previews can change both dimensions without a USE tick between frames.
    fun firstIndex(top: Int, size: Int) = top.coerceIn(0, lastRow(size)) * columns
}
