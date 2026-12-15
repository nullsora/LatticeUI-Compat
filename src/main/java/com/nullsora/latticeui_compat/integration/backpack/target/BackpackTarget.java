package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.LegacyBackpackDataMigration;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryHandler;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedcore.common.gui.SophisticatedMenuProvider;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IOverflowResponseUpgrade;
import net.p3pp3rf1y.sophisticatedcore.upgrades.IUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

public final class BackpackTarget {
    // The fixed SB tiers allow up to 144 base slots and 10 upgrade slots. Allow
    // configured/custom tiers within a bounded allocation before entering SB.
    private static final int MAX_ALLOCATED_SLOTS = 256;

    private BackpackTarget() {}

    public enum Position { MAIN, HOTBAR, OFFHAND, CHEST, CURIOS }

    public record Source(Position position, String identifier, int index) {
        private @Nullable String handlerName() {
            return switch (position) {
                case HOTBAR -> identifier.isEmpty() && index >= 0 && index < 9 ? PlayerInventoryProvider.MAIN_INVENTORY : null;
                case MAIN -> identifier.isEmpty() && index >= 9 && index < 36 ? PlayerInventoryProvider.MAIN_INVENTORY : null;
                case OFFHAND -> identifier.isEmpty() && index == 0 ? PlayerInventoryProvider.OFFHAND_INVENTORY : null;
                case CHEST -> identifier.isEmpty() && index == 0 ? PlayerInventoryProvider.ARMOR_INVENTORY : null;
                case CURIOS -> !identifier.isEmpty() && index >= 0 ? "curios" : null;
            };
        }
    }

    public static boolean isOrdinaryBackpack(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() == 1 && stack.getItem() instanceof BackpackItem
                && !stack.has(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT)
                && !stack.has(ModCoreDataComponents.ENDER_LINK_PENDING_CRAFT);
    }

    public static @Nullable Object storageIdentity(Player player, ItemStack stack) {
        if (!(player instanceof ServerPlayer serverPlayer) || !isOrdinaryBackpack(stack)) {
            return null;
        }
        UUID uuid = contentsUuid(stack);
        return uuid == null ? null : new InventoryIdentity(serverPlayer.server, uuid);
    }

    private static @Nullable UUID contentsUuid(ItemStack stack) {
        UUID canonical = stack.get(ModCoreDataComponents.STORAGE_UUID);
        return canonical != null ? canonical : LegacyBackpackDataMigration.getContentsUuid(stack).orElse(null);
    }

    public static boolean qualifies(Player player, Source source, ItemStack stack) {
        String handlerName = source.handlerName();
        if (handlerName == null || !isOrdinaryBackpack(stack)) {
            return false;
        }
        PlayerInventoryHandler handler = PlayerInventoryProvider.get().getPlayerInventoryHandler(handlerName).orElse(null);
        // Check the actual functional handler and reference, not a copied stack, a tag, or a UUID.
        // Curios' SB identifier enumeration is a tick-cached list for backpack discovery, not the address book.
        return handler != null && source.index() < handler.getSlotCount(player, source.identifier())
                && handler.getStackInSlot(player, source.identifier(), source.index()) == stack && boundedShape(stack);
    }

    private static boolean boundedShape(ItemStack stack) {
        BackpackItem item = (BackpackItem) stack.getItem();
        int base = item.getNumberOfSlots();
        int upgrades = item.getNumberOfUpgradeSlots();
        Integer storedBase = stack.get(ModCoreDataComponents.NUMBER_OF_INVENTORY_SLOTS);
        Integer storedUpgrades = stack.get(ModCoreDataComponents.NUMBER_OF_UPGRADE_SLOTS);
        Integer taken = stack.get(ModDataComponents.COLUMNS_TAKEN);
        base = Math.max(base, storedBase != null ? storedBase : LegacyBackpackDataMigration.getInventorySlots(stack).orElse(base));
        upgrades = Math.max(upgrades, storedUpgrades != null ? storedUpgrades : LegacyBackpackDataMigration.getUpgradeSlots(stack).orElse(upgrades));
        int columnsTaken = taken != null ? taken : LegacyBackpackDataMigration.getColumnsTaken(stack).orElse(0);
        if (base <= 0 || base > MAX_ALLOCATED_SLOTS || upgrades < 0 || upgrades > MAX_ALLOCATED_SLOTS) {
            return false;
        }
        int columns = base <= 81 ? 9 : 12;
        int rows = (base + columns - 1) / columns;
        if (columnsTaken < 0 || columnsTaken >= columns) {
            return false;
        }
        int storage = base - rows * columnsTaken;
        return storage > 0 && storage + upgrades <= MAX_ALLOCATED_SLOTS;
    }

