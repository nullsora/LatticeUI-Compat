package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** .484 runs the saved selection after navigation. The installed Screen may be a new host. */
@Mixin(targets = "mezz.jei.gui.recipes.RecipesGui", remap = false)
abstract class JeiRecipesGuiMixin {
    @ModifyVariable(method = "onClose()V", at = @At("STORE"), index = 1, require = 0, remap = false)
    private Runnable latticeuiCompat$parentSelection(Runnable original) {
        return JeiVisibilityHooks.parentSelection(original);
    }
}
