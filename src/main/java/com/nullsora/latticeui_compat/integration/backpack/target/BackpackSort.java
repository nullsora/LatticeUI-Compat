package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import net.p3pp3rf1y.sophisticatedcore.inventory.ItemStackKey;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** One native SC sort, with its real backing save and notifications after the permutation. */
public final class BackpackSort {
    private static final ThreadLocal<Batch> active = new ThreadLocal<>();

    /** Indicates the fixed SC save/notification points were woven. */
    public interface BatchingInventory {}

    public interface BatchingTracker {
        Runnable latticeuiCompat$bufferTracking(List<Runnable> events);
    }

    private BackpackSort() {}

    private record Batch(InventoryHandler inventory, Map<Integer, ItemStack> original, Set<Integer> notifications) {}

    static boolean run(IBackpackWrapper wrapper, InventoryHandler inventory, BooleanSupplier current) {
        if (!(inventory instanceof BatchingInventory) || active.get() != null || !current.getAsBoolean()
                || !(inventory.getSlotTracker() instanceof BatchingTracker tracker)) {
            return false;
        }
        Batch batch = new Batch(inventory, new LinkedHashMap<>(), new LinkedHashSet<>());
        List<Runnable> tracking = new ArrayList<>();
        Runnable restoreTracking = tracker.latticeuiCompat$bufferTracking(tracking);
        active.set(batch);
        boolean commit = false;
        try {
            wrapper.sort();
            commit = current.getAsBoolean() && conservesStock(batch);
        } finally {
            try {
                if (!commit) {
                    batch.original().forEach(inventory::setSlotStack);
                }
            } finally {
                active.remove();
                restoreTracking.run();
            }
        }
        if (!commit) {
            return false;
        }
        if (!batch.notifications().isEmpty()) {
            // SC has updated every real slot and its cached NBT. Persist once,
            // then run external listeners on the fully committed inventory.
            inventory.saveInventory();
        }
        // Tracking callbacks may revoke access and withdraw items. They must see the
        // committed indices and run outside the write journal, including on reentry.
        tracking.forEach(Runnable::run);
        for (int slot : batch.notifications()) {
            if (!current.getAsBoolean()) {
                break;
            }
            inventory.triggerOnChangeListeners(slot);
        }
        return true;
    }

    private static boolean conservesStock(Batch batch) {
        // Do not commit an upstream permutation which overflows SC's int
        // aggregation or drops stock in a restricted inventory part.
        Map<ItemStackKey, Long> delta = new HashMap<>();
        batch.original().forEach((slot, before) -> {
            if (!before.isEmpty()) {
                delta.merge(ItemStackKey.of(before), (long) before.getCount(), Long::sum);
            }
            ItemStack after = batch.inventory().getSlotStack(slot);
            if (!after.isEmpty()) {
                delta.merge(ItemStackKey.of(after), -(long) after.getCount(), Long::sum);
            }
        });
        return delta.values().stream().allMatch(count -> count == 0L);
    }

    public static void beforeSortWrite(InventoryHandler inventory, int slot) {
        Batch batch = active.get();
        if (batch != null && batch.inventory() == inventory) {
            // Fixed SC's sorter replaces slot stacks with fresh stacks; it
            // does not grow or shrink these originals in place.
            batch.original().putIfAbsent(slot, inventory.getSlotStack(slot));
        }
    }

    public static boolean deferSave(InventoryHandler inventory) {
        Batch batch = active.get();
        return batch != null && batch.inventory() == inventory;
    }

    public static boolean deferNotification(InventoryHandler inventory, int slot) {
        Batch batch = active.get();
        if (batch == null || batch.inventory() != inventory) {
            return false;
        }
        batch.notifications().add(slot);
        return true;
    }
}
