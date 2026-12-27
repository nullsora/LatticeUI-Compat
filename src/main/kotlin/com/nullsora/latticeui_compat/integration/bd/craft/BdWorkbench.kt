package com.nullsora.latticeui_compat.integration.bd.craft

import com.mojang.logging.LogUtils
import com.nullsora.latticeui_compat.integration.bd.shared.BdVersion
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler
import net.minecraft.core.NonNullList
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeHolder

/** Only operations that do not require opening a second menu. The list is the live attachment,
 * not a snapshot: its reference and cell index identify a physical input across projections. */
interface BdWorkbench {
    fun nativeOwner(menu: AbstractContainerMenu): Boolean
    fun items(player: ServerPlayer): NonNullList<ItemStack>
    fun keep(player: ServerPlayer): Boolean
    fun returnToStorage(player: ServerPlayer): Boolean
    fun recipe(player: ServerPlayer, input: CraftingInput): RecipeHolder<CraftingRecipe>?
    fun returnStack(player: ServerPlayer, storage: IStackHandler, stack: ItemStack, networkFirst: Boolean)
}

internal val workbench: BdWorkbench by lazy {
    val name = when (checkNotNull(BdVersion.installed())) {
        BdVersion.V080 -> "com.nullsora.latticeui_compat.integration.bd.craft.v080.Workbench080"
        BdVersion.V091 -> "com.nullsora.latticeui_compat.integration.bd.craft.v091.Workbench091"
    }
    Class.forName(name).asSubclass(BdWorkbench::class.java).getConstructor().newInstance()
}

/** Ambiguous native state must not create another result slot or another close handler. */
internal fun canProject(menu: AbstractContainerMenu): Boolean = try {
    !workbench.nativeOwner(menu)
} catch (failure: Exception) {
    ownershipFailure(menu, failure)
} catch (failure: LinkageError) {
    ownershipFailure(menu, failure)
}

private fun ownershipFailure(menu: AbstractContainerMenu, failure: Throwable): Boolean {
    LogUtils.getLogger().warn("Cannot establish BD crafting ownership for ${menu.javaClass.name}; refusing projection", failure)
    return false
}
