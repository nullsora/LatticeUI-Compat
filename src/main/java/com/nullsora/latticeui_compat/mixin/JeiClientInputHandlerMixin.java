package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "mezz.jei.gui.input.ClientInputHandler", remap = false)
abstract class JeiClientInputHandlerMixin {
    @Inject(method = "onGuiChanged()V", at = @At("RETURN"), require = 0, remap = false)
    private void latticeuiCompat$nativeChanged(CallbackInfo callback) {
        JeiVisibilityHooks.nativeScreenChanged(this);
    }
}
