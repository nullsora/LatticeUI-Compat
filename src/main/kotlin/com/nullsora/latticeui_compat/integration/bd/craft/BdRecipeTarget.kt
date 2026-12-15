package com.nullsora.latticeui_compat.integration.bd.craft

import com.nullsora.latticeui.api.server.recipe.RecipeFillTarget
import com.nullsora.latticeui.api.server.recipe.RecipeMaterialCell
import com.nullsora.latticeui.api.server.recipe.RecipeMaterialSource
import com.nullsora.latticeui.api.server.recipe.RecipeMaterialStorage
import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeHolder

internal class BdRecipeTarget(
    player: ServerPlayer,
    private val lease: BdLease,
    override val inputs: List<RecipeMaterialCell>,
    override val returnStorageFirst: Boolean,
) : RecipeFillTarget {
    override val generation = lease.generation
    override val width = 3
    override val height = 3
    override val allowsPartialFill = true
    override val returns = player.inventory.items.indices.map { RecipeMaterialCell(Slot(player.inventory, it, 0, 0)) }
    override val returnStorage: RecipeMaterialStorage = NetworkMaterials(lease)
    override val originalMaterials = listOf(RecipeMaterialSource { returns })

    // DimensionsCraftMenu.transferRecipe takes from hotbar/main before storage. Result refill
    // deliberately has the opposite priority and does not run through recipe transfer.
    override fun materials(recipe: RecipeHolder<CraftingRecipe>) =
        originalMaterials + RecipeMaterialSource.storage(NetworkMaterials(lease, recipe.value()))
}

private class NetworkMaterials(
    private val lease: BdLease,
    private val recipe: CraftingRecipe? = null,
) : RecipeMaterialStorage {
    override val inventoryIdentity = lease.storage

    override fun candidates(): Sequence<ItemStack> = sequence {
        val needs = recipe?.ingredients?.filterNot { it.isEmpty } ?: return@sequence
        if (!lease.valid()) return@sequence
        val items = lease.storage.getBucket(ItemStackKey.ID).orElse(null) ?: return@sequence
        for (i in 0 until items.size()) {
            val key = items[i] as? ItemStackKey ?: continue
            if (needs.none { it.test(key.readOnlyStack) }) continue
            val amount = available(key.readOnlyStack)
            if (amount > 0) yield(key.copyStackWithCount(amount.toLong()))
        }
    }

    override fun available(template: ItemStack): Int {
        if (template.isEmpty || !lease.valid()) return 0
        return lease.storage.extract(ItemStackKey(template), Int.MAX_VALUE.toLong(), true, false).amount().toInt()
    }

    override fun extract(template: ItemStack, count: Int): ItemStack {
        if (template.isEmpty || count <= 0 || !lease.valid()) return ItemStack.EMPTY
        val taken = lease.storage.extract(ItemStackKey(template), count.toLong(), false, false)
        return if (taken.amount() == 0L) ItemStack.EMPTY else (taken.key() as ItemStackKey).copyStackWithCount(taken.amount())
    }

    override fun refund(stack: ItemStack): ItemStack {
        if (stack.isEmpty || !lease.valid()) return stack
        val left = lease.storage.insert(ItemStackKey(stack), stack.count.toLong(), false).amount()
        return stack.copyWithCount(left.toInt())
    }
}