    public static boolean prepare(Player player, Source source, ItemStack stack, BooleanSupplier isCurrent) {
        if (!(player instanceof ServerPlayer serverPlayer) || !isCurrent.getAsBoolean()
                || !NativeBackpackAccess.isAvailable() || !qualifies(player, source, stack)
                || NativeBackpackAccess.isClaimed(serverPlayer, contentsUuid(stack))) {
            return false;
        }
        IBackpackWrapper wrapper = BackpackWrapper.fromStack(stack);
        if (wrapper.getBackpack() != stack || wrapper.getLinkedStorageEndpoint().isPresent() || !isCurrent.getAsBoolean()) {
            return false;
        }
        // Rebuild a stale per-stack cache after an alias wrote the saved contents.
        // Do not tear down an up-to-date native wrapper on Ready: queued GUI
        // compact/void work and tick cooldowns live in the running wrappers.
        if (wrapper.getBackpackContents().isPresent() && !PersistentBackpackState.reconcile(wrapper, player.registryAccess())) {
            return false;
        }
        if (!isCurrent.getAsBoolean() || !qualifies(player, source, stack) || NativeBackpackAccess.isClaimed(serverPlayer, contentsUuid(stack))) {
            return false;
        }
        wrapper.fillWithLoot(player);
        if (!isCurrent.getAsBoolean() || !qualifies(player, source, stack) || NativeBackpackAccess.isClaimed(serverPlayer, contentsUuid(stack))) {
            return false;
        }
        if (!PersistentBackpackState.prepareRules(wrapper, wrapper.getInventoryHandler()) || !isCurrent.getAsBoolean()) {
            return false;
        }
        wrapper.onInit(player.level());
        return isCurrent.getAsBoolean() && qualifies(player, source, stack) && !NativeBackpackAccess.isClaimed(serverPlayer, contentsUuid(stack))
                && wrapper.getContentsUuid().isPresent() && wrapper.getInventoryHandler().getSlots() > 0;
    }

    public static @Nullable View resolve(Player player, Source source, ItemStack stack, BooleanSupplier isCurrent) {
        if (!(player instanceof ServerPlayer serverPlayer) || !qualifies(player, source, stack)
                || !NativeBackpackAccess.isAvailable() || NativeBackpackAccess.isClaimed(serverPlayer, contentsUuid(stack))
                || !stack.has(ModCoreDataComponents.STORAGE_UUID) || !isCurrent.getAsBoolean()) {
            return null;
        }
        IBackpackWrapper wrapper = BackpackWrapper.fromExistingData(stack).orElse(null);
        if (wrapper == null || wrapper.getBackpack() != stack || wrapper.getLinkedStorageEndpoint().isPresent()
                || wrapper.getBackpackContents().isEmpty()) {
            return null;
        }
        InventoryHandler handler = wrapper.getInventoryHandler();
        UUID uuid = wrapper.getContentsUuid().orElse(null);
        int rows = wrapper.getNumberOfSlotRows();
        int taken = wrapper.getColumnsTaken();
        if (uuid == null || rows <= 0 || taken < 0 || handler.getSlots() <= 0) {
            return null;
        }
        int columns = (handler.getSlots() + (long) rows * taken <= 81 ? 9 : 12) - taken;
        PersistentBackpackState.Rules rules = PersistentBackpackState.rules(wrapper, handler);
        if (rules == null || columns <= 0 || handler.getSlots() > (long) columns * rows || !qualifies(player, source, stack)
                || !PersistentBackpackState.matches(wrapper, handler, wrapper.getUpgradeHandler(), player.registryAccess())
                || !isCurrent.getAsBoolean()) {
            return null;
        }
        return new View(serverPlayer, source, stack, wrapper, handler, uuid, rows, columns, taken, rules, isCurrent);
    }

    public record Upgrade(int slot, ItemStack stack, Object identity, boolean canDisable, boolean enabled) {}

