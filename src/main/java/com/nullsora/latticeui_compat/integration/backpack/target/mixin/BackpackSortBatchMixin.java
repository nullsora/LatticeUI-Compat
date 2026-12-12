package com.nullsora.latticeui_compat.integration.backpack.target.mixin;

import com.nullsora.latticeui_compat.integration.backpack.target.BackpackSort;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fixed SC sort calls setSlotStack; ordinary and native-menu mutations are unaffected. */
@Mixin(value = InventoryHandler.class, remap = false)
abstract class BackpackSortBatchMixin implements BackpackSort.BatchingInventory {
    @Inject(method = "setSlotStack", at = @At("HEAD"), require = 1)
    private void latticeuiCompat$rememberSortCell(int slot, ItemStack stack, CallbackInfo callback) {
        BackpackSort.beforeSortWrite((InventoryHandler) (Object) this, slot);
    }

    @Redirect(method = "onContentsChanged", at = @At(value = "INVOKE", target =
            "Lnet/p3pp3rf1y/sophisticatedcore/inventory/InventoryHandler;saveInventory()V"), require = 1)
    private void latticeuiCompat$deferSortSave(InventoryHandler inventory) {
        if (!BackpackSort.deferSave(inventory)) {
            inventory.saveInventory();
        }
    }

    @Redirect(method = "onContentsChanged", at = @At(value = "INVOKE", target =
            "Lnet/p3pp3rf1y/sophisticatedcore/inventory/InventoryHandler;triggerOnChangeListeners(I)V"), require = 1)
    private void latticeuiCompat$deferSortNotification(InventoryHandler inventory, int slot) {
        if (!BackpackSort.deferNotification(inventory, slot)) {
            inventory.triggerOnChangeListeners(slot);
        }
    }
}
