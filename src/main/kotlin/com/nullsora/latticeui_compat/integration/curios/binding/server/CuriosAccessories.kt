package com.nullsora.latticeui_compat.integration.curios.binding.server

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.commands.ServerCommandContext
import com.nullsora.latticeui.api.server.inventory.ModuleSlotIdentity
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlot
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotContext
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotGroup
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosViewRequest
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosView
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import com.nullsora.latticeui_compat.integration.curios.target.CuriosInventory
import net.minecraft.server.level.ServerPlayer
import java.util.WeakHashMap

internal object CuriosAccessories {
    private data class Selection(val accessId: Long, val view: CuriosViewRequest)

    // UI state only. Values cannot keep the player, Menu, Slot or any backing Curios handler alive.
    private val selections = WeakHashMap<ServerPlayer, Selection>()

    @Synchronized
    private fun selection(player: ServerPlayer, accessId: Long): CuriosViewRequest =
        selections[player]?.takeIf { it.accessId == accessId }?.view ?: CuriosViewRequest()

    @Synchronized
    private fun select(player: ServerPlayer, accessId: Long, view: CuriosViewRequest) {
        selections[player] = Selection(accessId, view)
    }

    fun slots(context: ServerModuleSlotContext): ServerModuleSlotGroup? {
        val view = current(context.player, context.accessId) ?: return null
        return ServerModuleSlotGroup(view.structure, view.cells.map { cell ->
            val source = cell.address.takeIf { !it.cosmetic && cell.flags.active }?.let {
                CuriosCarriedLocations.address(it.identifier, it.index)
            }
            ServerModuleSlot(cell.address.key, cell.slot(context.player, context::isCurrent),
                ModuleSlotIdentity(cell.backing, cell.address.index), source)
        }, view.display.encode())
    }

    fun selectView(context: ServerCommandContext, request: SelectCuriosView): CommandFinal<Unit> {
        val binding = context.moduleInventory ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        // Qualify against the current stock, not the requested window's future generation.
        if (binding.generation != request.generation) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val view = CuriosInventory.view(context.sender, request.selection)
            ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (view.display.selected != request.selection) return CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS)
        select(context.sender, binding.accessId, view.display.selected)
        return CommandFinal.Completed(Unit)
    }

    fun setRendering(context: ServerCommandContext, request: SetCuriosRendering): CommandFinal<Unit> {
        val binding = context.moduleInventory ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (binding.generation != request.generation) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val slot = binding.slot(request.key) ?: return CommandFinal.Rejected(CommandRejection.TARGET_MISSING)
        val view = current(context.sender, binding.accessId) ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        val cell = view.cells.firstOrNull { it.address.key == request.key && it.matches(slot) }
            ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        if (!cell.flags.toggleAllowed) return CommandFinal.Rejected(CommandRejection.UNAUTHORIZED)
        if (cell.flags.rendering == request.rendering) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        cell.setRendering(context.sender, request.rendering)
        return CommandFinal.Completed(Unit)
    }

    private fun current(player: ServerPlayer, accessId: Long): CuriosInventory.NativeView? {
        val requested = selection(player, accessId)
        val view = CuriosInventory.view(player, requested) ?: return null
        if (view.display.selected != requested) select(player, accessId, view.display.selected)
        return view
    }
}
