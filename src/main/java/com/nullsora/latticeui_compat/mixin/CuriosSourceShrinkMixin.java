package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.curios.target.CuriosExtraction;
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.theillusivec4.curios.common.inventory.DynamicStackHandler;

@Mixin(value = DynamicStackHandler.class, remap = false)
abstract class CuriosSourceShrinkMixin {
    @Inject(method = "extractItem", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/items/ItemStackHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;"),
        cancellable = true)
    private void latticeui$guardExtraction(int slot, int amount, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate && !CuriosExtraction.allows(this, slot)) cir.setReturnValue(ItemStack.EMPTY);
    }

    @Inject(method = "shrink", at = @At("HEAD"))
    private void latticeui$beforeShrink(int amount, CallbackInfo ci) {
        int size = ((DynamicStackHandler) (Object) this).getSlots();
        if (amount > 0) CuriosSources.beforeResize((DynamicStackHandler) (Object) this, Math.max(0, size - amount), false);
    }

    @Inject(method = "grow", at = @At("HEAD"))
    private void latticeui$beforeGrow(int amount, CallbackInfo ci) {
        var handler = (DynamicStackHandler) (Object) this;
        if (amount > 0) CuriosSources.beforeResize(handler, handler.getSlots(), false);
    }
}
