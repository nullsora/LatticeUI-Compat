package com.nullsora.latticeui_compat.integration.backpack.target.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.nullsora.latticeui.api.client.ClientSlotDecorationHost;
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.api.IStashStorageItem.StashResult;
import net.p3pp3rf1y.sophisticatedcore.client.ClientEventHandler;
import org.spongepowered.asm.mixin.Mixin;

/** SC decides eligibility, colour, sign and corner; only the inventory host moves native slots. */
@Mixin(value = ClientEventHandler.class, remap = false)
abstract class BackpackStashSignMixin {
    @WrapMethod(method = "renderStashSign", require = 1, allow = 1)
    private static void latticeuiCompat$projectSign(Minecraft client, GuiGraphics gui, Slot slot, ItemStack stack,
                                                    StashResult result, Operation<Void> original) {
        if (!BackpackVersions.SELECTION.registered() || !(client.screen instanceof ClientSlotDecorationHost host)) {
            original.call(client, gui, slot, stack, result);
            return;
        }
        host.renderSlotDecoration(gui, slot, () -> {
            // The pinned SC renderer adds 300 to the foreground pose internally.
            gui.pose().translate(0f, 0f, -300f);
            original.call(client, gui, slot, stack, result);
        });
    }
}
