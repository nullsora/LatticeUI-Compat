package com.nullsora.latticeui_compat.integration.bd.storage

import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.wintercogs.beyonddimensions.api.capability.helper.CapabilityHelper
import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper
import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.StackHandlerWrapperHelper
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount
import com.wintercogs.beyonddimensions.api.storage.key.StackKeyRegistry
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.common.menu.widget.slot.ItemCapInteractionBlackList
import com.wintercogs.beyonddimensions.util.ResourceTransfer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import java.util.function.Function

/** One BD container round. Capability lookups always see one item, even for a stack of buckets. */
internal object BdContainers {
    data class Result(val amount: Long, val container: ItemStack)

    fun exchange(single: ItemStack, key: IStackKey<*>?, amount: Long, all: Boolean, lease: BdLease): Result? {
        if (ItemCapInteractionBlackList.isInBlackList(single.item)) return null
        val storage = lease.storage
        val limit = minOf(amount, Int.MAX_VALUE.toLong())
        if (key != null) {
            val handler = wrapper(single, key.typeId) ?: return null
            val count = if (all) limit else minOf(limit, key.vanillaMaxStackSize)
            val moved = ResourceTransfer.move(key, count,
                { k, n, simulate ->
                    if (lease.valid()) storage.extract(k, n, simulate, false) else KeyAmount(k, 0)
                },
                { k, n, simulate ->
                    if (lease.valid()) storage.insert(k, n, simulate) else KeyAmount(k, n)
                },
                { offer -> offer.amount() - handler.insert(offer.toStack(), true) },
                { taken -> handler.insert(taken.toStack(), false) })
            return if (moved.isEmpty) null else Result(moved.amount(), handler.container.orElse(single))
        }

        // Follow BD's capability order, but never drain an installed integration's other resource types.
        for (id in CapabilityHelper.ItemCapabilityMap.keys) {
            if (id != ItemStackKey.ID && id != FluidStackKey.ID && id != EnergyStackKey.ID) continue
            val handler = wrapper(single, id) ?: continue
            val type = StackKeyRegistry.getType<Any>(id)
            for (slot in 0 until handler.slots) {
                val contents = type.fromStackObject(handler.getStackInSlot(slot)) ?: continue
                if (contents.isEmpty) continue
                val resource = contents.key()
                val count = if (all) limit else minOf(limit, contents.amount(), resource.vanillaMaxStackSize)
                val moved = ResourceTransfer.move(resource, count,
                    { k, n, simulate -> KeyAmount(k, if (lease.valid()) handler.extract(slot, n, simulate) else 0) },
                    { k, n, simulate -> KeyAmount(k, handler.insert(slot, k.copyStackWithCount(n), simulate)) },
                    { offer ->
                        if (lease.valid()) offer.amount() - storage.insert(offer.key(), offer.amount(), true).amount() else 0
                    },
                    { taken ->
                        if (lease.valid()) storage.insert(taken.key(), taken.amount(), false).amount() else taken.amount()
                    })
                if (!moved.isEmpty) return Result(moved.amount(), handler.container.orElse(single))
            }
        }
        return null
    }

    // BD pairs these erased factories with the capability and stack type under the same id.
    @Suppress("UNCHECKED_CAST")
    private fun wrapper(single: ItemStack, id: ResourceLocation): IStackHandlerWrapper<Any>? {
        val capability = CapabilityHelper.ItemCapabilityMap[id] ?: return null
        val handler = single.getCapability(capability) ?: return null
        val wrap = StackHandlerWrapperHelper.stackWrappers[id] as? Function<Any, IStackHandlerWrapper<Any>>
        return wrap?.apply(handler)?.takeIf { it.slots > 0 }
    }
}
