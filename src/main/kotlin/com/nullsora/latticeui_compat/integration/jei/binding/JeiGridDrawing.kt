package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.integration.jei.target.EntryCallResult

interface JeiGridSurface<Cell, Tooltip> {
    val state: ModuleClientSnapshot
    val pointer: ModulePointer?
    val screenMouseX: Int
    val screenMouseY: Int
    fun highlight(cell: Cell) {}
    fun tooltip(draw: (Tooltip) -> Unit): Boolean
}

/** A native renderer can synchronously retire the page. Never borrow graphics across
 * that boundary; the single delayed callback receives a new tooltip surface. */
internal fun <Cell, Tooltip> JeiGridSurface<Cell, Tooltip>.drawGrid(
    cells: List<Cell>,
    current: () -> Boolean,
    hovered: (Cell, ModulePointer) -> Boolean,
    draw: (Cell) -> EntryCallResult<Unit>,
    drawTooltip: (Tooltip, Cell, Int, Int) -> EntryCallResult<Unit>,
    stale: () -> Unit,
    failed: (String) -> Unit,
    tooltipFailed: (String) -> Unit = failed,
    allowHover: () -> Boolean = { true },
) {
    if (cells.isEmpty()) return
    for (cell in cells) {
        if (!current()) return
        when (val result = draw(cell)) {
            is EntryCallResult.Completed -> Unit
            is EntryCallResult.Failed -> { failed(result.detail); return }
            EntryCallResult.Stale -> { stale(); return }
        }
    }
    if (!current() || state.mode != LayoutMode.USE || !allowHover()) return
    val at = pointer ?: return
    val cell = cells.firstOrNull { hovered(it, at) } ?: return
    if (!current()) return
    highlight(cell)
    if (!current() || !allowHover()) return
    val x = screenMouseX
    val y = screenMouseY
    var used = false
    tooltip { surface ->
        if (used) return@tooltip
        used = true
        if (!current() || !allowHover()) return@tooltip
        when (val result = drawTooltip(surface, cell, x, y)) {
            is EntryCallResult.Completed -> Unit
            is EntryCallResult.Failed -> tooltipFailed(result.detail)
            EntryCallResult.Stale -> stale()
        }
    }
}
