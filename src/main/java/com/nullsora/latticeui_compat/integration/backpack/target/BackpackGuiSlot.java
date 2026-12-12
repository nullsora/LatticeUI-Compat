package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageInventorySlot;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Manual GUI access, not the upgrade-processing or I/O item handler. */
final class BackpackGuiSlot extends StorageInventorySlot {
    private final IStorageWrapper wrapper;
    private final Player owner;
    private final int slot;
    private final BooleanSupplier current;
    private final BooleanSupplier cellCurrent;
    private boolean setting;

    BackpackGuiSlot(IStorageWrapper wrapper, Player owner, int slot, BooleanSupplier current, BooleanSupplier cellCurrent) {
        super(false, wrapper, slot, owner);
        this.wrapper = wrapper;
        this.owner = owner;
        this.slot = slot;
        this.current = current;
        this.cellCurrent = cellCurrent;
    }

    @Override
    public boolean isActive() {
        return current.getAsBoolean() && cellCurrent.getAsBoolean() && wrapper.getInventoryHandler().isSlotAccessible(slot);
    }

    @Override
    public @NotNull ItemStack getItem() {
        return isActive() ? super.getItem() : ItemStack.EMPTY;
    }

    @Override
    public boolean mayPlace(@NotNull ItemStack stack) {
        return !stack.isEmpty() && isActive() && super.mayPlace(stack) && isActive();
    }

    @Override
    public boolean mayPickup(Player player) {
        return player == owner && isActive() && super.mayPickup(player) && isActive();
    }

    @Override
    public int getMaxStackSize(@NotNull ItemStack stack) {
        return isActive() ? super.getMaxStackSize(stack) : 0;
    }

    @Override
    public int getMaxStackSize() {
        return isActive() ? super.getMaxStackSize() : 0;
    }

    @Override
    public @NotNull ItemStack remove(int amount) {
        return amount > 0 && isActive() ? super.remove(amount) : ItemStack.EMPTY;
    }

    @Override
    public @NotNull Optional<ItemStack> tryRemove(int requested, int limit, Player player) {
        // Vanilla's empty-hand PICKUP supplies Int.MAX_VALUE and computes its
        // split from the whole Slot stack. SC computes the split from at most
        // one normal stack; the actual handler still holds the full stock.
        if (limit == Integer.MAX_VALUE) {
            ItemStack stock = getItem();
            int count = stock.getCount();
            int normal = Math.min(count, stock.getMaxStackSize());
            if (requested == count) {
                requested = normal;
            } else if (requested == (count + 1) / 2) {
                requested = normal / 2 + normal % 2;
            }
        }
        return requested > 0 ? super.tryRemove(requested, limit, player) : Optional.empty();
    }

    @Override
    public void set(@NotNull ItemStack stack) {
        if (isActive()) {
            setting = true;
            try {
                super.set(stack);
            } finally {
                setting = false;
            }
        }
    }

    @Override
    public void initialize(@NotNull ItemStack stack) {
        // LatticeUI never applies a client stock snapshot to the real inventory.
    }

    @Override
    public void setChanged() {
        if (setting ? current.getAsBoolean() : isActive()) {
            super.setChanged();
        }
    }

    @Override
    public @NotNull ItemStack safeInsert(@NotNull ItemStack stack, int maxCount) {
        if (maxCount <= 0 || stack.isEmpty() || getItem().getCount() >= getMaxStackSize(stack)) {
            return stack;
        }
        return super.safeInsert(stack, maxCount);
    }
}
