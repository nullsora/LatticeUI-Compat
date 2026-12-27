package com.nullsora.latticeui_compat.gametest

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.menu.workbench.PlayerWorkbenches
import com.wintercogs.beyonddimensions.api.menu.workbench.StorageWorkbenchTypes
import com.wintercogs.beyonddimensions.common.init.BDAttachments
import com.wintercogs.beyonddimensions.common.init.BDMenus
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetTerminalMenu
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.item.ItemStack

/** Read by the native persistent key, independently of the production adapter. */
internal class BdNativeGrid(private val player: ServerPlayer) {
    fun items() = PlayerWorkbenches.of(player).items(ResourceLocation.parse("beyonddimensions:crafting"), 9)
    fun setPreference(returnToStorage: Boolean, keep: Boolean) =
        PlayerWorkbenches.of(player).setPreference(returnToStorage, keep)

    fun replace() {
        player.setData(BDAttachments.WORKBENCHES.get(), PlayerWorkbenches())
    }

    fun openCraft(net: DimensionsNet, terminal: ItemStack?) {
        DimensionsNetMenu.open(player, SimpleMenuProvider({ id, inventory, _ ->
            if (terminal == null) DimensionsNetMenu(BDMenus.Dimensions_Net_Menu.get(), id, inventory, net.unifiedStorage)
            else DimensionsNetTerminalMenu(id, inventory, net.unifiedStorage, terminal, null)
        }, Component.literal("BD crafting")))
        check(StorageWorkbenchTypes.CRAFTING in menu.workbenches())
        check(menu.workbenchWidget(StorageWorkbenchTypes.CRAFTING) === menu.crafting())
    }

    fun openStorageOnly(net: DimensionsNet) {
        DimensionsNetMenu.open(player, SimpleMenuProvider({ id, inventory, _ ->
            object : DimensionsNetMenu(BDMenus.Dimensions_Net_Menu.get(), id, inventory, net.unifiedStorage, emptyList()) {}
        }, Component.literal("BD storage")))
        check(menu.workbenches().isEmpty())
    }

    private val menu get() = player.containerMenu as DimensionsNetMenu
    fun input(index: Int) = menu.getSlot(menu.crafting().gridStart() + index)
    fun result() = menu.getSlot(menu.crafting().resultSlot())
}
