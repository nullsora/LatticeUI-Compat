package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.client.ClientModule
import com.nullsora.latticeui.api.client.ClientModuleFactory
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInputReply
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.target.CuriosDisplayPage
import com.nullsora.latticeui_compat.integration.curios.target.CuriosDisplayRow
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosControlsSnapshot
import com.nullsora.latticeui_compat.integration.curios.shared.ReadCuriosControls
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.Optional

/** Display state is per instance. Actual inventory actions are not part of this module slice. */
class CuriosModule private constructor(
    private val context: ModuleClientContext,
    private val view: CuriosClientView,
) : ClientModule {
    private var closed = false
    private var cosmetic = false
    private var page = 0
    private var display: CuriosDisplayPage? = null
    private var controls: CuriosControlsSnapshot? = null
    private var waiting = false
    private var requestSerial = 0L
    private var failure: CommandRejection? = null
    private var readAvailable = false
    private var setAvailable = false

    override fun tick(state: ModuleClientSnapshot) {
        if (closed) return
        // Capability discovery is tick work, not a render-side request or a target read.
        readAvailable = context.commands.availability(CuriosCommands.READ) is CommandAvailability.Available
        setAvailable = context.commands.availability(CuriosCommands.SET_RENDERING) is CommandAvailability.Available
        display = view.read(page, cosmetic)
        display?.let { if (page != it.page) clearControls(); page = it.page }
        // Native synchronization has no shared revision with the UI. Retire the preceding tick's
        // hover/tooltip even for same-sized handler replacements; no physical action is replayed.
        context.invalidateContent()
    }

    override fun render(frame: ModuleRenderFrame) {
        if (closed) return
        val gui = frame.gui
        val font = Minecraft.getInstance().font
        val state = frame.state
        val current = display
        fun button(left: Int, top: Int, right: Int, bottom: Int, text: Component, enabled: Boolean) {
            gui.fill(left, top, right, bottom, if (enabled) 0xFF3B424B.toInt() else 0xFF252A31.toInt())
            gui.drawCenteredString(font, text, (left + right) / 2, top + (bottom - top - font.lineHeight) / 2, if (enabled) 0xFFFFFF else 0x8F969F)
        }
        button(4, 4, 94, 20, Component.translatable(if (cosmetic) "screen.latticeui_compat.curios.cosmetic" else "screen.latticeui_compat.curios.functional"), current?.hasCosmetics == true)
        button(98, 4, state.width - 4, 20, Component.translatable("screen.latticeui_compat.curios.refresh"), readAvailable && !waiting)
        button(4, 22, 22, 34, Component.literal("<"), current != null && page > 0)
        button(state.width - 22, 22, state.width - 4, 34, Component.literal(">"), current != null && page + 1 < current.pages)
        gui.drawCenteredString(font, "${page + 1}/${current?.pages ?: 1}", state.width / 2, 23, 0xD6DCE4)
        if (current == null) {
            gui.drawString(font, Component.translatable("screen.latticeui_compat.curios.waiting"), 4, 40, 0xAEB7C4, false)
        } else {
            for (cell in cells(state)) {
                val row = cell.row
                gui.fill(cell.left, cell.top, cell.left + 18, cell.top + 18, if (row.active) 0xFF20252C.toInt() else 0xFF15181E.toInt())
                if (!row.stack.isEmpty) {
                    gui.renderItem(row.stack, cell.left + 1, cell.top + 1)
                    gui.renderItemDecorations(font, row.stack, cell.left + 1, cell.top + 1)
                } else {
                    gui.drawString(font, row.identifier.take(1).uppercase(), cell.left + 5, cell.top + 4, 0x727D8D, false)
                }
                val control = controls?.takeIf { it.page == page && it.cosmetic == cosmetic }?.groups
                    ?.firstOrNull { it.identifier == row.identifier }?.slots?.firstOrNull { it.index == row.index }
                val enabled = setAvailable && !waiting && row.toggleAllowed && control?.toggleAllowed == true &&
                    row.rendering == control.rendering && row.active == control.active && row.cosmetic == control.cosmetic
                if (row.toggleAllowed) {
                    gui.fill(cell.left + 10, cell.top, cell.left + 18, cell.top + 8,
                        if (!enabled) 0xFF545B65.toInt() else if (row.rendering) 0xFF559B69.toInt() else 0xFF976050.toInt())
                }
                if (!row.active) gui.fill(cell.left, cell.top + 16, cell.left + 18, cell.top + 18, 0xFFA68541.toInt())
                if (frame.hovered && frame.mouseX >= cell.left && frame.mouseX < cell.left + 18 && frame.mouseY >= cell.top && frame.mouseY < cell.top + 18) {
                    val screenX = frame.screenMouseX.toInt()
                    val screenY = frame.screenMouseY.toInt()
                    frame.tooltip { graphics ->
                        if (!closed && display === current) {
                            val lines = if (row.stack.isEmpty) mutableListOf<Component>() else Screen.getTooltipFromItem(Minecraft.getInstance(), row.stack).toMutableList()
                            lines += Component.literal("${row.identifier} #${row.index}")
                            if (!row.active) lines += Component.translatable("screen.latticeui_compat.curios.inactive")
                            if (!row.toggleAllowed) lines += Component.translatable("screen.latticeui_compat.curios.render_forbidden")
                            graphics.renderTooltip(font, lines, Optional.empty(), screenX, screenY)
                        }
                    }
                }
            }
        }
        val status = when {
            waiting -> Component.translatable("screen.latticeui_compat.curios.pending")
            failure != null -> Component.translatable("screen.latticeui_compat.curios.rejected",
                Component.translatable("screen.latticeui_compat.command.${failure!!.name.lowercase(java.util.Locale.ROOT)}"))
            !readAvailable -> Component.translatable("screen.latticeui_compat.curios.controls_unavailable")
            controls == null -> Component.translatable("screen.latticeui_compat.curios.refresh_hint")
            else -> Component.translatable("screen.latticeui_compat.curios.controls_ready")
        }
        gui.drawString(font, status, 4, state.height - 18, 0xB6C0CE, false)
        gui.drawString(font, Component.translatable("screen.latticeui_compat.curios.display_only"), 4, state.height - 9, 0x929AA8, false)
        if (frame.hovered && frame.mouseY >= state.height - 18) {
            val x = frame.screenMouseX.toInt()
            val y = frame.screenMouseY.toInt()
            frame.tooltip { graphics -> if (!closed) graphics.renderTooltip(font, status, x, y) }
        }
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        val state = if (closed) null else context.snapshot()
        if (state == null || state.mode != LayoutMode.USE) return ModuleInputReply()
        if (event is ModuleInput.PointerPressed && event.button == 0 && event.y >= 22 && event.y < 34 && display != null) {
            val delta = when {
                event.x >= 4 && event.x < 22 -> -1
                event.x >= state.width - 22 && event.x < state.width - 4 -> 1
                else -> 0
            }
            if (delta != 0) {
                val next = (page + delta).coerceIn(0, display!!.pages - 1)
                if (next != page) { page = next; display = null; clearControls(); context.invalidateContent() }
                return ModuleInputReply(consumed = true)
            }
        }
        if (event is ModuleInput.PointerPressed && event.button == 0 &&
            event.x >= 98 && event.x < state.width - 4 && event.y >= 4 && event.y < 20) {
            if (!waiting) refreshControls()
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerPressed && event.button == 0 &&
            event.x >= 4 && event.x < 94 && event.y >= 4 && event.y < 20 && display?.hasCosmetics == true) {
            cosmetic = !cosmetic
            display = null
            clearControls()
            context.invalidateContent()
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerPressed && event.button == 0) {
            val row = controlAt(event.x, event.y, state) ?: return ModuleInputReply()
            if (waiting) return ModuleInputReply(consumed = true)
            val authoritative = controls ?: return ModuleInputReply(consumed = true)
            if (authoritative.page != page || authoritative.cosmetic != cosmetic) return ModuleInputReply(consumed = true)
            val control = authoritative.groups.firstOrNull { it.identifier == row.identifier }?.slots?.firstOrNull { it.index == row.index }
                ?: return ModuleInputReply(consumed = true)
            if (!row.toggleAllowed || !control.toggleAllowed || row.cosmetic != control.cosmetic ||
                row.rendering != control.rendering || row.active != control.active) return ModuleInputReply(consumed = true)
            submitControls(CuriosCommands.SET_RENDERING,
                SetCuriosRendering(row.identifier, row.index, authoritative.revision, !control.rendering, page, cosmetic))
            return ModuleInputReply(consumed = true)
        }
        return ModuleInputReply()
    }

    private data class Cell(val row: CuriosDisplayRow, val left: Int, val top: Int)

    private fun cells(state: ModuleClientSnapshot): List<Cell> {
        val current = display ?: return emptyList()
        if (current.columns !in 1..8) return emptyList()
        return current.rows.mapIndexedNotNull { index, row ->
            val left = 4 + index % current.columns * 18
            val top = 36 + index / current.columns * 18
            if (left + 18 <= state.width - 4 && top + 18 <= state.height - 18) Cell(row, left, top) else null
        }
    }

    private fun controlAt(x: Double, y: Double, state: ModuleClientSnapshot): CuriosDisplayRow? =
        if (!x.isFinite() || !y.isFinite()) null else cells(state).firstOrNull {
            x >= it.left + 10 && x < it.left + 18 && y >= it.top && y < it.top + 8
        }?.row

    private fun clearControls() { controls = null; waiting = false; requestSerial++; failure = null }

    private fun refreshControls() = submitControls(CuriosCommands.READ, ReadCuriosControls(page, cosmetic))

    private fun <P : Any> submitControls(command: CommandDefinition<P, CuriosControlsSnapshot>, parameters: P) {
        val availability = context.commands.availability(command)
        if (availability is CommandAvailability.Unavailable) {
            controls = null
            failure = availability.reason
            return
        }
        val serial = ++requestSerial
        controls = null
        failure = null
        waiting = true
        val submitted = context.commands.submit(command, parameters) { result ->
            if (closed || serial != requestSerial || context.snapshot() == null) return@submit
            waiting = false
            when (result) {
                is CommandFinal.Completed -> controls = result.reply
                is CommandFinal.Rejected -> { controls = null; failure = result.reason }
            }
            context.invalidateContent()
        }
        if (submitted is CommandSubmission.LocalRejected && serial == requestSerial) {
            waiting = false
            controls = null
            failure = submitted.reason
        }
    }

    override fun close() {
        closed = true
        display = null
        controls = null
        waiting = false
        requestSerial++
    }

    companion object {
        @JvmStatic
        @JvmOverloads
        fun factory(view: CuriosClientView = NativeCuriosClientView): ClientModuleFactory =
            ClientModuleFactory { CuriosModule(it, view) }
    }
}
