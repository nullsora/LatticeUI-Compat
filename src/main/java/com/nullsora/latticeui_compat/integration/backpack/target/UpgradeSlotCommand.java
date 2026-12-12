package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.LegacyBackpackDataMigration;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeContainerRegistry;
import net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeSlotChangeResult;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IUpgradeItem;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeHandler;
import net.p3pp3rf1y.sophisticatedcore.upgrades.stack.StackUpgradeConversionItem;
import net.p3pp3rf1y.sophisticatedcore.util.NoopStorageWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Executes just the fixed SC upgrade-slot branch. Not an open/registered menu: no
 * sync, packet consumer, or host authority. The caller owns the real hand.
 */
final class UpgradeSlotCommand extends StorageContainerMenuBase<IBackpackWrapper> {
    private ItemStack hand = ItemStack.EMPTY;
    private BooleanSupplier authorized;
    private Component error;
    private int operatedSlot;
    private ItemStack originalStack;
    private boolean shifting;
    private boolean converting;
    private final UUID contentsUuid;

    private UpgradeSlotCommand(Player player, IBackpackWrapper wrapper) {
        super(null, -1, player, wrapper, NoopStorageWrapper.INSTANCE, -1, false);
        contentsUuid = wrapper.getContentsUuid().orElseThrow();
    }

    static @Nullable UpgradeSlotCommand create(Player player, IBackpackWrapper wrapper) {
        ItemStack backpack = wrapper.getBackpack();
        // The SC superclass invokes fillWithLoot in its constructor. Require
        // that the authorized Ready already consumed every native initializer.
        if (backpack.has(DataComponents.CONTAINER) || backpack.has(ModDataComponents.LOOT_TABLE)
                || backpack.has(ModDataComponents.TEMPLATE_NAME) || LegacyBackpackDataMigration.getLootTableName(backpack).isPresent()
                || LegacyBackpackDataMigration.getTemplateName(backpack).isPresent()) {
            return null;
        }
        return new UpgradeSlotCommand(player, wrapper);
    }

    @Nullable Component run(int index, ItemStack offered, int button, boolean shifting, BooleanSupplier authorized) {
        hand = offered.copy();
        this.authorized = authorized;
        this.shifting = shifting;
        converting = button == 1 && offered.getItem() instanceof StackUpgradeConversionItem;
        int menuIndex = getFirstUpgradeSlot() + index;
        Slot slot = getSlot(menuIndex);
        ItemStack before = slot.getItem();
        operatedSlot = index;
        originalStack = before;
        if (authorized.getAsBoolean() && (before.isEmpty() || (before.getCount() == 1 && before.getItem() instanceof IUpgradeItem<?>))) {
            if (hand.isEmpty() && !before.isEmpty()) {
                var upgrade = storageWrapper.getUpgradeHandler().getSlotWrappers().get(index);
                if (upgrade != null) {
                    // SC mayPickup inspects genuine upgrade input slots (e.g. a
                    // backpack in a crafting tab). Never add those slots or run tab UI.
                    UpgradeContainerRegistry.instantiateContainer(player, index, upgrade)
                            .ifPresent(container -> getUpgradeContainers().put(index, container));
                }
            }
            try {
                // Shift is the same checked native removal, with the destination
                // preflight in mayPickup and delivery after the actual removal.
                super.clicked(menuIndex, button, ClickType.PICKUP, player);
            } catch (StaleOperation ignored) {
                // The write guard rejected the operation before crossing the SC handler.
            }
        }
        return error;
    }

    ItemStack remainder() { return hand; }

    @Override
    protected void updateColumnsTaken(int columnsChange) {
        // SC calls this even after a failed Shift merge. Do not rebuild the
        // wrapper or apply a layout change for an upgrade still in its slot.
        if (storageWrapper.getContentsUuid().filter(contentsUuid::equals).isPresent()
                && storageWrapper.getLinkedStorageEndpoint().isEmpty()
                && storageWrapper.getUpgradeHandler().getStackInSlot(operatedSlot) != originalStack) {
            super.updateColumnsTaken(columnsChange);
        }
    }

    @Override
    protected boolean needsSlotsThatAreOccupied(ItemStack stack, int currentColumns, int newColumns) {
        return !authorized.getAsBoolean() || super.needsSlotsThatAreOccupied(stack, currentColumns, newColumns)
                || !authorized.getAsBoolean();
    }

