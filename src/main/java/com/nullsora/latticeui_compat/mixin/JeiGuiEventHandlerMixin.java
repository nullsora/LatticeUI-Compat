package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityContract;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks;
import mezz.jei.api.gui.handlers.IGuiProperties;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "mezz.jei.gui.events.GuiEventHandler", remap = false)
abstract class JeiGuiEventHandlerMixin {
    // .456 feeds BOTH updaters from slot 2. Mixin 0.8.7 accepts the value followed by ALL target args.
    @ModifyVariable(method = "updateOverlayProperties" + JeiVisibilityContract.FRAME,
        at = @At("HEAD"), argsOnly = true, index = 2, require = 0, remap = false)
    private IGuiProperties latticeuiCompat$properties(IGuiProperties incoming, Screen screen, IGuiProperties original) {
        return JeiVisibilityHooks.frameProperties(this, screen, incoming);
    }
    @Inject(method = "updateOverlayProperties" + JeiVisibilityContract.FRAME, at = @At("RETURN"), require = 0, remap = false)
    private void latticeuiCompat$end(Screen screen, IGuiProperties properties, CallbackInfo callback) {
        JeiVisibilityHooks.endFrame(this, screen);
    }
}
