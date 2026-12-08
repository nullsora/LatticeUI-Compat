package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocusRequest
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInputReply
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryAxis
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverArea
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventorySnapshot
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotAppearance
import com.nullsora.latticeui.api.client.inventory.ModuleSlotControl
import com.nullsora.latticeui.api.client.inventory.ModuleSlotControlTexture
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosStock
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_CURIO_STRIP_SLOTS
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_CURIO_TAIL_SLOTS
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosView
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW
import kotlin.math.abs

/** Owns the displayed Curios window, including which native placements have actually been accepted. */
internal class CuriosStripWindow(
    private val context: ModuleClientContext,
    private val appearance: (String, ItemStack, CuriosCellFlags) -> ModuleSlotAppearance?,
    private val hasTexture: (ResourceLocation) -> Boolean,
) {
    data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int) {
        fun contains(x: Double, y: Double) = x >= this.x && y >= this.y && x < this.x + width && y < this.y + height
    }

    data class Strip(val width: Int, val height: Int, val variantId: String?) {
        constructor(state: ModuleClientSnapshot) : this(state.width, state.height, state.variantId)

        val horizontal = variantId != "vertical"
        val axis = if (horizontal) ModuleInventoryAxis.HORIZONTAL else ModuleInventoryAxis.VERTICAL
        val tracks = ((if (horizontal) width else height) / PITCH).coerceIn(1, MAX_CURIO_STRIP_SLOTS)

        fun bounds(along: Int, across: Int, length: Int, depth: Int) = if (horizontal)
            Bounds(along, across, length, depth) else Bounds(across, along, depth, length)

        fun overflowLines(total: Int) = (total - 1).coerceAtLeast(0) / tracks
        fun maxLine(total: Int, lines: Int) = (overflowLines(total) - maxOf(1, lines)).coerceAtLeast(0)
        fun lineOf(index: Int) = (index / tracks - 1).coerceAtLeast(0)
        fun firstIndex(line: Int) = (line + 1) * tracks
        fun range(line: Int, lines: Int, total: Int): IntRange {
            val start = firstIndex(line)
            return start until minOf(total.toLong(), start + lines.toLong() * tracks).toInt()
        }
    }

    data class Cell(val flags: CuriosCellFlags, val placement: ModuleSlotPlacement)
    data class ModeButton(val bounds: Bounds, val texture: ResourceLocation?)
    data class Projection(
        val generation: Long,
        val stock: CuriosStock,
        val strip: Strip,
        val hover: ModuleInventoryHoverArea?,
        val base: List<Cell>,
        val overflow: List<Cell>,
        val hasInventoryTexture: Boolean,
        val modeButton: ModeButton?,
    ) {
        fun cell(key: String) = base.firstOrNull { it.placement.key == key }
            ?: overflow.firstOrNull { it.placement.key == key }
    }

    private data class Stock(val snapshot: ModuleInventorySnapshot, val display: CuriosStock) {
        val generation get() = snapshot.generation
    }

    private data class Move(val command: SelectCuriosView, val anchor: Int)
    private sealed interface Request {
        class Submitted(val move: Move?) : Request
        data class AwaitingWindow(val move: Move, val generation: Long? = null) : Request
    }

    private var accepted: Projection? = null
    // Logical slot index, independent of the loaded stock offset and the current strip width.
    private var anchor = 0
    private var compactToolbar = false
    private var request: Request? = null
    private var selectionAvailable = false
    private var renderingAvailable = false
    var status = ModuleInventoryStatus.WAITING
        private set
    var failure: CommandRejection? = null
        private set
    val busy get() = request != null
    val canSwitchMode get() = selectionAvailable && !busy

    // Core invalidates content on stock replacement and retires hover on geometry changes.
    // Rendering only reads the accepted projection; it does not query stock or fit a new pane.
    fun current(state: ModuleClientSnapshot): Projection? = accepted?.takeIf { it.strip == Strip(state) }

    fun update(state: ModuleClientSnapshot) {
        selectionAvailable = context.commands.availability(CuriosCommands.SELECT_VIEW) is CommandAvailability.Available
        renderingAvailable = context.commands.availability(CuriosCommands.SET_RENDERING) is CommandAvailability.Available
        val inventory = context.inventory
        status = inventory?.status ?: ModuleInventoryStatus.UNAVAILABLE
        val snapshot = inventory?.snapshot()
        val stock = snapshot?.decode()
        if (inventory == null || stock == null) {
            if (inventory != null && snapshot != null) {
                status = ModuleInventoryStatus.UNAVAILABLE
                inventory.place(snapshot.generation, emptyList(), null)
            }
            if (status == ModuleInventoryStatus.UNAVAILABLE && request is Request.AwaitingWindow) request = null
            accepted = null
            compactToolbar = false
            return
        }

        val matched = matchReceipt(stock)
        val strip = Strip(state)
        val hover = offer(inventory, stock.display, strip, compactToolbar)
        commit(state, inventory, stock, strip, hover, matched?.move?.anchor ?: anchor, compactToolbar, matched)
    }

    private fun offer(inventory: ModuleInventoryPort, stock: CuriosStock, strip: Strip, compact: Boolean): ModuleInventoryHoverArea? {
        if (compact && stock.hasCosmetics) return inventory.hoverArea(strip.axis, 0, true)
        val overflow = strip.overflowLines(stock.total)
        // Leave room in the bounded tail for realigning rows when the strip is resized.
        val lines = if (stock.total <= MAX_CURIO_STRIP_SLOTS + MAX_CURIO_TAIL_SLOTS) overflow
            else minOf(overflow, (MAX_CURIO_TAIL_SLOTS - strip.tracks + 1) / strip.tracks)
        return inventory.hoverArea(strip.axis, lines, stock.hasCosmetics)
    }

    private fun commit(
        state: ModuleClientSnapshot, inventory: ModuleInventoryPort, stock: Stock, strip: Strip,
        hover: ModuleInventoryHoverArea?, proposedAnchor: Int, compact: Boolean, matched: Request.AwaitingWindow? = null,
    ) {
        val display = stock.display
        val lines = hover?.lines ?: 0
        val line = if (lines == 0) null else completeLine(strip, display, lines, proposedAnchor)
        val next = if (lines > 0 && line == null) null else project(state, stock, strip, hover, line, matched != null)
        if (next == null || !inventory.place(stock.generation, (next.base + next.overflow).map(Cell::placement), hover)) {
            // A native gesture can pin the old mapping. Neither its frames nor the scroll
            // anchor may follow an unaccepted candidate, even if its stock receipt matched.
            if (accepted?.generation != stock.generation || accepted?.strip != strip) {
                status = ModuleInventoryStatus.UNAVAILABLE
                accepted = null
            }
            return
        }
        accepted = next
        compactToolbar = compact && hover?.controls == true && lines == 0
        if (line != null) anchor = strip.firstIndex(line)
        if (matched != null) {
            if (line == null) anchor = matched.move.anchor
            request = null
        }
    }

    private fun project(
        state: ModuleClientSnapshot, stock: Stock, strip: Strip, hover: ModuleInventoryHoverArea?, line: Int?, completesMove: Boolean,
    ): Projection {
        val display = stock.display
        val showControls = state.settings.settings[CompatModuleDefinitions.curiosRenderControls]
        // Resources can change on reload; probe once per candidate, never per cell or frame.
        val inventoryTexture = (showControls || display.selected.cosmetic) && hasTexture(CuriosAppearance.INVENTORY_TEXTURE)
        val modeButton = if (hover?.controls == true && display.hasCosmetics) {
            ModeButton(modeBounds(strip, hover), CuriosAppearance.modeTexture(display.selected.cosmetic).takeIf(hasTexture))
        } else null
        fun control(rendering: Boolean) = ModuleSlotControl(
            texture = if (inventoryTexture) ModuleSlotControlTexture(
                CuriosAppearance.INVENTORY_TEXTURE, if (rendering) 75 else 83, 0, 256, 256,
            ) else null,
            fallbackColor = (if (rendering) 0xFFD1D1D1 else 0xFF6E6E6E).toInt(),
            tooltip = curiosText(if (rendering) "hide_render" else "show_render"),
            enabled = renderingAvailable && (!busy || completesMove),
        )
        val visibleControl = if (showControls) control(true) else null
        val hiddenControl = if (showControls) control(false) else null

        fun cell(index: Int, along: Int, across: Int): Cell {
            val stockIndex = checkNotNull(display.stockIndex(index))
            val slot = stock.snapshot.slots[stockIndex]
            val flags = display.cells[stockIndex]
            val bounds = strip.bounds(along * PITCH, across * PITCH, PITCH, PITCH)
            val look = (appearance(slot.key, slot.stack, flags) ?: ModuleSlotAppearance()).copy(standardBackground = true)
            val button = if (!flags.toggleAllowed) null else if (flags.rendering) visibleControl else hiddenControl
            return Cell(flags, ModuleSlotPlacement(slot.key, bounds.x + 1, bounds.y + 1, look, button))
        }
        val base = (0 until minOf(display.total, strip.tracks)).map { cell(it, it, 0) }
        val overflow = if (hover == null || line == null) emptyList() else
            strip.range(line, hover.lines, display.total).mapIndexed { offset, index ->
                val across = 1 + offset / strip.tracks
                cell(index, offset % strip.tracks, if (hover.forward) across else -across)
            }
        return Projection(stock.generation, display, strip, hover, base, overflow, inventoryTexture, modeButton)
    }

    fun input(state: ModuleClientSnapshot, event: ModuleInput): ModuleInputReply {
        if (state.mode != LayoutMode.USE) return ModuleInputReply()
        val wheel = event is ModuleInput.Scrolled && event.scrollY.isFinite() && event.scrollY != 0.0
        if (!wheel && event !is ModuleInput.PointerPressed && event !is ModuleInput.KeyPressed &&
            event !is ModuleInput.SlotControlActivated) return ModuleInputReply()
        val current = current(state) ?: return ModuleInputReply(consumed = wheel)
        val inventory = context.inventory ?: return ModuleInputReply(consumed = wheel)
        val stock = inventory.snapshot()?.takeIf { it.generation == current.generation }?.decode()
            ?.takeIf { it.display == current.stock }
            ?: return ModuleInputReply(consumed = wheel)

        fun activateMode(x: Double, y: Double): Boolean {
            if (current.modeButton?.bounds?.contains(x, y) != true) return false
            if (canSwitchMode) {
                val selected = current.stock.selected
                select(SelectCuriosView(current.generation, selected.copy(cosmetic = !selected.cosmetic)), anchor)
            }
            return true
        }
        return when (event) {
            is ModuleInput.SlotControlActivated -> {
                if (event.generation != current.generation ||
                    !state.settings.settings[CompatModuleDefinitions.curiosRenderControls]) return ModuleInputReply()
                val cell = current.cell(event.key) ?: return ModuleInputReply()
                if (cell.placement.control?.enabled != true || stock.snapshot.slots.none { it.key == event.key })
                    return ModuleInputReply()
                if (!busy && renderingAvailable) {
                    submit(CuriosCommands.SET_RENDERING, SetCuriosRendering(event.generation, event.key, !cell.flags.rendering))
                }
                ModuleInputReply(consumed = true)
            }
            is ModuleInput.Scrolled -> {
                if (wheel && !busy) scroll(state, inventory, stock, current.strip, if (event.scrollY > 0) -1 else 1,
                    event.modifiers and GLFW.GLFW_MOD_SHIFT != 0)
                ModuleInputReply(consumed = wheel)
            }
            is ModuleInput.PointerPressed ->
                if (event.button == GLFW.GLFW_MOUSE_BUTTON_LEFT && activateMode(event.x, event.y))
                    ModuleInputReply(consumed = true, focus = ModuleFocusRequest.KEYBOARD) else ModuleInputReply()
            is ModuleInput.KeyPressed -> when (event.keyCode) {
                GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER ->
                    ModuleInputReply(consumed = event.pointer?.let { activateMode(it.x, it.y) } == true)
                else -> ModuleInputReply()
            }
            else -> ModuleInputReply()
        }
    }

    private fun scroll(
        state: ModuleClientSnapshot, inventory: ModuleInventoryPort, stock: Stock, strip: Strip, delta: Int, shift: Boolean,
    ) {
        val display = stock.display
        val hover = offer(inventory, display, strip, compact = false)?.takeIf { it.lines > 0 } ?: return
        if (compactToolbar) {
            commit(state, inventory, stock, strip, hover, anchor, compact = false)
            return
        }
        if (!hover.controls && display.hasCosmetics && shift) {
            val toolbar = offer(inventory, display, strip, compact = true)
            if (toolbar?.controls == true && toolbar.lines == 0) commit(state, inventory, stock, strip, toolbar, anchor, compact = true)
            return
        }
        val line = completeLine(strip, display, hover.lines, anchor) ?: return
        val next = (line + delta).coerceIn(0, strip.maxLine(display.total, hover.lines))
        if (next == line) return
        val range = strip.range(next, hover.lines, display.total)
        if (display.covers(range)) {
            commit(state, inventory, stock, strip, hover, strip.firstIndex(next), compact = false)
        } else if (selectionAvailable) {
            // Cover the whole viewport, leaving spare tail capacity in the scroll direction.
            val preferred = if (delta > 0) range.first else range.last - MAX_CURIO_TAIL_SLOTS + 1
            val selection = display.selected.copy(tailStart = display.windowStart(preferred))
            if (selection != display.selected) select(SelectCuriosView(stock.generation, selection), strip.firstIndex(next))
        }
    }

    private fun select(command: SelectCuriosView, index: Int) =
        submit(CuriosCommands.SELECT_VIEW, command, Move(command, index))

    private fun <P : Any> submit(command: CommandDefinition<P, Unit>, parameters: P, move: Move? = null) {
        val sent = Request.Submitted(move)
        request = sent
        failure = null
        val submitted = context.commands.submit(command, parameters) receipt@{ result ->
            if (request !== sent) return@receipt
            failure = (result as? CommandFinal.Rejected)?.reason
            request = if (failure == null) sent.move?.let { Request.AwaitingWindow(it) } else null
            // The associated core stock can already be installed when the command callback runs.
            if (request is Request.AwaitingWindow) context.inventory?.snapshot()?.decode()?.let(::matchReceipt)
        }
        if (submitted is CommandSubmission.LocalRejected && request === sent) {
            request = null
            failure = submitted.reason
        }
    }

    private fun matchReceipt(stock: Stock): Request.AwaitingWindow? {
        val waiting = request as? Request.AwaitingWindow ?: return null
        if (waiting.generation == null && stock.generation == waiting.move.command.generation) return null
        if (stock.display.selected != waiting.move.command.selection ||
            waiting.generation?.let { it != stock.generation } == true) {
            request = null
            failure = CommandRejection.STALE_TARGET
            return null
        }
        // Once a match has been observed, a later group with the same selection cannot inherit
        // it if the first group's placement was still blocked.
        return if (waiting.generation != null) waiting else waiting.copy(generation = stock.generation).also { request = it }
    }

    fun invalidated(reason: ModuleInvalidation) {
        when (reason) {
            ModuleInvalidation.MODE_CHANGED -> {
                val state = context.snapshot()
                if (state?.contentVisible != true) reset()
                else if (state.mode == LayoutMode.USE) retireHover()
            }
            ModuleInvalidation.RETIRED -> reset()
            ModuleInvalidation.GEOMETRY_CHANGED -> if (context.snapshot()?.mode != LayoutMode.EDIT) retireHover()
            ModuleInvalidation.CONTENT_CHANGED -> accepted = null
            ModuleInvalidation.INPUT_CANCELLED -> Unit
        }
    }

    private fun retireHover() {
        compactToolbar = false
        accepted = accepted?.copy(hover = null, overflow = emptyList(), modeButton = null)
    }

    fun reset() {
        accepted = null
        request = null
        failure = null
        anchor = 0
        compactToolbar = false
        status = ModuleInventoryStatus.WAITING
    }

    companion object {
        const val PITCH = 18

        private fun ModuleInventorySnapshot.decode() = CuriosStock.decode(metadata, slots.size)?.let { Stock(this, it) }
        private fun CuriosStock.covers(range: IntRange) = range.all { stockIndex(it) != null }

        private fun completeLine(strip: Strip, stock: CuriosStock, lines: Int, anchor: Int): Int? {
            val last = strip.maxLine(stock.total, lines)
            val wanted = strip.lineOf(anchor).coerceAtMost(last)
            if (stock.covers(strip.range(wanted, lines, stock.total))) return wanted
            // A resized line can straddle the unloaded gap. Search the starts of whole
            // loaded lines, not a range with missing cells. The natural final row may be short.
            return stock.cells.indices.asSequence().map { offset ->
                if (offset < MAX_CURIO_STRIP_SLOTS) offset else stock.selected.tailStart + (offset - MAX_CURIO_STRIP_SLOTS)
            }.filter { it >= strip.tracks && it % strip.tracks == 0 }.map(strip::lineOf)
                .filter { it <= last && stock.covers(strip.range(it, lines, stock.total)) }.minByOrNull { abs(it - wanted) }
        }

        private fun modeBounds(strip: Strip, area: ModuleInventoryHoverArea): Bounds {
            val length = if (strip.horizontal) area.width else area.height
            val near = if (strip.horizontal) area.x else area.y
            val cross = if (strip.horizontal) area.y else area.x
            val depth = if (strip.horizontal) area.height else area.width
            val farBand = if (area.forward) cross + depth - PITCH else cross
            val start = near + (length - PITCH) / 2
            val center = strip.bounds(start, farBand, PITCH, PITCH)
            return Bounds(center.x + 1, center.y + 2, 16, 14)
        }
    }
}

internal fun curiosText(key: String, vararg args: Any) =
    Component.translatable("screen.latticeui_compat.curios.$key", *args)
