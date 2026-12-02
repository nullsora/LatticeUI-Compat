package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.mojang.blaze3d.systems.RenderSystem
import com.nullsora.latticeui.api.client.ClientModule
import com.nullsora.latticeui.api.client.ClientModuleFactory
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocusRequest
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInputReply
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryAxis
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverArea
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverPart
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
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosViewRequest
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_CURIO_STRIP_SLOTS
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_CURIO_TAIL_SLOTS
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosView
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW
import java.util.Locale
import kotlin.math.abs

internal class CuriosModule(
    private val context: ModuleClientContext,
    private val appearance: (String, ItemStack, CuriosCellFlags) -> ModuleSlotAppearance? = CuriosAppearance::of,
    private val hasTexture: (ResourceLocation) -> Boolean = CuriosAppearance::hasTexture,
) : ClientModule {
    private data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int) {
        fun contains(x: Double, y: Double) = x >= this.x && y >= this.y && x < this.x + width && y < this.y + height
    }
    private data class Strip(val axis: ModuleInventoryAxis, val tracks: Int) {
        val horizontal get() = axis == ModuleInventoryAxis.HORIZONTAL
        fun bounds(along: Int, across: Int, length: Int, depth: Int) = if (horizontal)
            Bounds(along, across, length, depth) else Bounds(across, along, depth, length)
        fun overflowLines(total: Int) = (total - 1).coerceAtLeast(0) / tracks
        fun maxLine(total: Int, lines: Int) = (overflowLines(total) - maxOf(1, lines)).coerceAtLeast(0)
        fun lineOf(index: Int) = (index / tracks - 1).coerceAtLeast(0)
        fun firstIndex(line: Int) = (line + 1) * tracks
        fun range(line: Int, lines: Int, total: Int): IntRange {
            val start = firstIndex(line)
            val end = minOf(total.toLong(), start.toLong() + lines.toLong() * tracks).toInt()
            return start until end
        }
    }
    private data class Cell(val key: String, val flags: CuriosCellFlags, val bounds: Bounds, val control: ModuleSlotControl?)
    private data class Projection(
        val generation: Long, val stock: CuriosStock, val strip: Strip, val hover: ModuleInventoryHoverArea?,
        val base: List<Cell>, val overflow: List<Cell>, val hasInventoryTexture: Boolean, val modeTexture: ResourceLocation?,
    )
    private data class PendingView(val generation: Long, val selection: CuriosViewRequest, val firstIndex: Int)

    private var projection: Projection? = null
    private var status = ModuleInventoryStatus.WAITING
    // Logical anchor, independent of stock offsets and of the current strip width.
    private var scrollAnchor = 0
    private var compactToolbar = false
    private var requestSerial = 0L
    private var pending = false
    private var pendingView: PendingView? = null
    private val busy get() = pending || pendingView != null
    private var failure: CommandRejection? = null
    private var selectionAvailable = false
    private var renderingAvailable = false
    private var closed = false

    override fun tick(state: ModuleClientSnapshot) {
        if (closed || state.mode != LayoutMode.USE) return
        selectionAvailable = context.commands.availability(CuriosCommands.SELECT_VIEW) is CommandAvailability.Available
        renderingAvailable = context.commands.availability(CuriosCommands.SET_RENDERING) is CommandAvailability.Available
        val inventory = context.inventory
        status = inventory?.status ?: ModuleInventoryStatus.UNAVAILABLE
        val snapshot = inventory?.snapshot()
        val stock = snapshot?.let { CuriosStock.decode(it.metadata, it.slots.size) }
        if (inventory == null || snapshot == null || stock == null) {
            if (inventory != null && snapshot != null) {
                status = ModuleInventoryStatus.UNAVAILABLE
                inventory.place(snapshot.generation, emptyList(), null)
            }
            if (!pending && status == ModuleInventoryStatus.UNAVAILABLE) pendingView = null
            projection = null
            compactToolbar = false
            return
        }
        val strip = strip(state)
        val hover = hoverArea(inventory, stock, strip)
        if (hover?.controls != true) compactToolbar = false
        val request = pendingView?.takeIf { !pending && snapshot.generation != it.generation }
        val matched = request?.takeIf { stock.selected == it.selection }
        if (request != null && matched == null) {
            pendingView = null
            failure = CommandRejection.STALE_TARGET
        }
        if (publish(state, inventory, snapshot, stock, strip, hover, matched?.firstIndex ?: scrollAnchor) && matched != null) {
            if (hover == null || hover.lines == 0) scrollAnchor = matched.firstIndex
            pendingView = null
        }
    }

    private fun hoverArea(inventory: ModuleInventoryPort, stock: CuriosStock, strip: Strip,
                          controlsOnly: Boolean = compactToolbar): ModuleInventoryHoverArea? {
        val controls = stock.hasCosmetics
        if (controlsOnly && controls) return inventory.hoverArea(strip.axis, 0, true)
        val overflow = strip.overflowLines(stock.total)
        // Leave enough room to align a loaded window to any strip width after a resize.
        val lines = if (stock.total <= MAX_CURIO_STRIP_SLOTS + MAX_CURIO_TAIL_SLOTS) overflow
            else minOf(overflow, (MAX_CURIO_TAIL_SLOTS - strip.tracks + 1) / strip.tracks)
        return inventory.hoverArea(strip.axis, lines, controls)
    }

    private fun publish(
        state: ModuleClientSnapshot, inventory: ModuleInventoryPort, snapshot: ModuleInventorySnapshot, stock: CuriosStock,
        strip: Strip, hover: ModuleInventoryHoverArea?, anchor: Int,
    ): Boolean {
        val placements = mutableListOf<ModuleSlotPlacement>()
        val showRenderControls = state.settings.settings[CompatModuleDefinitions.curiosRenderControls]
        // The resource manager may be replaced on reload; probe once per projection, never per cell or frame.
        val inventoryTexture = (showRenderControls || stock.selected.cosmetic) && hasTexture(CuriosAppearance.INVENTORY_TEXTURE)
        val modeTexture = if (hover?.controls == true && stock.hasCosmetics) {
            CuriosAppearance.modeTexture(stock.selected.cosmetic).takeIf(hasTexture)
        } else null
        fun control(rendering: Boolean) = ModuleSlotControl(
            texture = if (inventoryTexture) ModuleSlotControlTexture(CuriosAppearance.INVENTORY_TEXTURE,
                if (rendering) 75 else 83, 0, 256, 256) else null,
            fallbackColor = (if (rendering) 0xFFD1D1D1 else 0xFF6E6E6E).toInt(),
            tooltip = text(if (rendering) "hide_render" else "show_render"),
            enabled = renderingAvailable && !busy,
        )
        val visibleControl = if (showRenderControls) control(true) else null
        val hiddenControl = if (showRenderControls) control(false) else null

        fun cell(index: Int, along: Int, across: Int): Cell? {
            val stockIndex = stock.stockIndex(index) ?: return null
            val slot = snapshot.slots[stockIndex]
            val flags = stock.cells[stockIndex]
            val bounds = strip.bounds(along * PITCH, across * PITCH, PITCH, PITCH)
            val appearance = (appearance(slot.key, slot.stack, flags) ?: ModuleSlotAppearance()).copy(standardBackground = true)
            val control = if (!flags.toggleAllowed) null else if (flags.rendering) visibleControl else hiddenControl
            placements += ModuleSlotPlacement(slot.key, bounds.x + 1, bounds.y + 1, appearance, control)
            return Cell(slot.key, flags, bounds, control)
        }
        val base = (0 until minOf(stock.total, strip.tracks)).mapNotNull { cell(it, it, 0) }
        val line = if (hover == null) 0 else visibleLine(strip, stock, hover.lines, anchor)
        val overflow = if (hover == null) emptyList() else {
            val range = strip.range(line, hover.lines, stock.total)
            range.mapIndexedNotNull { offset, index ->
                val across = 1 + offset / strip.tracks
                cell(index, offset % strip.tracks, if (hover.forward) across else -across)
            }
        }
        if (!inventory.place(snapshot.generation, placements, hover)) {
            // Core can keep the previous projection during a native gesture. Do not move
            // frames or controls independently of that native mapping.
            if (projection?.generation != snapshot.generation || projection?.strip != strip) {
                status = ModuleInventoryStatus.UNAVAILABLE
                projection = null
            }
            return false
        }
        projection = Projection(snapshot.generation, stock, strip, hover, base, overflow, inventoryTexture, modeTexture)
        if (hover != null && hover.lines > 0) scrollAnchor = strip.firstIndex(line)
        return true
    }

    override fun render(frame: ModuleRenderFrame) {
        if (closed || frame.state.mode != LayoutMode.USE) return
        val strip = strip(frame.state)
        val current = projection?.takeIf { it.strip == strip }
        if (current != null) drawCosmeticCells(frame, current, current.base)
        val message = message(current) ?: return
        drawStatus(frame, strip, current)
        if (frame.hovered) tooltip(frame, message)
    }

    private fun drawStatus(frame: ModuleRenderFrame, strip: Strip, current: Projection?) {
        val color = when {
            busy -> 0xFFE4BE66
            failure != null || status == ModuleInventoryStatus.UNAVAILABLE -> 0xFFE69183
            else -> 0xFFB6C0CE
        }.toInt()
        val blank = current?.base?.size ?: 0
        if (blank < strip.tracks) {
            val bounds = strip.bounds(blank * PITCH, 0, PITCH, PITCH)
            val glyph = when {
                busy -> "..."
                failure != null || status == ModuleInventoryStatus.UNAVAILABLE -> "!"
                current == null || status == ModuleInventoryStatus.WAITING -> "..."
                else -> "-"
            }
            frame.gui.drawCenteredString(Minecraft.getInstance().font, glyph, bounds.x + 9, bounds.y + 5, color)
        } else {
            // A status indicator may touch the frame, but never covers a live slot.
            val y = if (current?.hover?.forward == false && strip.horizontal) PITCH - 1 else 0
            frame.gui.fill(1, y, 6, y + 1, color)
        }
    }

    override fun renderInventoryHover(frame: ModuleRenderFrame, area: ModuleInventoryHoverArea, part: ModuleInventoryHoverPart) {
        if (closed || frame.state.mode != LayoutMode.USE) return
        val current = projection?.takeIf { it.hover == area && it.strip == strip(frame.state) } ?: return
        when (part) {
            ModuleInventoryHoverPart.BACKGROUND -> drawCosmeticCells(frame, current, current.overflow)
            ModuleInventoryHoverPart.CONTROLS -> {
                val status = message(current)
                val label = drawModeButton(frame, current)
                if (frame.hovered) {
                    val hint = if (!area.controls && current.stock.hasCosmetics) text("compact_controls") else null
                    (status ?: label ?: hint)?.let { tooltip(frame, it) }
                }
            }
        }
    }

    private fun drawCosmeticCells(frame: ModuleRenderFrame, current: Projection, cells: List<Cell>) {
        if (cells.isEmpty() || !current.stock.selected.cosmetic) return
        val gui = frame.gui
        blended {
            for (cell in cells) {
                if (!cell.key.startsWith("c:")) continue
                val (x, y) = cell.bounds
                if (current.hasInventoryTexture) gui.blit(CuriosAppearance.INVENTORY_TEXTURE, x, y, 32, 50, PITCH, PITCH)
                else gui.fill(x + 1, y + PITCH - 4, x + PITCH - 1, y + PITCH - 1, 0xA0871FC4.toInt())
            }
        }
    }

    private fun drawModeButton(frame: ModuleRenderFrame, current: Projection): Component? {
        val bounds = modeButton(current) ?: return null
        val hovered = frame.hovered && bounds.contains(frame.mouseX, frame.mouseY)
        val enabled = selectionAvailable && !busy
        val cosmetic = current.stock.selected.cosmetic
        val background = when {
            !enabled -> 0xFF282C32
            hovered -> 0xFF566372
            else -> 0xFF3B424B
        }
        val gui = frame.gui
        gui.fill(bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height, background.toInt())
        val texture = current.modeTexture
        if (texture != null) blended {
            gui.blit(texture, bounds.x, bounds.y, bounds.width, bounds.height, 0f, 0f, 20, 17, 20, 17)
        } else {
            gui.drawCenteredString(Minecraft.getInstance().font, if (cosmetic) "C" else "F",
                bounds.x + bounds.width / 2, bounds.y + (bounds.height - 9) / 2, if (enabled) 0xFFFFFF else 0x929AA8)
        }
        return if (hovered) text("switch_mode", text(if (cosmetic) "cosmetic" else "functional")) else null
    }

    private fun modeButton(current: Projection): Bounds? {
        val area = current.hover?.takeIf { it.controls && current.stock.hasCosmetics } ?: return null
        val strip = current.strip
        val length = if (strip.horizontal) area.width else area.height
        val near = if (strip.horizontal) area.x else area.y
        val cross = if (strip.horizontal) area.y else area.x
        val depth = if (strip.horizontal) area.height else area.width
        val farBand = if (area.forward) cross + depth - PITCH else cross
        val start = near + (length - PITCH) / 2
        val center = strip.bounds(start, farBand, PITCH, PITCH)
        return Bounds(center.x + 1, center.y + 2, 16, 14)
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        val state = context.snapshot() ?: return ModuleInputReply()
        if (closed || state.mode != LayoutMode.USE) return ModuleInputReply()
        val wheel = event is ModuleInput.Scrolled && event.scrollY.isFinite() && event.scrollY != 0.0
        val current = projection?.takeIf { it.strip == strip(state) } ?: return ModuleInputReply(consumed = wheel)
        val inventory = context.inventory ?: return ModuleInputReply(consumed = wheel)
        val snapshot = inventory.snapshot()?.takeIf { it.generation == current.generation }
            ?: return ModuleInputReply(consumed = wheel)
        // Controls are scoped to exactly the metadata and stock generation we published.
        val stock = current.stock
        if (CuriosStock.decode(snapshot.metadata, snapshot.slots.size) != stock) return ModuleInputReply(consumed = wheel)
        fun activate(x: Double, y: Double): Boolean {
            if (modeButton(current)?.contains(x, y) != true) return false
            if (!busy && selectionAvailable) {
                select(snapshot.generation, stock.selected.copy(cosmetic = !stock.selected.cosmetic), scrollAnchor)
            }
            return true
        }
        return when (event) {
            is ModuleInput.SlotControlActivated -> {
                if (event.generation != current.generation ||
                    !state.settings.settings[CompatModuleDefinitions.curiosRenderControls]) return ModuleInputReply()
                val cell = current.base.firstOrNull { it.key == event.key }
                    ?: current.overflow.firstOrNull { it.key == event.key }
                    ?: return ModuleInputReply()
                if (cell.control?.enabled != true || snapshot.slots.none { it.key == event.key }) return ModuleInputReply()
                if (!busy && renderingAvailable) {
                    submit(CuriosCommands.SET_RENDERING, SetCuriosRendering(event.generation, event.key, !cell.flags.rendering))
                }
                ModuleInputReply(consumed = true)
            }
            is ModuleInput.Scrolled -> {
                if (wheel && !busy) scroll(state, inventory, snapshot, current, if (event.scrollY > 0) -1 else 1,
                    event.modifiers and GLFW.GLFW_MOD_SHIFT != 0)
                ModuleInputReply(consumed = wheel)
            }
            is ModuleInput.PointerPressed -> if (event.button == GLFW.GLFW_MOUSE_BUTTON_LEFT && activate(event.x, event.y))
                ModuleInputReply(consumed = true, focus = ModuleFocusRequest.KEYBOARD) else ModuleInputReply()
            is ModuleInput.KeyPressed -> when (event.keyCode) {
                GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER ->
                    ModuleInputReply(consumed = event.pointer?.let { activate(it.x, it.y) } == true)
                else -> ModuleInputReply()
            }
            else -> ModuleInputReply()
        }
    }

    private fun scroll(
        state: ModuleClientSnapshot, inventory: ModuleInventoryPort, snapshot: ModuleInventorySnapshot,
        current: Projection, delta: Int, shift: Boolean,
    ) {
        val stock = current.stock
        val strip = current.strip
        val hover = hoverArea(inventory, stock, strip, controlsOnly = false)?.takeIf { it.lines > 0 } ?: return
        if (compactToolbar) {
            if (publish(state, inventory, snapshot, stock, strip, hover, scrollAnchor)) compactToolbar = false
            return
        }
        val line = visibleLine(strip, stock, hover.lines, scrollAnchor)
        if (!hover.controls && stock.hasCosmetics && shift) {
            val toolbar = hoverArea(inventory, stock, strip, controlsOnly = true)
            if (toolbar?.controls == true && toolbar.lines == 0 &&
                publish(state, inventory, snapshot, stock, strip, toolbar, scrollAnchor)) {
                compactToolbar = true
            }
            return
        }
        val next = (line + delta).coerceIn(0, strip.maxLine(stock.total, hover.lines))
        val range = strip.range(next, hover.lines, stock.total)
        if (range.all { stock.stockIndex(it) != null }) {
            if (next != line) publish(state, inventory, snapshot, stock, strip, hover, strip.firstIndex(next))
        } else if (selectionAvailable) {
            // Cover the whole requested viewport, and leave spare window capacity in
            // the scroll direction so the next wheel can normally stay local again.
            val preferred = if (delta > 0) range.first else range.last - MAX_CURIO_TAIL_SLOTS + 1
            val selection = stock.selected.copy(tailStart = stock.windowStart(preferred))
            if (selection != stock.selected) select(snapshot.generation, selection, strip.firstIndex(next))
        }
    }

    private fun select(generation: Long, selection: CuriosViewRequest, index: Int) =
        submit(CuriosCommands.SELECT_VIEW, SelectCuriosView(generation, selection), PendingView(generation, selection, index))

    private fun <P : Any> submit(command: CommandDefinition<P, Unit>, parameters: P, view: PendingView? = null) {
        pending = true
        pendingView = view
        failure = null
        val serial = ++requestSerial
        val submitted = context.commands.submit(command, parameters) { result ->
            if (closed || serial != requestSerial) return@submit
            pending = false
            failure = (result as? CommandFinal.Rejected)?.reason
            if (failure != null) pendingView = null
        }
        if (submitted is CommandSubmission.LocalRejected && serial == requestSerial) {
            pending = false
            pendingView = null
            failure = submitted.reason
        }
    }

    private fun message(current: Projection?): Component? = when {
        busy -> text("pending")
        failure != null -> text("rejected", Component.translatable(
            "screen.latticeui_compat.command.${requireNotNull(failure).name.lowercase(Locale.ROOT)}"))
        status == ModuleInventoryStatus.UNAVAILABLE -> text("unavailable")
        status == ModuleInventoryStatus.WAITING || current == null -> text("waiting")
        current.stock.total == 0 -> text("empty")
        else -> null
    }

    override fun invalidated(reason: ModuleInvalidation) {
        if (reason == ModuleInvalidation.MODE_CHANGED || reason == ModuleInvalidation.RETIRED) reset()
        if (reason == ModuleInvalidation.GEOMETRY_CHANGED) compactToolbar = false
        if (reason == ModuleInvalidation.CONTENT_CHANGED) projection = null
    }

    override fun close() {
        closed = true
        reset()
    }

    private fun reset() {
        projection = null
        pending = false
        pendingView = null
        failure = null
        scrollAnchor = 0
        compactToolbar = false
        status = ModuleInventoryStatus.WAITING
        requestSerial++
    }

    companion object {
        val factory = ClientModuleFactory { CuriosModule(it) }
        private const val PITCH = 18
        private fun text(key: String, vararg args: Any) = Component.translatable("screen.latticeui_compat.curios.$key", *args)
        private fun tooltip(frame: ModuleRenderFrame, message: Component) {
            frame.tooltip { it.renderTooltip(Minecraft.getInstance().font, message, frame.screenMouseX.toInt(), frame.screenMouseY.toInt()) }
        }
        private inline fun blended(draw: () -> Unit) {
            RenderSystem.defaultBlendFunc()
            RenderSystem.enableBlend()
            try {
                draw()
            } finally {
                RenderSystem.disableBlend()
            }
        }
        private fun strip(state: ModuleClientSnapshot): Strip =
            if (state.variantId == "vertical") Strip(ModuleInventoryAxis.VERTICAL, (state.height / PITCH).coerceIn(1, MAX_CURIO_STRIP_SLOTS))
            else Strip(ModuleInventoryAxis.HORIZONTAL, (state.width / PITCH).coerceIn(1, MAX_CURIO_STRIP_SLOTS))
        private fun visibleLine(strip: Strip, stock: CuriosStock, lines: Int, anchor: Int): Int {
            val last = strip.maxLine(stock.total, lines)
            val wanted = strip.lineOf(anchor).coerceAtMost(last)
            fun complete(line: Int) = strip.range(line, lines, stock.total).all { stock.stockIndex(it) != null }
            if (lines == 0 || complete(wanted)) return wanted
            // A resize can put the desired first row across the gap between the pinned
            // slots and the tail. Use the nearest complete loaded view until the next wheel.
            return stock.cells.indices.asSequence().map { offset ->
                if (offset < MAX_CURIO_STRIP_SLOTS) offset else stock.selected.tailStart + (offset - MAX_CURIO_STRIP_SLOTS)
            }.filter { it >= strip.tracks && it % strip.tracks == 0 }.map(strip::lineOf)
                .filter { it <= last && complete(it) }.minByOrNull { abs(it - wanted) } ?: wanted
        }
    }
}
