package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityContract;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks;
import mezz.jei.gui.events.GuiEventHandler;
import mezz.jei.gui.input.ClientInputHandler;
import mezz.jei.gui.startup.ResourceReloadHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "mezz.jei.gui.startup.JeiEventHandlers", remap = false)
abstract class JeiEventHandlersMixin {
    @Inject(method = "<init>" + JeiVisibilityContract.CONSTRUCTOR, at = @At("RETURN"), require = 0, remap = false)
    private void latticeuiCompat$bind(GuiEventHandler gui, ClientInputHandler input, ResourceReloadHandler reload, CallbackInfo callback) {
        JeiVisibilityHooks.bind(gui, input);
    }
}
