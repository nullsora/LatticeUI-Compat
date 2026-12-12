package com.nullsora.latticeui_compat.integration.backpack.target.mixin;

import com.nullsora.latticeui_compat.integration.backpack.target.BackpackSort;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandlerSlotTracker;
import net.p3pp3rf1y.sophisticatedcore.inventory.ItemStackKey;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Keep SC's indices live during a sort, but publish their events only after the permutation commits. */
@Mixin(value = InventoryHandlerSlotTracker.class, remap = false)
abstract class BackpackSortTrackerMixin implements BackpackSort.BatchingTracker {
    @Shadow private Consumer<ItemStackKey> onAddStackKey;
    @Shadow private Consumer<ItemStackKey> onRemoveStackKey;
    @Shadow private Runnable onAddFirstEmptySlot;
    @Shadow private Runnable onRemoveLastEmptySlot;
    @Shadow @Final private Set<Integer> emptySlots;

    @Override
    public Runnable latticeuiCompat$bufferTracking(List<Runnable> events) {
        Consumer<ItemStackKey> added = onAddStackKey;
        Consumer<ItemStackKey> removed = onRemoveStackKey;
        Runnable firstEmpty = onAddFirstEmptySlot;
        Runnable lastEmpty = onRemoveLastEmptySlot;
        InventoryHandlerSlotTracker tracker = (InventoryHandlerSlotTracker) (Object) this;
        Set<ItemStackKey> committed = new HashSet<>();
        // A save or a preceding callback may have already published a newer change.
        // Preserve native event order only for keys still in their committed state.
        Predicate<ItemStackKey> unchanged = key -> committed.contains(key) ==
                (tracker.getFullStacks().contains(key) || tracker.getPartialStacks().contains(key));
        onAddStackKey = key -> events.add(() -> {
            if (onAddStackKey == added && unchanged.test(key)) added.accept(key);
        });
        onRemoveStackKey = key -> events.add(() -> {
            if (onRemoveStackKey == removed && unchanged.test(key)) removed.accept(key);
        });
        boolean wasFull = emptySlots.isEmpty();
        onAddFirstEmptySlot = () -> {};
        onRemoveLastEmptySlot = () -> {};
        return () -> {
            onAddStackKey = added;
            onRemoveStackKey = removed;
            onAddFirstEmptySlot = firstEmpty;
            onRemoveLastEmptySlot = lastEmpty;
            committed.addAll(tracker.getFullStacks());
            committed.addAll(tracker.getPartialStacks());
            if (wasFull != emptySlots.isEmpty()) {
                events.add(() -> {
                    if (wasFull && !emptySlots.isEmpty() && onAddFirstEmptySlot == firstEmpty) firstEmpty.run();
                    if (!wasFull && emptySlots.isEmpty() && onRemoveLastEmptySlot == lastEmpty) lastEmpty.run();
                });
            }
        };
    }
}
