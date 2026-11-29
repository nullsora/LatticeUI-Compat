package com.nullsora.latticeui_compat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import top.theillusivec4.curios.common.capability.CurioInventory;

/** Curios' capability query can initialize/rebuild this deserialized attachment. */
@Mixin(value = CurioInventory.class, remap = false)
public interface CuriosAttachmentObservation {
    @Accessor("markDeserialized") boolean latticeui$isReloadPending();
}
