package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import net.p3pp3rf1y.sophisticatedcore.settings.SettingsHandler;
import net.p3pp3rf1y.sophisticatedcore.settings.memory.MemorySettingsCategory;
import net.p3pp3rf1y.sophisticatedcore.settings.nosort.NoSortSettingsCategory;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IUpgradeItem;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeHandler;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * SB caches ordinary wrappers by physical ItemStack even when two stacks name
 * the same saved contents. SC's UUID invalidation only refreshes one cached
 * wrapper. Fail closed if an alias saved stock or rules this wrapper did not observe.
 */
final class PersistentBackpackState {
    private static final String PARTITIONER = "partitioner"; // SC 1.5.16 InventoryHandler's saved layout tag
    private static final Map<InventoryHandler, Checked> checked = new WeakHashMap<>();
    private static final Map<SettingsHandler, CheckedRules> checkedRules = new WeakHashMap<>();

    private PersistentBackpackState() {}

    private record Checked(WeakReference<UpgradeHandler> upgrades, Tag inventory, Tag upgradeItems, Tag layout, boolean matches) {}

    // SC replaces these child tags on save, even if it mutates the owning category
    // in place. Do not use the shared settings/category compound's identity.
    record Rules(@Nullable Tag filterItems, @Nullable Tag filterStacks, @Nullable Tag ignoreNbt, @Nullable Tag noSortSlots) {
        private boolean sameNativeTags(Rules other) {
            return filterItems == other.filterItems && filterStacks == other.filterStacks
                    && ignoreNbt == other.ignoreNbt && noSortSlots == other.noSortSlots;
        }

        private Rules copy() {
            return new Rules(copyTag(filterItems), copyTag(filterStacks), copyTag(ignoreNbt), copyTag(noSortSlots));
        }

        private static @Nullable Tag copyTag(@Nullable Tag tag) {
            return tag == null ? null : tag.copy();
        }
    }

    private record StoredRules(CompoundTag memory, CompoundTag noSort) {
        private static StoredRules from(CompoundTag contents) {
            CompoundTag settings = contents.getCompound(IStorageWrapper.SETTINGS_TAG);
            return new StoredRules(settings.getCompound(MemorySettingsCategory.NAME), settings.getCompound(NoSortSettingsCategory.NAME));
        }

        private Rules tags() {
            return new Rules(memory.get("slotFilterItems"), memory.get("slotFilterStacks"), memory.get("ignoreNbt"), noSort.get("selectedSlots"));
        }
    }

    private record CheckedRules(Rules nativeTags, Rules rules) {}

    static @Nullable Rules rules(IBackpackWrapper wrapper, InventoryHandler inventory) {
        return wrapper.getBackpackContents().map(contents -> observeRules(wrapper.getSettingsHandler(), inventory, StoredRules.from(contents)))
                .orElse(null);
    }

    /**
     * Only called on authorized Ready. Load the two real categories without
     * rebuilding the upgrade wrappers (which own native tick queues/cooldowns).
     */
    static boolean prepareRules(IBackpackWrapper wrapper, InventoryHandler inventory) {
        CompoundTag contents = wrapper.getBackpackContents().orElse(null);
        if (contents == null) {
            return false;
        }
        SettingsHandler live = wrapper.getSettingsHandler();
        StoredRules saved = StoredRules.from(contents);
        if (observeRules(live, inventory, saved) == null) {
            live.getTypeCategory(MemorySettingsCategory.class).reloadFrom(saved.memory());
            live.getTypeCategory(NoSortSettingsCategory.class).reloadFrom(saved.noSort());
        }
        return observeRules(live, inventory, saved) != null;
    }

    private static synchronized @Nullable Rules observeRules(SettingsHandler live, InventoryHandler inventory, StoredRules saved) {
        Rules tags = saved.tags();
        CheckedRules previous = checkedRules.get(live);
        if (previous != null && previous.nativeTags().sameNativeTags(tags)) {
            return previous.rules();
        }
        // Use SC's own decoding and compare its effective rule data, not just
        // SettingsHandler.getNbt(), which points at the shared persisted compound.
        MemorySettingsCategory memory = live.getTypeCategory(MemorySettingsCategory.class);
        MemorySettingsCategory storedMemory = new MemorySettingsCategory(() -> inventory, saved.memory(), ignored -> {});
        NoSortSettingsCategory storedNoSort = new NoSortSettingsCategory(saved.noSort(), ignored -> {});
        if (!sameMemory(memory, storedMemory)
                || !live.getTypeCategory(NoSortSettingsCategory.class).getNoSortSlots().equals(storedNoSort.getNoSortSlots())) {
            return null;
        }
        Rules rules = tags.copy();
        checkedRules.put(live, new CheckedRules(tags, rules));
        return rules;
    }

