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
    private val closingDuringTake = mutableMapOf<ServerPlayer, BdLease?>()

    fun slots(context: ServerModuleSlotContext): ServerModuleSlotGroup {
        val player = context.player
        if (!context.isCurrent()) return unavailable
        val lease = BdAccess.crafting(player, context.accessId) ?: return unavailable
        val grid = lease.grid ?: return unavailable
        val inputs = SharedGrid(context, lease)
        val slots = buildList {
            for (i in grid.indices) {
                val input = object : Slot(inputs, i, 0, 0) {
                    override fun mayPlace(stack: ItemStack) = inputs.stillValid(player)
                    override fun mayPickup(player: Player) = inputs.stillValid(player)
                }
                add(ServerModuleSlot("in$i", input, ModuleSlotIdentity(grid, i)))
            }
            add(ServerModuleSlot("out", BdResultSlot(player, inputs, lease), ModuleSlotIdentity(grid, grid.size)))
        }
        return ServerModuleSlotGroup(lease.generation, slots)
    }

    fun resolve(context: ServerCommandContext): RecipeFillTarget? {
        val module = context.moduleInventory ?: return null
        if (context.menu !== context.sender.containerMenu) return null
        val lease = BdAccess.crafting(context.sender, module.accessId) ?: return null
        val grid = lease.grid ?: return null
        val inputs = List(grid.size) { i ->
            val slot = module.slot("in$i") ?: return null
            if ((slot.container as? SharedGrid)?.lease !== lease || slot.containerSlot != i) return null
            RecipeMaterialCell(slot, grid, i)
        }
        return BdRecipeTarget(context.sender, lease, inputs, workbench.returnToStorage(context.sender))
    }

    fun close(player: ServerPlayer, lease: BdLease) {
        // On disconnect the attachment was already saved. Returning it now would duplicate it.
        if (player.hasDisconnected() || !player.isAlive || player.isRemoved ||
            !lease.ownsGrid(player) || workbench.keep(player)) return
        if (player in closingDuringTake) {
            closingDuringTake[player] = lease
            return
        }
        returnGrid(player, lease, lease::authorized)
    }

    internal fun settle(player: ServerPlayer, take: () -> Unit) {
        check(player !in closingDuringTake)
        closingDuringTake[player] = null
        try {
            take()
        } finally {
            // A retired lease no longer authorizes a network return.
            closingDuringTake.remove(player)?.let { close(player, it) }
        }
    }

    fun clear(player: ServerPlayer, lease: BdLease) = returnGrid(player, lease, lease::valid)

    private fun returnGrid(player: ServerPlayer, lease: BdLease, authorized: () -> Boolean) {
        val grid = lease.grid ?: return
        val refused by lazy { UnifiedStorage.getEmpty() }
        val networkFirst = workbench.returnToStorage(player)
        for (i in grid.indices) {
            if (grid[i].isEmpty) continue
            if (player.hasDisconnected() || player.isRemoved || !player.isAlive || !lease.ownsGrid(player)) return
            val destination = lease.storage.takeIf { authorized() }
            // Detach before any network listener, inventory write or drop callback can re-enter close.
            val stack = ContainerHelper.takeItem(grid, i)
            if (!stack.isEmpty) workbench.returnStack(player, destination ?: refused, stack, destination != null && networkFirst)
        }
    }
}

/** The actual BD attachment, without TransientCraftingContainer's slotsChanged callback into
 * an unrelated host (notably the player's separate 2x2 crafting inventory). */
private class SharedGrid(
    private val context: ServerModuleSlotContext,
    val lease: BdLease,
) : CraftingContainer {
    private val cells = checkNotNull(lease.grid)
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
    override fun stillValid(player: Player) = player === context.player && context.isCurrent() && lease.valid()
    override fun fillStackedContents(contents: StackedContents) = cells.forEach(contents::accountSimpleStack)
}
