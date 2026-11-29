package com.nullsora.latticeui_compat.mixin;

import net.minecraft.core.NonNullList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;
import top.theillusivec4.curios.common.inventory.CurioStacksHandler;

/** Every corresponding 9.5.1 public getter calls the mutating update(). */
@Mixin(value = CurioStacksHandler.class, remap = false)
public interface CuriosStacksObservation {
    @Accessor("update") boolean latticeui$isUpdatePending();
    @Accessor("stackHandler") IDynamicStackHandler latticeui$functional();
    @Accessor("cosmeticStackHandler") IDynamicStackHandler latticeui$cosmetic();
    @Accessor("renderHandler") NonNullList<Boolean> latticeui$renders();
    @Accessor("activeStates") NonNullList<Boolean> latticeui$actives();
}