    @Override
    protected StorageUpgradeSlot instantiateUpgradeSlot(UpgradeHandler handler, int index) {
        return new StorageUpgradeSlot(handler, index) {
            @Override public boolean mayPlace(ItemStack stack) {
                return authorized.getAsBoolean() && super.mayPlace(stack) && authorized.getAsBoolean();
            }
            @Override public boolean mayPickup(Player actor) {
                return !getItem().isEmpty() && authorized.getAsBoolean() && super.mayPickup(actor)
                        && (!shifting || canShift(getItem())) && authorized.getAsBoolean();
            }
            @Override public void set(ItemStack stack) {
                ItemStack previous = getItem();
                boolean split = previous.isEmpty() && !converting;
                if (!authorized.getAsBoolean()) {
                    if (split) {
                        restoreSplit(stack);
                    }
                    throw new StaleOperation();
                }
                try {
                    super.set(stack);
                } catch (RuntimeException failure) {
                    // A post-write SC listener can throw before clicked settles
                    // the hand. Settle according to whether the actual write ran.
                    if (getItem() == stack) {
                        if (converting && !player.getAbilities().instabuild) {
                            hand.shrink(1);
                        } else if (!converting && !previous.isEmpty()) {
                            hand = cleaned(previous, stack);
                        }
                    } else if (split) {
                        restoreSplit(stack);
                    }
                    throw failure;
                }
            }
            @Override public ItemStack remove(int amount) {
                if (!authorized.getAsBoolean()) {
                    throw new StaleOperation();
                }
                ItemStack previous = getItem();
                try {
                    return super.remove(amount);
                } catch (RuntimeException failure) {
                    if (getItem().isEmpty()) {
                        hand = cleaned(previous, previous);
                    }
                    throw failure;
                }
            }
            @Override public void setChanged() {
                // UpgradeHandler owns save, wrapper/cache refresh, and upgrade lifecycle.
                // StorageUpgradeSlot.setChanged additionally rebuilds GUI settings tabs
                // and sends packets addressed to the active native menu.
            }
        };
    }

    @Override
    protected void addUpgradeSettingsContainers(Player player) {
        // No projection of native tabs; run() borrows the selected removal rule only.
    }

    @Override
    protected boolean shouldSlotItemBeDroppedFromStorage(Slot slot) {
        return slot.getItem().getItem() instanceof BackpackItem
                && !storageWrapper.getInventoryHandler().isItemValid(0, slot.getItem());
    }

    private boolean canShift(ItemStack installed) {
        ItemStack moving = cleaned(installed, installed);
        if (!moving.isEmpty()) {
            for (int index = getInventorySlotsSize() - 1; index >= getNumberOfStorageInventorySlots(); index--) {
                Slot target = getSlot(index);
                ItemStack stack = target.getItem();
                if ((stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, moving)) && target.mayPlace(moving)
                        && target.getMaxStackSize(moving) - stack.getCount() >= moving.getCount()) {
                    return true;
                }
            }
        }
        return false;
    }

    private ItemStack cleaned(ItemStack previous, ItemStack cleaner) {
        // SC's click path lets the incoming upgrade clean the old item on swap;
        // for removal it uses the installed upgrade's own cleaner.
        if (cleaner.getItem() instanceof IUpgradeItem<?> upgrade) {
            return upgrade.getCleanedUpgradeStack(previous.copy());
        }
        return previous.copy();
    }

    private void restoreSplit(ItemStack split) {
        if (hand.isEmpty()) {
            hand = split;
        } else {
            hand.grow(split.getCount());
        }
    }

    private static final class StaleOperation extends RuntimeException {
        private StaleOperation() { super(null, null, false, false); }
    }

    @Override public ItemStack getCarried() { return hand; }
    @Override public void setCarried(ItemStack stack) { hand = stack; }
    @Override public void updateSlotChangeError(UpgradeSlotChangeResult result) { error = result.getErrorMessage().orElse(null); }
    @Override public void sendAllDataToRemote() {}
    @Override protected void removeOpenTabIfKeepOff() {}
    @Override public Optional<BlockPos> getBlockPosition() { return Optional.empty(); }
    @Override public Optional<Entity> getEntity() { return Optional.empty(); }
    @Override public void openSettings() {}
    @Override public boolean stillValid(Player player) { return false; }
    @Override protected boolean storageItemHasChanged() { return false; }
    @Override public boolean detectSettingsChangeAndReload() { return false; }
}
