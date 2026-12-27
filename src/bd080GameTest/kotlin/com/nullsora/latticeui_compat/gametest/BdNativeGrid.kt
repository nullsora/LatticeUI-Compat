package com.nullsora.latticeui_compat.gametest

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.common.init.BDAttachments
import com.wintercogs.beyonddimensions.common.init.BDMenus
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenu
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenuTerminal
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import com.wintercogs.beyonddimensions.common.menu.PlayerCraftingGrid
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.item.ItemStack

/** Independent native observations; do not use the adapter under test to locate the grid. */
internal class BdNativeGrid(private val player: ServerPlayer) {
    fun items() = PlayerCraftingGrid.of(player).items()
    fun setPreference(returnToStorage: Boolean, keep: Boolean) =
        PlayerCraftingGrid.of(player).setPreference(returnToStorage, keep)

    fun replace() {
        player.setData(BDAttachments.CRAFTING_GRID.get(), PlayerCraftingGrid())
    }

    fun openCraft(net: DimensionsNet, terminal: ItemStack?) {
        player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
            if (terminal == null) DimensionsCraftMenu(BDMenus.Dimensions_Craft_Menu.get(), id, inventory, net.unifiedStorage)
            else DimensionsCraftMenuTerminal(id, inventory, net.unifiedStorage, terminal, null)
        }, Component.literal("BD crafting")))
    }

    fun openStorageOnly(net: DimensionsNet) {
        player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
            DimensionsNetMenu(BDMenus.Dimensions_Net_Menu.get(), id, inventory, net.unifiedStorage)
        }, Component.literal("BD storage")))
    }

    private val menu get() = player.containerMenu as DimensionsCraftMenu
    fun input(index: Int) = menu.getSlot(menu.craftSlotStartIndex + index)
    fun result() = menu.getSlot(menu.resultSlotIndex)
}
