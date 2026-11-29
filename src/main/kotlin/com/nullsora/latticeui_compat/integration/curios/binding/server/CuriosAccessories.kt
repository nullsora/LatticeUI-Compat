package com.nullsora.latticeui_compat.integration.curios.binding.server

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.commands.ServerCommandContext
import com.nullsora.latticeui.api.server.inventory.ModuleSlotIdentity
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlot
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotContext
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotGroup
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPageRequest
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import com.nullsora.latticeui_compat.integration.curios.target.CuriosInventory
import net.minecraft.server.level.ServerPlayer
import java.util.WeakHashMap

internal object CuriosAccessories {
    private data class Selection(val accessId: Long, val page: CuriosPageRequest)

    // UI state only. Values cannot keep the player, Menu, Slot or any backing Curios handler alive.
    private val selections = WeakHashMap<ServerPlayer, Selection>()

    @Synchronized
    private fun selection(player: ServerPlayer, accessId: Long): CuriosPageRequest =
        selections[player]?.takeIf { it.accessId == accessId }?.page ?: CuriosPageRequest()

    @Synchronized
    private fun select(player: ServerPlayer, accessId: Long, page: CuriosPageRequest) {
        selections[player] = Selection(accessId, page)
    }

    fun slots(context: ServerModuleSlotContext): ServerModuleSlotGroup? {
        val page = current(context.player, context.accessId) ?: return null
        return ServerModuleSlotGroup(page.structure, page.cells.map { cell ->
            ServerModuleSlot(cell.address.key, cell.slot(context.player, context::isCurrent),
                ModuleSlotIdentity(cell.backing, cell.address.index))
        }, page.display.encode())
    }

    fun selectPage(context: ServerCommandContext, request: SelectCuriosPage): CommandFinal<Unit> {
        val binding = context.moduleInventory ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (binding.generation != request.generation) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val page = CuriosInventory.page(context.sender, request.selection)
            ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (page.display.selected != request.selection) return CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS)
        select(context.sender, binding.accessId, page.display.selected)
        return CommandFinal.Completed(Unit)
    }

    fun setRendering(context: ServerCommandContext, request: SetCuriosRendering): CommandFinal<Unit> {
        val binding = context.moduleInventory ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (binding.generation != request.generation) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val slot = binding.slot(request.key) ?: return CommandFinal.Rejected(CommandRejection.TARGET_MISSING)
        val page = current(context.sender, binding.accessId) ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        val cell = page.cells.firstOrNull { it.address.key == request.key && it.matches(slot) }
            ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        if (!cell.flags.toggleAllowed) return CommandFinal.Rejected(CommandRejection.UNAUTHORIZED)
        if (cell.flags.rendering == request.rendering) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        cell.setRendering(context.sender, request.rendering)
        return CommandFinal.Completed(Unit)
    }

    private fun current(player: ServerPlayer, accessId: Long): CuriosInventory.NativePage? {
        val requested = selection(player, accessId)
        val page = CuriosInventory.page(player, requested) ?: return null
        if (page.display.selected != requested) select(player, accessId, page.display.selected)
        return page
    }
}
