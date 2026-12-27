package com.nullsora.latticeui_compat.integration.bd.craft.v080;

import com.nullsora.latticeui_compat.integration.bd.craft.BdWorkbench;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenu;
import com.wintercogs.beyonddimensions.common.menu.PlayerCraftingGrid;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

public final class Workbench080 implements BdWorkbench {
    @Override public boolean nativeOwner(AbstractContainerMenu menu) {
        return menu instanceof DimensionsCraftMenu;
    }

    @Override public NonNullList<ItemStack> items(ServerPlayer player) {
        return PlayerCraftingGrid.of(player).items();
    }

    @Override public boolean keep(ServerPlayer player) {
        return PlayerCraftingGrid.of(player).keep();
    }

    @Override public boolean returnToStorage(ServerPlayer player) {
        return PlayerCraftingGrid.of(player).returnToStorage();
    }

    @Override public RecipeHolder<CraftingRecipe> recipe(ServerPlayer player, CraftingInput input) {
        return DimensionsCraftMenu.getRecipe(player, input, player.level()).orElse(null);
    }

    @Override public void returnStack(ServerPlayer player, IStackHandler storage, ItemStack stack, boolean networkFirst) {
        DimensionsCraftMenu.returnStack(player, storage, stack, networkFirst);
    }
}