    private static boolean sameMemory(MemorySettingsCategory live, MemorySettingsCategory stored) {
        var slots = stored.getSlotIndexes();
        if (live.ignoresNbt() != stored.ignoresNbt() || !live.getSlotIndexes().equals(slots)
                || !live.getFilterItemSlots().equals(stored.getFilterItemSlots())
                || !live.getFilterStackSlots().equals(stored.getFilterStackSlots())) {
            return false;
        }
        // Stack-filter reverse maps are keyed by a hash, not an exact stack.
        for (int slot : slots) {
            if (!ItemStack.isSameItemSameComponents(live.getSlotFilterStack(slot, false).orElse(ItemStack.EMPTY),
                    stored.getSlotFilterStack(slot, false).orElse(ItemStack.EMPTY))) {
                return false;
            }
        }
        return true;
    }

    /** Reconcile before either native or borrowed slots can initialize loot or write to this UUID. */
    static boolean reconcile(IBackpackWrapper wrapper, HolderLookup.Provider registries) {
        if (matches(wrapper, wrapper.getInventoryHandler(), wrapper.getUpgradeHandler(), registries)) {
            return true;
        }
        wrapper.onContentsNbtUpdated();
        // SB stores the column count on the physical stack, not alongside the shared upgrades.
        // SC allocates from that count and ignores saved cells outside the resulting handler.
        UpgradeHandler upgrades = wrapper.getUpgradeHandler();
        int columns = occupiedColumns(upgrades);
        if (columns != wrapper.getColumnsTaken()) {
            CompoundTag contents = wrapper.getBackpackContents().orElse(null);
            if (contents == null || !sameCells(contents.get(UpgradeHandler.UPGRADE_INVENTORY_TAG), upgrades.serializeNBT(registries))) {
                return false;
            }
            int rows = wrapper.getNumberOfSlotRows();
            int expected = wrapper.getInventoryHandler().getSlots() + (wrapper.getColumnsTaken() - columns) * rows;
            if (columns < 0 || expected <= 0) {
                return false;
            }
            wrapper.setColumnsTaken(columns, false);
            wrapper.onContentsNbtUpdated();
        }
        return matches(wrapper, wrapper.getInventoryHandler(), wrapper.getUpgradeHandler(), registries);
    }

    private static int occupiedColumns(UpgradeHandler upgrades) {
        int columns = 0;
        for (int i = 0; i < upgrades.getSlots(); i++) {
            if (upgrades.getStackInSlot(i).getItem() instanceof IUpgradeItem<?> upgrade) {
                columns += upgrade.getInventoryColumnsTaken();
            }
        }
        return columns;
    }

    static synchronized boolean matches(IBackpackWrapper wrapper, InventoryHandler inventory, UpgradeHandler upgrades,
                                        HolderLookup.Provider registries) {
        CompoundTag contents = wrapper.getBackpackContents().orElse(null);
        if (contents == null || wrapper.getColumnsTaken() != occupiedColumns(upgrades)) {
            return false;
        }
        Tag savedInventory = contents.get(InventoryHandler.INVENTORY_TAG);
        Tag savedUpgrades = contents.get(UpgradeHandler.UPGRADE_INVENTORY_TAG);
        Tag savedLayout = contents.get(PARTITIONER);
        Checked previous = checked.get(inventory);
        if (previous != null && previous.upgrades().get() == upgrades && previous.inventory() == savedInventory
                && previous.upgradeItems() == savedUpgrades && previous.layout() == savedLayout) {
            return previous.matches();
        }

        boolean matches = sameCells(savedInventory, inventory.serializeNBT(registries))
                && sameCells(savedUpgrades, upgrades.serializeNBT(registries))
                && (savedLayout == null || savedLayout.equals(inventory.getInventoryPartitioner().serializeNBT()));
        checked.put(inventory, new Checked(new WeakReference<>(upgrades), savedInventory, savedUpgrades, savedLayout, matches));
        return matches;
    }

    private static boolean sameCells(Tag saved, CompoundTag actual) {
        ListTag items = actual.getList("Items", Tag.TAG_COMPOUND);
        if (saved == null) {
            return items.isEmpty();
        }
        // A column change that moves no items leaves SC's saved Size stale.
        // Check the live upgrade columns and every saved cell, including the tail.
        if (!(saved instanceof CompoundTag tag)) {
            return false;
        }
        ListTag stored = tag.getList("Items", Tag.TAG_COMPOUND);
        if (items.equals(stored)) {
            return true;
        }
        if (items.size() != stored.size()) {
            return false;
        }
        // InventoryHandler's cached serialization uses insertion order; after a
        // reload it can emit equal cells in a different order. No stack copies.
        Map<Integer, CompoundTag> bySlot = new HashMap<>();
        for (int i = 0; i < stored.size(); i++) {
            CompoundTag cell = stored.getCompound(i);
            bySlot.put(cell.getInt("Slot"), cell);
        }
        for (int i = 0; i < items.size(); i++) {
            CompoundTag cell = items.getCompound(i);
            if (!cell.equals(bySlot.remove(cell.getInt("Slot")))) {
                return false;
            }
        }
        return bySlot.isEmpty();
    }
}
