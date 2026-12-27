package com.nullsora.latticeui_compat.integration.bd.craft

import com.nullsora.latticeui.api.server.recipe.ServerRecipeMaterials
import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.CraftingContainer
import net.minecraft.world.inventory.ResultContainer
import net.minecraft.world.inventory.ResultSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeType
import net.neoforged.neoforge.common.CommonHooks

/** BD's AutoRefillResultSlot requires its own native menu/widget. Keep the native ResultSlot
 * accounting, but bind recipe lookup, payment and remainders to this authorized view instead. */
internal class BdResultSlot(
    private val owner: ServerPlayer,
    private val inputs: CraftingContainer,
    private val lease: BdLease,
    private val result: ResultContainer = ResultContainer(),
) : ResultSlot(owner, inputs, result, 0, 0, 0) {
    private var taking = false

    override fun mayPickup(player: Player) = !taking && inputs.stillValid(player)

    // The host can retain this wrapper across multiple input changes and recipe reloads.
    // Do not use BD's slotChangedCraftingGrid: it would send a native slot packet to the host.
    override fun getItem(): ItemStack {
        if (taking) return super.getItem()
        if (!inputs.stillValid(owner)) return ItemStack.EMPTY
        val level = owner.level()
        val input = inputs.asCraftInput()
        val recipe = if (input.isEmpty) null else workbench.recipe(owner, input)
        val output = if (recipe != null && result.setRecipeUsed(level, owner, recipe)) {
            recipe.value().assemble(input, level.registryAccess()).takeIf { it.isItemEnabled(level.enabledFeatures()) }
        } else null
        result.setItem(0, output ?: ItemStack.EMPTY)
        return super.getItem()
    }

    override fun remove(amount: Int): ItemStack {
        if (!mayPickup(owner)) return ItemStack.EMPTY
        val removed = super.remove(amount)
        // Slot.tryRemove checks the empty cell before onTake; don't repopulate it mid-take.
        taking = !removed.isEmpty
        return removed
    }

    override fun onTake(player: Player, stack: ItemStack) {
        taking = true // SWAP bypasses remove and uses ResultSlot.onSwapCraft.
        try {
            BdCrafting.settle(owner) {
                val recipe = result.recipeUsed?.value() as? CraftingRecipe
                checkTakeAchievements(stack) // Also awards the recorded recipe and clears it.
                val positioned = inputs.asPositionedCraftInput()
                val input = positioned.input()
                // NeoForge's ThreadLocal is empty outside a craft despite its package defaults.
                val previous: Player? = CommonHooks.getCraftingPlayer()
                CommonHooks.setCraftingPlayer(owner)
                val remaining = try {
                    if (recipe != null && recipe.matches(input, owner.level())) recipe.getRemainingItems(input)
                    else owner.level().recipeManager.getRemainingItemsFor(RecipeType.CRAFTING, input, owner.level())
                } finally {
                    CommonHooks.setCraftingPlayer(previous)
                }
                for (y in 0 until input.height()) for (x in 0 until input.width()) {
                    val cell = positioned.left() + x + (positioned.top() + y) * inputs.width
                    val sample = inputs.getItem(cell)
                    if (!sample.isEmpty && (sample.count > 1 || !refill(sample))) inputs.removeItem(cell, 1)
                    val remainder = remaining[x + y * input.width()]
                    if (!remainder.isEmpty) returnRemainder(cell, remainder.copyWithCount(1))
                }
            }
        } finally {
            taking = false
        }
    }

    /** Only the last sample is preserved. Unlike explicit fill, BD pays network first,
     * then inventory 0..35, then any additional sources authorized for this exact click. */
    private fun refill(sample: ItemStack): Boolean {
        if (!inputs.stillValid(owner)) return false
        if (lease.storage.extract(ItemStackKey(sample), 1L, false, false).amount() == 1L) return true
        if (!inputs.stillValid(owner)) return false
        val inventory = owner.inventory
        for (i in inventory.items.indices) {
            if (ItemStack.isSameItemSameComponents(inventory.getItem(i), sample)) {
                return !inventory.removeItem(i, 1).isEmpty
            }
        }
        return !ServerRecipeMaterials.takeOne(owner, sample).isEmpty
    }

    private fun returnRemainder(cell: Int, stack: ItemStack) {
        if (inputs.getItem(cell).isEmpty) {
            inputs.setItem(cell, stack)
            return
        }
        if (inputs.stillValid(owner) && lease.storage.insert(ItemStackKey(stack), 1L, false).amount() == 0L) return
        if (owner.isAlive && !owner.hasDisconnected()) owner.inventory.add(stack)
        if (!stack.isEmpty) owner.drop(stack, false)
    }
}
