package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes only exact native writes for a subscribed functional Curios handler. */
@Mixin(value = ItemStackHandler.class, remap = false)
abstract class CuriosSourceHandlerMixin {
    private static final String SET = "Lnet/minecraft/core/NonNullList;set(ILjava/lang/Object;)Ljava/lang/Object;";

    // The ordinary NeoForge operation never links Curios or Kotlin. Source watching
    // deliberately supports the exact native backing class, not arbitrary subclasses.
    @Unique
    private boolean latticeui$isNativeCuriosHandler() {
        return getClass().getName().equals("top.theillusivec4.curios.common.inventory.DynamicStackHandler");
    }

    @Inject(method = "setStackInSlot", at = @At(value = "INVOKE", target = SET))
    private void latticeui$beforeSet(int index, ItemStack stack, CallbackInfo ci) {
        if (latticeui$isNativeCuriosHandler()) CuriosSources.beforeWrite(this, index);
    }

    @Inject(method = "insertItem", at = {
        @At(value = "INVOKE", target = SET),
        @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;grow(I)V")
    })
    private void latticeui$beforeInsert(int index, ItemStack stack, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (latticeui$isNativeCuriosHandler()) CuriosSources.beforeWrite(this, index);
    }

    @Inject(method = "extractItem", at = @At(value = "INVOKE", target = SET))
    private void latticeui$beforeExtract(int index, int amount, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (latticeui$isNativeCuriosHandler()) CuriosSources.beforeWrite(this, index);
    }

    @Inject(method = "setSize", at = @At("HEAD"))
    private void latticeui$beforeSizeReset(int size, CallbackInfo ci) {
        if (latticeui$isNativeCuriosHandler()) CuriosSources.beforeResize(this, 0, true);
    }
}
