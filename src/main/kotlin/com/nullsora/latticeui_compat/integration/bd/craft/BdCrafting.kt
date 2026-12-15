package com.nullsora.latticeui_compat.integration.bd.craft

import com.nullsora.latticeui.api.server.commands.ServerCommandContext
import com.nullsora.latticeui.api.server.inventory.ModuleSlotIdentity
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlot
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotContext
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlotGroup
import com.nullsora.latticeui.api.server.recipe.RecipeFillTarget
import com.nullsora.latticeui.api.server.recipe.RecipeMaterialCell
import com.nullsora.latticeui_compat.integration.bd.server.BdAccess
import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage
import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenu
import com.wintercogs.beyonddimensions.common.menu.PlayerCraftingGrid
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.ContainerHelper
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.player.StackedContents
import net.minecraft.world.inventory.CraftingContainer
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

internal object BdCrafting {
    private val unavailable = ServerModuleSlotGroup(Unit, emptyList())
    // Server thread only. A crafting event may close its host before the output is paid for.
    private val closingDuringTake = mutableMapOf<ServerPlayer, Boolean>()

    fun slots(context: ServerModuleSlotContext): ServerModuleSlotGroup {
        val player = context.player
        // A native BD terminal already owns both the output and the close policy for this attachment.
        if (!context.isCurrent() || player.containerMenu is DimensionsCraftMenu) return unavailable
        val lease = BdAccess.crafting(player, context.accessId)?.takeIf { it.valid() } ?: return unavailable
        val grid = PlayerCraftingGrid.of(player)
        val inputs = SharedGrid(grid, player, lease)
        val slots = buildList {
            for (i in grid.items().indices) {
                val input = object : Slot(inputs, i, 0, 0) {
                    override fun mayPlace(stack: ItemStack) = inputs.stillValid(player)
                    override fun mayPickup(player: Player) = inputs.stillValid(player)
                }
                add(ServerModuleSlot("in$i", input, ModuleSlotIdentity(grid, i)))
            }
            add(ServerModuleSlot("out", BdResultSlot(player, inputs, lease), ModuleSlotIdentity(grid, PlayerCraftingGrid.SIZE)))
        }
        return ServerModuleSlotGroup(lease.generation, slots)
    }

    fun resolve(context: ServerCommandContext): RecipeFillTarget? {
        val module = context.moduleInventory ?: return null
        if (context.menu is DimensionsCraftMenu || context.menu !== context.sender.containerMenu) return null
        val lease = BdAccess.crafting(context.sender, module.accessId)?.takeIf { it.valid() } ?: return null
        val grid = PlayerCraftingGrid.of(context.sender)
        val inputs = List(PlayerCraftingGrid.SIZE) { i ->
            val slot = module.slot("in$i") ?: return null
            RecipeMaterialCell(slot, grid, i)
        }
        return BdRecipeTarget(context.sender, lease, inputs, grid.returnToStorage())
    }

    fun close(player: ServerPlayer, storage: AbstractUnorderedStackHandler?, authorized: () -> Boolean = { true }) {
        // On disconnect the attachment was already saved. Returning it now would duplicate it.
        if (player.hasDisconnected() || PlayerCraftingGrid.of(player).keep()) return
        if (closingDuringTake.replace(player, true) != null) return
        returnGrid(player, storage, authorized)
    }

    internal fun settle(player: ServerPlayer, take: () -> Unit) {
        check(closingDuringTake.putIfAbsent(player, false) == null)
        try {
            take()
        } finally {
            // A retired lease no longer authorizes a network return.
            if (closingDuringTake.remove(player) == true) close(player, null)
        }
    }

    fun clear(player: ServerPlayer, storage: AbstractUnorderedStackHandler, authorized: () -> Boolean = { true }) =
        returnGrid(player, storage, authorized)

    private fun returnGrid(player: ServerPlayer, storage: AbstractUnorderedStackHandler?, authorized: () -> Boolean) {
        val grid = PlayerCraftingGrid.of(player)
        val refused by lazy { UnifiedStorage.getEmpty() }
        val networkFirst = grid.returnToStorage()
        for (i in grid.items().indices) {
            if (grid.items()[i].isEmpty) continue
            val destination = storage?.takeIf { authorized() }
            // Detach before any network listener, inventory write or drop callback can re-enter close.
            val stack = ContainerHelper.takeItem(grid.items(), i)
            if (!stack.isEmpty) DimensionsCraftMenu.returnStack(player, destination ?: refused, stack, destination != null && networkFirst)
        }
    }
}

/** The actual BD attachment, without TransientCraftingContainer's slotsChanged callback into
 * an unrelated host (notably the player's separate 2x2 crafting inventory). */
private class SharedGrid(
    private val grid: PlayerCraftingGrid,
    private val owner: ServerPlayer,
    private val lease: BdLease,
) : CraftingContainer {
    private val cells = grid.items()
    override fun getWidth() = 3
    override fun getHeight() = 3
    override fun getContainerSize() = cells.size
    override fun isEmpty() = cells.all { it.isEmpty }
    override fun getItem(slot: Int): ItemStack = cells[slot]
    override fun getItems() = cells.toList()
    override fun removeItem(slot: Int, amount: Int): ItemStack = ContainerHelper.removeItem(cells, slot, amount)
    override fun removeItemNoUpdate(slot: Int): ItemStack = ContainerHelper.takeItem(cells, slot)
    override fun setItem(slot: Int, stack: ItemStack) { cells[slot] = stack }
    override fun clearContent() = cells.clear()
    override fun setChanged() = Unit
    override fun stillValid(player: Player) = player === owner && lease.valid() && PlayerCraftingGrid.of(owner) === grid
    override fun fillStackedContents(contents: StackedContents) = cells.forEach(contents::accountSimpleStack)
}