    private record InventoryIdentity(Object server, UUID uuid) {}

    private record Cell(Identity part, boolean accessible, int limit) {}

    private record InstalledUpgrade(Identity stack, boolean canDisable, boolean enabled) {}

    private record Structure(Identity backpack, Identity handler, Identity upgrades, InventoryIdentity contents,
                             int rows, int columns, int columnsTaken, PersistentBackpackState.Rules rules,
                             List<Cell> cells, List<InstalledUpgrade> installed) {}

    private record UpgradeIdentity(Identity handler, Identity stack, int slot) {}

    /** The installed stack and current handler are identities, not value-equal copies. */
    private record Identity(Object value) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Identity identity && value == identity.value;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(value);
        }
    }

    public static final class View {
        private final ServerPlayer player;
        private final Source source;
        private final ItemStack backpack;
        private final IBackpackWrapper wrapper;
        private final InventoryHandler handler;
        private final UpgradeHandler upgradeHandler;
        private final BooleanSupplier sourceCurrent;
        private final Structure structure;
        private final List<Slot> inventory;
        private final List<Upgrade> upgrades;
        private final List<Slot> upgradeSlots;

        private View(ServerPlayer player, Source source, ItemStack backpack, IBackpackWrapper wrapper, InventoryHandler handler,
                     UUID uuid, int rows, int columns, int taken, PersistentBackpackState.Rules rules, BooleanSupplier sourceCurrent) {
            this.player = player;
            this.source = source;
            this.backpack = backpack;
            this.wrapper = wrapper;
            this.handler = handler;
            this.sourceCurrent = sourceCurrent;
            this.upgradeHandler = wrapper.getUpgradeHandler();
            List<Cell> cells = new ArrayList<>(handler.getSlots());
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                cells.add(cell(slot));
            }
            List<Upgrade> upgradeStock = new ArrayList<>(upgradeHandler.getSlots());
            List<InstalledUpgrade> installed = new ArrayList<>(upgradeHandler.getSlots());
            var wrappers = upgradeHandler.getSlotWrappers();
            for (int slot = 0; slot < upgradeHandler.getSlots(); slot++) {
                ItemStack stack = upgradeHandler.getStackInSlot(slot);
                IUpgradeWrapper upgrade = wrappers.get(slot);
                boolean canDisable = upgrade != null && upgrade.canBeDisabled();
                boolean enabled = upgrade != null && upgrade.isEnabled();
                upgradeStock.add(new Upgrade(slot, stack.copy(), upgradeIdentity(slot), canDisable, enabled));
                installed.add(new InstalledUpgrade(new Identity(stack), canDisable, enabled));
            }
            upgrades = List.copyOf(upgradeStock);
            this.structure = new Structure(new Identity(backpack), new Identity(handler), new Identity(upgradeHandler),
                    new InventoryIdentity(player.server, uuid), rows, columns, taken, rules, List.copyOf(cells), List.copyOf(installed));

            List<Slot> slots = new ArrayList<>(handler.getSlots());
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                int index = slot;
                slots.add(new BackpackGuiSlot(wrapper, player, index, this::current, () -> slotCurrent(index)));
            }
            inventory = List.copyOf(slots);
            List<Slot> installationSlots = new ArrayList<>(upgradeHandler.getSlots());
            for (int slot = 0; slot < upgradeHandler.getSlots(); slot++) {
                int index = slot;
                installationSlots.add(new SlotItemHandler(upgradeHandler, index, 0, 0) {
                    @Override public ItemStack getItem() { return isActive() ? super.getItem().copy() : ItemStack.EMPTY; }
                    @Override public boolean isActive() { return canUseUpgrade(index, upgrades.get(index).identity()); }
                    @Override public void set(ItemStack stack) {}
                    @Override public void initialize(ItemStack stack) {}
                    @Override public void setChanged() {}
                    @Override public boolean mayPlace(ItemStack stack) { return false; }
                    @Override public boolean mayPickup(Player actor) { return false; }
                    @Override public ItemStack remove(int amount) { return ItemStack.EMPTY; }
                });
            }
            upgradeSlots = List.copyOf(installationSlots);
        }

        private Cell cell(int slot) {
            // Partition identity is structural. SC's isInfinite(slot) flips
            // when a template is put into an otherwise unchanged infinite cell.
            return new Cell(new Identity(handler.getInventoryPartitioner().getPartBySlot(slot)),
                    handler.isSlotAccessible(slot), handler.getSlotLimit(slot));
        }

        private boolean slotCurrent(int slot) {
            return slot < handler.getSlots() && structure.cells().get(slot).equals(cell(slot));
        }

        private boolean current() {
            if (!sourceCurrent.getAsBoolean() || !qualifies(player, source, backpack) || wrapper.getBackpack() != backpack
                    || NativeBackpackAccess.isClaimed(player, structure.contents().uuid())
                    || BackpackWrapper.fromExistingData(backpack).orElse(null) != wrapper
                    || !structure.contents().uuid().equals(backpack.get(ModCoreDataComponents.STORAGE_UUID))
                    || wrapper.getColumnsTaken() != columnsTaken()
                    || wrapper.getInventoryHandler() != handler || handler.getSlots() != inventory.size()
                    || wrapper.getUpgradeHandler() != upgradeHandler || upgradeHandler.getSlots() != upgrades.size()
                    || !structure.rules().equals(PersistentBackpackState.rules(wrapper, handler))
                    || !PersistentBackpackState.matches(wrapper, handler, upgradeHandler, player.registryAccess())) {
                return false;
            }
            var wrappers = upgradeHandler.getSlotWrappers();
            for (int index = 0; index < upgrades.size(); index++) {
                InstalledUpgrade expected = structure.installed().get(index);
                IUpgradeWrapper upgrade = wrappers.get(index);
                if (upgradeHandler.getStackInSlot(index) != expected.stack().value()
                        || (upgrade != null && upgrade.isEnabled()) != expected.enabled()
                        || (upgrade != null && upgrade.canBeDisabled()) != expected.canDisable()) {
                    return false;
                }
            }
            return sourceCurrent.getAsBoolean();
        }

        private UpgradeIdentity upgradeIdentity(int slot) {
            return new UpgradeIdentity(new Identity(upgradeHandler), new Identity(upgradeHandler.getStackInSlot(slot)), slot);
        }

        private boolean canUseUpgrade(int slot, Object expected) {
            return current() && slot >= 0 && slot < upgrades.size() && upgradeIdentity(slot).equals(expected);
        }

        public List<Slot> inventory() { return inventory; }
        public boolean suppliesMaterials(int slot) { return !handler.isInfinite(slot); }
        public List<Upgrade> upgrades() { return upgrades; }
        public List<Slot> upgradeSlots() { return upgradeSlots; }
        public int rows() { return structure.rows(); }
        public int columns() { return structure.columns(); }
        public int columnsTaken() { return structure.columnsTaken(); }
        public Object inventoryIdentity() { return structure.contents(); }
        public Object structure() { return structure; }

        public boolean setEnabled(int slot, Object expected, boolean enabled) {
            if (!canUseUpgrade(slot, expected)) {
                return false;
            }
            IUpgradeWrapper upgrade = upgradeHandler.getSlotWrappers().get(slot);
            if (upgrade == null || !upgrade.canBeDisabled() || upgrade.isEnabled() == enabled || !canUseUpgrade(slot, expected)) {
                return false;
            }
            upgrade.setEnabled(enabled);
            return true;
        }

        public boolean beforeUpgradeClick(int slot, Object expected, AbstractContainerMenu menu, ClickType type, int button,
                                          BooleanSupplier isCurrent) {
            if ((type != ClickType.PICKUP && type != ClickType.QUICK_MOVE) || (button != 0 && button != 1)
                    || menu != player.containerMenu || !canUseUpgrade(slot, expected) || !isCurrent.getAsBoolean()) {
                return true;
            }
            ItemStack held = menu.getCarried();
            if (type == ClickType.QUICK_MOVE && !held.isEmpty()) {
                return true;
            }
            ItemStack expectedHand = held.copy();
            UpgradeSlotCommand command = UpgradeSlotCommand.create(player, wrapper);
            if (command == null) {
                return true;
            }
            if (menu != player.containerMenu || held != menu.getCarried() || !ItemStack.matches(held, expectedHand)
                    || !canUseUpgrade(slot, expected)
                    || !isCurrent.getAsBoolean()) {
                return true;
            }
            // Reserve the actual hand before an upgrade callback may close the host. The
            // operation returns its remainder; neither a closed host nor a replacement
            // host supplies an additional hand or receives an old result.
            menu.setCarried(ItemStack.EMPTY);
            Component error;
            try {
                boolean shifting = type == ClickType.QUICK_MOVE;
                error = command.run(slot, held, shifting ? 0 : button, shifting,
                        () -> menu == player.containerMenu && menu.getCarried() == ItemStack.EMPTY
                                && canUseUpgrade(slot, expected) && isCurrent.getAsBoolean());
            } finally {
                ItemStack remainder = command.remainder();
                if (type == ClickType.QUICK_MOVE) {
                    // The native removal is already settled. Player-inventory callbacks
                    // cannot leave both the installed upgrade and its transferred copy.
                    if (!remainder.isEmpty()) {
                        returnToPlayer(remainder);
                    }
                } else {
                    settleHand(menu, remainder);
                }
            }
            if (menu == player.containerMenu && sourceCurrent.getAsBoolean() && error != null) {
                player.displayClientMessage(error, true);
            }
            return true;
        }

        private void settleHand(AbstractContainerMenu menu, ItemStack remainder) {
            if (sourceCurrent.getAsBoolean() && menu == player.containerMenu && menu.getCarried() == ItemStack.EMPTY) {
                menu.setCarried(remainder);
            } else if (!remainder.isEmpty()) {
                returnToPlayer(remainder);
            }
        }

        private void returnToPlayer(ItemStack stack) {
            if (player.isAlive() && !player.hasDisconnected()) {
                player.getInventory().placeItemBackInInventory(stack);
            } else {
                player.drop(stack, false);
            }
        }

        public boolean beforeStorageClick(int slot, AbstractContainerMenu menu, ClickType type, int button,
                                          BooleanSupplier isCurrent) {
            if (type != ClickType.PICKUP && type != ClickType.SWAP) {
                return false;
            }
            if (slot < 0 || slot >= inventory.size() || menu != player.containerMenu || !isCurrent.getAsBoolean()
                    || !current() || !slotCurrent(slot)) {
                return true;
            }
            boolean swap = type == ClickType.SWAP;
            if ((swap && !((button >= 0 && button < 9) || button == 40)) || (!swap && button != 0 && button != 1)) {
                return true;
            }
            if (applyGuiOverflow(slot, menu, button, swap, isCurrent)) {
                return true;
            }
            // Vanilla SWAP sends a handler's entire stack straight to the
            // hotbar/offhand. SC caps an empty destination to one normal stack
            // and refuses exchanging an oversized source for an occupied one.
            if (menu != player.containerMenu || !isCurrent.getAsBoolean() || !current() || !slotCurrent(slot)) {
                return true;
            }
            Slot target = inventory.get(slot);
            ItemStack stock = target.getItem();
            int limit = swap ? Math.min(stock.getMaxStackSize(), player.getInventory().getMaxStackSize()) : stock.getMaxStackSize();
            if (stock.getCount() <= limit) {
                return false;
            }
            ItemStack held = held(menu, swap, button);
            if (!swap) {
                // Leave same-item insertion and empty-hand pickup to the real
                // Slot. Only a mismatch would bypass native XXL refusal.
                return !held.isEmpty() && !ItemStack.isSameItemSameComponents(stock, held);
            }
            if (!held.isEmpty()) {
                return true;
            }
            ItemStack taken = target.tryRemove(limit, limit, player).orElse(ItemStack.EMPTY);
            if (!taken.isEmpty()) {
                try {
                    target.onTake(player, taken);
                } finally {
                    if (sourceCurrent.getAsBoolean() && menu == player.containerMenu && player.getInventory().getItem(button).isEmpty()) {
                        player.getInventory().setItem(button, taken);
                    } else {
                        returnToPlayer(taken);
                    }
                }
            }
            return true;
        }

        private ItemStack held(AbstractContainerMenu menu, boolean swap, int button) {
            return swap ? player.getInventory().getItem(button) : menu.getCarried();
        }

        private boolean applyGuiOverflow(int slot, AbstractContainerMenu menu, int button, boolean swap, BooleanSupplier isCurrent) {
            ItemStack held = held(menu, swap, button);
            Slot target = inventory.get(slot);
            if (held.isEmpty()) {
                return false;
            }
            ItemStack inSlot = target.getItem().copy();
            ItemStack expectedHand = held.copy();
            if (!target.mayPlace(held)) {
                return false;
            }
            if (!overflowCurrent(menu, isCurrent, slot, target, inSlot, swap, button, held, expectedHand)) {
                return true;
            }
            List<IOverflowResponseUpgrade> overflowUpgrades = upgradeHandler
                    .getWrappersThatImplementFromMainStorage(IOverflowResponseUpgrade.class);
            if (overflowUpgrades.isEmpty()) {
                return false;
            }
            boolean separateStacks = inSlot.isEmpty() || (target.mayPickup(player) && !ItemStack.isSameItem(inSlot, held)
                    && held.getCount() <= target.getMaxStackSize(held) && inSlot.getCount() <= inSlot.getMaxStackSize());
            int offered = held.getCount();
            if (!separateStacks) {
                if (!ItemStack.isSameItem(inSlot, held)) {
                    return false;
                }
                int free = Math.max(0, target.getMaxStackSize(held) - inSlot.getCount());
                offered = Math.max(0, held.getCount() - free);
            }
            if (offered == 0) {
                return false;
            }
            ItemStack remainder = held.copyWithCount(offered);
            for (IOverflowResponseUpgrade upgrade : overflowUpgrades) {
                if (!upgrade.worksInGui() || (separateStacks
                        && !(upgrade.stackMatchesFilter(held) && upgrade.hasSlotOverflowMatch(handler, held)))) {
                    continue;
                }
                if (!overflowCurrent(menu, isCurrent, slot, target, inSlot, swap, button, held, expectedHand)) {
                    return true;
                }
                // The pinned SB/SC GUI overflow hook computes excess consumption from
                // the offered stack (VoidUpgradeWrapper); never give it the live hand.
                remainder = upgrade.onSlotOverflow(remainder);
                if (remainder.isEmpty()) {
                    break;
                }
            }
            int consumed = offered - remainder.getCount();
            if (consumed <= 0) {
                return false;
            }
            if (!overflowCurrent(menu, isCurrent, slot, target, inSlot, swap, button, held, expectedHand)) {
                return true;
            }
            ItemStack rest = held.copyWithCount(held.getCount() - consumed);
            if (swap) {
                // Writing through Inventory notifies the real source-cell guards.
                player.getInventory().setItem(button, rest);
            } else {
                menu.setCarried(rest);
            }
            return rest.isEmpty();
        }

        private boolean overflowCurrent(AbstractContainerMenu menu, BooleanSupplier isCurrent, int slot, Slot target,
                                        ItemStack inSlot, boolean swap, int button, ItemStack held, ItemStack expectedHand) {
            ItemStack live = held(menu, swap, button);
            return menu == player.containerMenu && live == held && ItemStack.matches(live, expectedHand)
                    && isCurrent.getAsBoolean() && current() && slotCurrent(slot) && ItemStack.matches(inSlot, target.getItem());
        }

        public boolean sort() {
            return BackpackSort.run(wrapper, handler, this::current);
        }

        public boolean openNative(BooleanSupplier endAccess) {
            if (player.isSpectator() || !current()) {
                return false;
            }
            AbstractContainerMenu original = player.containerMenu;
            boolean fromInventory = original instanceof InventoryMenu
                    || (original instanceof BackpackContainer container && container.getBackpackContext().wasOpenFromInventory());
            BackpackContext.Item context = new BackpackContext.Item(source.handlerName(), source.identifier(), source.index(),
                    fromInventory);
            if (!endAccess.getAsBoolean() || player.containerMenu != original || !qualifies(player, source, backpack)) {
                return false;
            }
            // endAccess performs the native InventoryMenu close; openMenu closes
            // a foreign host itself. Never touch or borrow either cursor here.
            if (original == player.inventoryMenu && !original.getCarried().isEmpty()) {
                return false;
            }
            // The only path that creates a real BackpackContainer or changes the player's Menu.
            return player.openMenu(new SophisticatedMenuProvider(
                    (id, inventory, owner) -> !owner.isSpectator() && qualifies(owner, source, backpack)
                            && structure.contents().uuid().equals(backpack.get(ModCoreDataComponents.STORAGE_UUID))
                            ? new BackpackContainer(id, owner, context) : null,
                    backpack.getHoverName(), false), buffer -> context.toBuffer(buffer, player)).isPresent();
        }
    }
}
