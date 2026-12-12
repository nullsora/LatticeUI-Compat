package com.nullsora.latticeui_compat.integration.backpack.target;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackSettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Native SB menus take precedence over borrowed LatticeUI views of the same saved inventory. */
public final class NativeBackpackAccess {
    private static final Map<AbstractContainerMenu, Claim> claims = new WeakHashMap<>();

    /** Added by the constructor mixin; never borrow stock without the native side of the guard. */
    public interface TrackedMenu {}

    private NativeBackpackAccess() {}

    private record Claim(WeakReference<ServerPlayer> player, WeakReference<IBackpackWrapper> wrapper, @Nullable UUID contents) {
        private boolean addresses(UUID uuid) {
            IBackpackWrapper current = wrapper.get();
            return uuid.equals(contents) || (current != null && uuid.equals(current.getBackpack().get(ModCoreDataComponents.STORAGE_UUID)));
        }
    }

    static boolean isAvailable() {
        return TrackedMenu.class.isAssignableFrom(BackpackContainer.class)
                && TrackedMenu.class.isAssignableFrom(BackpackSettingsContainerMenu.class);
    }

    static @Nullable UUID ordinaryContents(IBackpackWrapper wrapper) {
        if (!BackpackTarget.isOrdinaryBackpack(wrapper.getBackpack()) || wrapper.getLinkedStorageEndpoint().isPresent()) {
            return null;
        }
        return wrapper.getContentsUuid().orElse(null);
    }

    public static IBackpackWrapper beforeNativeInit(Player owner, IBackpackWrapper wrapper) {
        if (!(owner instanceof ServerPlayer player) || ordinaryContents(wrapper) == null || wrapper.getBackpackContents().isEmpty()) {
            return wrapper;
        }
        // Native menus permanently bind their own Slot/UpgradeHandler in the
        // super constructor. Reconcile before that binding and before loot fill.
        if (!PersistentBackpackState.reconcile(wrapper, player.registryAccess())
                || !PersistentBackpackState.prepareRules(wrapper, wrapper.getInventoryHandler())) {
            return IBackpackWrapper.Noop.INSTANCE;
        }
        return wrapper;
    }

    public static synchronized void constructed(Player owner, AbstractContainerMenu menu, IBackpackWrapper wrapper) {
        if (owner instanceof ServerPlayer player && BackpackTarget.isOrdinaryBackpack(wrapper.getBackpack())) {
            claims.put(menu, new Claim(new WeakReference<>(player), new WeakReference<>(wrapper), ordinaryContents(wrapper)));
        }
    }

    static synchronized boolean isClaimed(ServerPlayer player, @Nullable UUID contents) {
        if (contents == null) {
            return false;
        }
        for (var entry : claims.entrySet()) {
            ServerPlayer owner = entry.getValue().player().get();
            if (owner != null && owner.server == player.server && owner.containerMenu == entry.getKey()
                    && entry.getValue().addresses(contents)) {
                return true;
            }
        }
        return false;
    }
}
