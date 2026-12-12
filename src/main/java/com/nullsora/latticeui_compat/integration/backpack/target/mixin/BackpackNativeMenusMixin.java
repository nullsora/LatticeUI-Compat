package com.nullsora.latticeui_compat.integration.backpack.target.mixin;

import com.nullsora.latticeui_compat.integration.backpack.target.NativeBackpackAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackSettingsContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Register only for the fixed SB/SC pair; both native constructors take the same context. */
@Mixin(value = {BackpackContainer.class, BackpackSettingsContainerMenu.class}, remap = false)
abstract class BackpackNativeMenusMixin implements NativeBackpackAccess.TrackedMenu {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/p3pp3rf1y/sophisticatedbackpacks/common/gui/BackpackContext;getBackpackWrapper(Lnet/minecraft/world/entity/player/Player;)Lnet/p3pp3rf1y/sophisticatedbackpacks/backpack/wrapper/IBackpackWrapper;"), require = 1)
    private static IBackpackWrapper latticeuiCompat$reconcileNativeWrapper(BackpackContext context, Player player) {
        return NativeBackpackAccess.beforeNativeInit(player, context.getBackpackWrapper(player));
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void latticeuiCompat$trackNativeMenu(int id, Player player, BackpackContext context, CallbackInfo callback) {
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        IBackpackWrapper wrapper = menu instanceof BackpackContainer backpack ? backpack.getStorageWrapper()
                : ((BackpackSettingsContainerMenu) menu).getStorageWrapper();
        NativeBackpackAccess.constructed(player, menu, wrapper);
    }
}
