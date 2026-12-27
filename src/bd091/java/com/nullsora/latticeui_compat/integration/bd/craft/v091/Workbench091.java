package com.nullsora.latticeui_compat.integration.bd.craft.v091;

import com.nullsora.latticeui_compat.integration.bd.craft.BdWorkbench;
import com.wintercogs.beyonddimensions.api.menu.workbench.PlayerWorkbenches;
import com.wintercogs.beyonddimensions.api.menu.workbench.StorageWorkbenchTypes;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.common.menu.BDBaseMenu;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.wintercogs.beyonddimensions.common.menu.widget.CraftingWidget;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

public final class Workbench091 implements BdWorkbench {
    @Override public boolean nativeOwner(AbstractContainerMenu menu) {
        if (!(menu instanceof BDBaseMenu base)) return false;
        // BDBaseMenu.removed visits every attached widget, even when a different page is visible.
        var widget = base.widget(CraftingWidget.class);
        if (menu instanceof DimensionsNetMenu net) {
            var key = StorageWorkbenchTypes.CRAFTING;
            // crafting() throws for a legitimate storage-only menu. Consult the mount first.
            if (net.workbenches().contains(key)) {
                if (widget == null || net.workbenchWidget(key) != widget || net.crafting() != widget) {
                    throw new IllegalStateException("BD crafting workbench and mounted widget disagree");
                }
            } else if (net.workbenchWidget(key) != null) {
                throw new IllegalStateException("BD crafting widget has no workbench entry");
            }
        }
        return widget != null;
    }

    @Override public NonNullList<ItemStack> items(ServerPlayer player) {
        return PlayerWorkbenches.of(player).items(StorageWorkbenchTypes.CRAFTING, 9);
    }

    @Override public boolean keep(ServerPlayer player) {
        return PlayerWorkbenches.of(player).keep();
    }

    @Override public boolean returnToStorage(ServerPlayer player) {
        return PlayerWorkbenches.of(player).returnToStorage();
    }

    @Override public RecipeHolder<CraftingRecipe> recipe(ServerPlayer player, CraftingInput input) {
        return CraftingWidget.getRecipe(player, input, player.level()).orElse(null);
    }

    @Override public void returnStack(ServerPlayer player, IStackHandler storage, ItemStack stack, boolean networkFirst) {
        CraftingWidget.returnStack(player, storage, stack, networkFirst);
    }
}
