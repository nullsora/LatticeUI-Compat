package com.nullsora.latticeui_compat.integration.bd.server

import com.nullsora.latticeui_compat.integration.bd.shared.BdEntry
import com.nullsora.latticeui_compat.integration.bd.shared.BdStock
import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler.ZeroPolicy
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import io.netty.buffer.Unpooled
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.connection.ConnectionType
import net.neoforged.neoforge.network.PacketDistributor

/** Handles are never reused, even if an extraction removes a key and BD swaps the last row into its place. */
internal class BdSubscription(val lease: BdLease) : AutoCloseable {
    private class Row(val handle: Int, val key: IStackKey<*>, val marker: Any)

    private val storage = lease.storage
    private val byKey = mutableMapOf<IStackKey<*>, Row>()
    private val byHandle = mutableMapOf<Int, Row>()
    private val pending = linkedSetOf<IStackKey<*>>()
    private var next = 0
    private var rescan = true
    private var initial = true
    private val changed = storage.subscribeAny(this) { rescan = true }
    private val delta = storage.subscribeDelta(this) { key, _, _ -> pending += key }

    // In both supported versions getOutStackByKey caches a fresh copy per indexed row.
    // removeFromIndex evicts it and resetContents clears the cache. Only compare references;
    // neither quantities nor listener order establish identity under nested mutations.
    private fun marker(key: IStackKey<*>): Any? =
        if (storage.zeroPolicy == ZeroPolicy.REMOVE_ON_ZERO) storage.getOutStackByKey(key) else null

    // Even a command re-entering before our listener runs must see the current physical row.
    fun key(handle: Int) = byHandle[handle]?.takeIf { marker(it.key) === it.marker }?.key

    fun flush(player: ServerPlayer, send: (BdStock) -> Unit = { PacketDistributor.sendToPlayer(player, it) }) {
        if (!lease.valid()) return
        if (rescan) {
            // Regular mutations publish exact deltas. Bulk clears/reloads can publish only onChange.
            pending += byKey.keys
            storage.storage.forEach { pending += it.key() }
            rescan = false
        }
        if (pending.isEmpty() && !initial) return
        val buffer = RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), ConnectionType.NEOFORGE)
        try {
            val batch = mutableListOf<BdEntry>()
            fun append(handle: Int, key: IStackKey<*>, amount: Long) {
                IStackKey.STREAM_CODEC.encode(buffer, key)
                require(buffer.readableBytes() < 900 * 1024) { "BD resource exceeds display payload budget" }
                batch += BdEntry(handle, key, amount, storage.lastModifiedTimeMap[key] ?: 0L)
            }
            fun room() = batch.size < BdStock.LIMIT && buffer.readableBytes() < 256 * 1024
            val iterator = pending.iterator()
            while (iterator.hasNext() && room()) {
                val key = iterator.next()
                if (key !is ItemStackKey && key !is FluidStackKey && key !is EnergyStackKey) {
                    iterator.remove()
                    continue
                }
                val amount = storage.getStackByKey(key).amount()
                val current = if (amount > 0) marker(key) else null
                val previous = byKey[key]
                if (previous != null && previous.marker !== current) {
                    byKey.remove(key)
                    byHandle.remove(previous.handle)
                    append(previous.handle, key, 0L)
                    // If the tombstone filled this packet, keep the replacement pending.
                    if (current != null && !room()) break
                }
                iterator.remove()
                if (current == null) continue
                val row = byKey.getOrPut(key) {
                    Row(++next, key, current).also { byHandle[it.handle] = it }
                }
                append(row.handle, key, amount)
            }
            if ((batch.isNotEmpty() || initial) && lease.valid()) {
                val more = pending.isNotEmpty()
                send(BdStock(lease.generation, false, batch, more))
                initial = more
            }
        } finally { buffer.release() }
    }

    override fun close() {
        changed.close()
        delta.close()
        lease.close()
    }
}
