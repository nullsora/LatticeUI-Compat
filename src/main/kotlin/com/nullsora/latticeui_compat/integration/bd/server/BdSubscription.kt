package com.nullsora.latticeui_compat.integration.bd.server

import com.nullsora.latticeui_compat.integration.bd.shared.BdEntry
import com.nullsora.latticeui_compat.integration.bd.shared.BdStock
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
    private val storage = lease.storage
    private val handles = mutableMapOf<IStackKey<*>, Int>()
    private val keys = mutableMapOf<Int, IStackKey<*>>()
    private val pending = linkedSetOf<IStackKey<*>>()
    private var next = 0
    private var rescan = true
    private var initial = true
    private val changed = storage.subscribeAny(this) { rescan = true }
    private val delta = storage.subscribeDelta(this) { key, _, _ -> pending += key }

    fun key(handle: Int) = keys[handle]

    fun flush(player: ServerPlayer, send: (BdStock) -> Unit = { PacketDistributor.sendToPlayer(player, it) }) {
        if (!lease.valid()) return
        if (rescan) {
            // Regular mutations publish exact deltas. Bulk clears/reloads can publish only onChange.
            pending += handles.keys
            storage.storage.forEach { pending += it.key() }
            rescan = false
        }
        if (pending.isEmpty() && !initial) return
        val buffer = RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), ConnectionType.NEOFORGE)
        try {
            val batch = mutableListOf<BdEntry>()
            val iterator = pending.iterator()
            while (iterator.hasNext() && batch.size < BdStock.LIMIT && buffer.readableBytes() < 256 * 1024) {
                val key = iterator.next()
                iterator.remove()
                if (key !is ItemStackKey && key !is FluidStackKey && key !is EnergyStackKey) continue
                val amount = storage.getStackByKey(key).amount()
                val handle = if (amount <= 0) {
                    val old = handles.remove(key) ?: continue
                    keys.remove(old)
                    old
                } else handles.getOrPut(key) { (++next).also { keys[it] = key } }
                IStackKey.STREAM_CODEC.encode(buffer, key)
                require(buffer.readableBytes() < 900 * 1024) { "BD resource exceeds display payload budget" }
                batch += BdEntry(handle, key, amount, storage.lastModifiedTimeMap[key] ?: 0L)
            }
            if ((batch.isNotEmpty() || initial) && lease.valid()) {
                send(BdStock(lease.generation, false, batch, more = pending.isNotEmpty()))
                if (pending.isEmpty()) initial = false
            }
        } finally { buffer.release() }
    }

    override fun close() {
        changed.close()
        delta.close()
        lease.close()
    }
}
