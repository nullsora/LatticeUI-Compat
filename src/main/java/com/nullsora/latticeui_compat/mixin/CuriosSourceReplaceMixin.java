package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.theillusivec4.curios.common.capability.CurioInventoryCapability;

@Mixin(value = CurioInventoryCapability.class, remap = false)
abstract class CuriosSourceReplaceMixin {
    @Inject(method = "reset", at = @At("HEAD"))
    private void latticeui$beforeReset(CallbackInfo ci) {
        var wearer = ((CurioInventoryCapability) (Object) this).getWearer();
        if (wearer != null) CuriosSources.beforeReplace(wearer);
    }

    @Inject(method = "setCurios", at = @At("HEAD"))
    private void latticeui$beforeReplacement(Map<?, ?> replacement, CallbackInfo ci) {
        var wearer = ((CurioInventoryCapability) (Object) this).getWearer();
        if (wearer != null) CuriosSources.beforeReplace(wearer);
    }
}
