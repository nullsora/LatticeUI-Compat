package com.nullsora.latticeui_compat.integration.curios.target

import net.minecraft.world.item.ItemStack
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler

/** Only an extraction issued by a LatticeUI CurioSlot is qualified by this guard. */
internal object CuriosExtraction {
    private class Guard(val handler: IDynamicStackHandler, val index: Int, val live: () -> Boolean)
    private val current = ThreadLocal<Guard>()

    fun withGuard(handler: IDynamicStackHandler, index: Int, live: () -> Boolean, extract: () -> ItemStack): ItemStack {
        val previous = current.get()
        current.set(Guard(handler, index, live))
        return try { extract() } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    @JvmStatic
    fun allows(target: Any, index: Int): Boolean {
        val guard = current.get() ?: return true
        return guard.handler !== target || guard.index != index || guard.live()
    }
}
