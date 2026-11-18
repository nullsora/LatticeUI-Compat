package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityContract;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.runtime.IScreenHelper;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "mezz.jei.gui.overlay.bookmarks.BookmarkOverlay", remap = false)
abstract class JeiBookmarkOverlayMixin {
    @Inject(method = "lambda$new$0" + JeiVisibilityContract.GETTER, at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void latticeuiCompat$properties(IScreenHelper helper, Screen screen, CallbackInfoReturnable<IGuiProperties> callback) {
        callback.setReturnValue(JeiVisibilityHooks.getter(helper, screen, callback.getReturnValue(), 1));
    }
}
