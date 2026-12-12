package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources;
import net.minecraft.core.NonNullList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observations match only the active list of an individually watched real Curios position. */
@Mixin(NonNullList.class)
abstract class CuriosActiveStatesMixin {
    @Inject(method = "set", at = @At("HEAD"))
    private void latticeui$beforeDeactivate(int index, Object next, CallbackInfoReturnable<Object> cir) {
        if (Boolean.FALSE.equals(next)) CuriosSources.beforeDeactivate(this, index);
    }
}
