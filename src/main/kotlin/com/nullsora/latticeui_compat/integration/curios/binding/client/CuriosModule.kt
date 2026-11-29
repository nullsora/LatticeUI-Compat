package com.nullsora.latticeui_compat.integration.curios.binding.client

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
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotAppearance
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW
import java.util.Locale

internal class CuriosModule(
    private val context: ModuleClientContext,
    private val appearance: (String, ItemStack, CuriosCellFlags) -> ModuleSlotAppearance? = CuriosAppearance::of,
) : ClientModule {
    private data class Bounds(val x: Int, val y: Int, val width: Int, val height: Int) {
        fun contains(x: Double, y: Double) = x >= this.x && y >= this.y && x < this.x + width && y < this.y + height
    }
    private data class Cell(val key: String, val flags: CuriosCellFlags, val x: Int, val y: Int) {
        val renderButton get() = Bounds(x + 17, y, 6, 9)
    }
    private data class Controls(val generation: Long, val page: CuriosPage, val cells: List<Cell>)

    private var controls: Controls? = null
    private var status = ModuleInventoryStatus.WAITING
    private var requestSerial = 0L
    private var pending = false
    private var failure: CommandRejection? = null
    private var pageAvailable = false
    private var renderingAvailable = false
    private var closed = false

    override fun tick(state: ModuleClientSnapshot) {
        if (closed) return
        pageAvailable = context.commands.availability(CuriosCommands.SELECT_PAGE) is CommandAvailability.Available
        renderingAvailable = context.commands.availability(CuriosCommands.SET_RENDERING) is CommandAvailability.Available
        val inventory = context.inventory
        status = inventory?.status ?: ModuleInventoryStatus.UNAVAILABLE
        val snapshot = inventory?.snapshot()
        val page = snapshot?.let { CuriosPage.decode(it.metadata, it.slots.size) }
        if (snapshot == null || page == null || state.mode != LayoutMode.USE) {
            if (snapshot != null && state.mode == LayoutMode.USE) {
                status = ModuleInventoryStatus.UNAVAILABLE
                inventory.place(snapshot.generation, emptyList())
            }
            controls = null
            return
        }
        val cells = snapshot.slots.mapIndexed { index, slot ->
            // Minimum footprint fits all 8 native columns and rows; render control gutters
            // never overlap the hit box of the current or neighboring native slot.
            Cell(slot.key, page.cells[index], 3 + index % page.columns * 24, 29 + index / page.columns * 18)
        }
        val placed = inventory.place(snapshot.generation, cells.zip(snapshot.slots).map { (cell, slot) ->
            ModuleSlotPlacement(cell.key, cell.x, cell.y, appearance(cell.key, slot.stack, cell.flags))
        })
        if (!placed) status = ModuleInventoryStatus.UNAVAILABLE
        val next = if (placed) Controls(snapshot.generation, page, cells) else null
        if (controls != next) {
            controls = next
            context.invalidateContent()
        }
    }

    override fun render(frame: ModuleRenderFrame) {
        if (closed || frame.state.mode != LayoutMode.USE) return
        val gui = frame.gui
        val font = Minecraft.getInstance().font
        val current = controls
        val page = current?.page
        val showRender = frame.state.settings.settings[CompatModuleDefinitions.curiosRenderControls]
        fun button(bounds: Bounds, label: Component, enabled: Boolean, tooltip: Component = label) {
            val hover = frame.hovered && bounds.contains(frame.mouseX, frame.mouseY)
            val background = if (!enabled) 0xFF282C32 else if (hover) 0xFF566372 else 0xFF3B424B
            gui.fill(bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height, background.toInt())
            gui.drawCenteredString(font, label, bounds.x + bounds.width / 2, bounds.y + (bounds.height - font.lineHeight) / 2,
                if (enabled) 0xFFFFFF else 0x929AA8)
            if (hover) frame.tooltip { it.renderTooltip(font, tooltip, frame.screenMouseX.toInt(), frame.screenMouseY.toInt()) }
        }
        val width = frame.state.width
        val canChangePage = pageAvailable && !pending
        button(previous(), Component.literal("<"), canChangePage && page != null && page.selected.page > 0, text("previous"))
        button(next(width), Component.literal(">"), canChangePage && page != null && page.selected.page + 1 < page.pages, text("next"))
        button(mode(width), text(if (page?.selected?.cosmetic == true) "cosmetic" else "functional"),
            canChangePage && page?.hasCosmetics == true, text("switch_mode"))
        if (page != null) {
            gui.drawCenteredString(font, "${page.selected.page + 1}/${page.pages}", width / 2, 18, 0xD6DCE4)
        }
        for (cell in current?.cells.orEmpty()) {
            val background = when {
                !cell.flags.active -> 0xFF312B22
                cell.key.startsWith("c:") -> 0xFF302641
                else -> 0xFF20252C
            }
            gui.fill(cell.x - 1, cell.y - 1, cell.x + 17, cell.y + 17, background.toInt())
            if (showRender && cell.flags.toggleAllowed) {
                val bounds = cell.renderButton
                val hover = frame.hovered && bounds.contains(frame.mouseX, frame.mouseY)
                val color = when {
                    pending || !renderingAvailable -> 0xFF545B65
                    cell.flags.rendering -> if (hover) 0xFF80C990 else 0xFF559B69
                    else -> if (hover) 0xFFC38978 else 0xFF976050
                }
                gui.fill(bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height, color.toInt())
                if (hover) frame.tooltip {
                    it.renderTooltip(font, text(if (cell.flags.rendering) "hide_render" else "show_render"),
                        frame.screenMouseX.toInt(), frame.screenMouseY.toInt())
                }
            }
        }
        val message = when {
            pending -> text("pending")
            failure != null -> text("rejected", Component.translatable(
                "screen.latticeui_compat.command.${failure!!.name.lowercase(Locale.ROOT)}"))
            status == ModuleInventoryStatus.UNAVAILABLE -> text("unavailable")
            status == ModuleInventoryStatus.WAITING || current == null -> text("waiting")
            current.cells.isEmpty() -> text("empty")
            else -> null
        }
        if (message != null) {
            val top = frame.state.height - 15
            gui.drawString(font, message, 3, top, 0xB6C0CE, false)
            if (frame.hovered && frame.mouseY >= top) frame.tooltip {
                it.renderTooltip(font, message, frame.screenMouseX.toInt(), frame.screenMouseY.toInt())
            }
        }
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        val state = context.snapshot() ?: return ModuleInputReply()
        if (closed || state.mode != LayoutMode.USE) return ModuleInputReply()
        val scroll = event as? ModuleInput.Scrolled
        val wheel = scroll != null && scroll.scrollY.isFinite() && scroll.scrollY != 0.0
        val current = controls ?: return ModuleInputReply(consumed = wheel)
        // Published controls and their click targets must be from the very same stock as the
        // current host generation. The server independently authenticates every command.
        val stock = context.inventory?.snapshot() ?: return ModuleInputReply(consumed = wheel)
        if (stock.generation != current.generation || CuriosPage.decode(stock.metadata, stock.slots.size) != current.page)
            return ModuleInputReply(consumed = wheel)
        val selected = current.page.selected
        fun turn(delta: Int) {
            val page = selected.page + delta
            if (!pending && page in 0 until current.page.pages) {
                submit(CuriosCommands.SELECT_PAGE, SelectCuriosPage(current.generation, selected.copy(page = page)))
            }
        }
        fun activate(x: Double, y: Double): Boolean = when {
            previous().contains(x, y) -> { turn(-1); true }
            next(state.width).contains(x, y) -> { turn(1); true }
            mode(state.width).contains(x, y) -> {
                if (!pending && current.page.hasCosmetics) submit(CuriosCommands.SELECT_PAGE,
                    SelectCuriosPage(current.generation, selected.copy(cosmetic = !selected.cosmetic)))
                true
            }
            state.settings.settings[CompatModuleDefinitions.curiosRenderControls] -> {
                val cell = current.cells.firstOrNull { it.flags.toggleAllowed && it.renderButton.contains(x, y) }
                if (cell != null && !pending) submit(CuriosCommands.SET_RENDERING,
                    SetCuriosRendering(current.generation, cell.key, !cell.flags.rendering))
                cell != null
            }
            else -> false
        }
        return when (event) {
            is ModuleInput.Scrolled -> {
                if (wheel) turn(if (event.scrollY > 0) -1 else 1)
                ModuleInputReply(consumed = wheel)
            }
            is ModuleInput.PointerPressed -> if (event.button == GLFW.GLFW_MOUSE_BUTTON_LEFT && activate(event.x, event.y))
                ModuleInputReply(consumed = true, focus = ModuleFocusRequest.KEYBOARD) else ModuleInputReply()
            is ModuleInput.KeyPressed -> when (event.keyCode) {
                GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN -> {
                    if (event.pointer == null) ModuleInputReply() else {
                        turn(if (event.keyCode == GLFW.GLFW_KEY_PAGE_UP) -1 else 1)
                        ModuleInputReply(consumed = true)
                    }
                }
                GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER ->
                    ModuleInputReply(consumed = event.pointer?.let { activate(it.x, it.y) } == true)
                else -> ModuleInputReply()
            }
            else -> ModuleInputReply()
        }
    }

    private fun <P : Any> submit(command: CommandDefinition<P, Unit>, parameters: P) {
        pending = true
        failure = null
        val serial = ++requestSerial
        val submitted = context.commands.submit(command, parameters) { result ->
            if (closed || serial != requestSerial) return@submit
            pending = false
            failure = (result as? CommandFinal.Rejected)?.reason
        }
        if (submitted is CommandSubmission.LocalRejected && serial == requestSerial) {
            pending = false
            failure = submitted.reason
        }
    }

    override fun invalidated(reason: ModuleInvalidation) {
        if (reason == ModuleInvalidation.MODE_CHANGED || reason == ModuleInvalidation.RETIRED) {
            controls = null
            pending = false
            failure = null
            requestSerial++
        }
    }

    override fun close() {
        closed = true
        controls = null
        pending = false
        requestSerial++
    }

    companion object {
        val factory = ClientModuleFactory { CuriosModule(it) }
        private fun text(key: String, vararg args: Any) = Component.translatable("screen.latticeui_compat.curios.$key", *args)
        private fun previous() = Bounds(3, 3, 20, 14)
        private fun next(width: Int) = Bounds(width - 23, 3, 20, 14)
        private fun mode(width: Int) = Bounds(26, 3, width - 52, 14)
    }
}
