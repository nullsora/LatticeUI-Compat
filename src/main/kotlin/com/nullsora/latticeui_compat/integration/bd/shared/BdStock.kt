package com.nullsora.latticeui_compat.integration.bd.shared

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent

internal data class BdEntry(val handle: Int, val key: IStackKey<*>, val amount: Long, val changed: Long)

/** Display-only, ordered deltas; only the host command queue can move actual stock. */
internal data class BdStock(val generation: Long, val revoked: Boolean, val entries: List<BdEntry>,
                            val more: Boolean = false) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<BdStock>(ResourceLocation.parse("latticeui_compat:bd_stock"))
        const val LIMIT = 256
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BdStock> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: BdStock) {
                buf.writeLong(value.generation)
                buf.writeBoolean(value.revoked)
                buf.writeBoolean(value.more)
                buf.writeVarInt(value.entries.size)
                for (entry in value.entries) {
                    buf.writeVarInt(entry.handle)
                    IStackKey.STREAM_CODEC.encode(buf, entry.key)
                    buf.writeVarLong(entry.amount)
                    buf.writeLong(entry.changed)
                }
            }

            override fun decode(buf: RegistryFriendlyByteBuf): BdStock {
                val generation = buf.readLong()
                val revoked = buf.readBoolean()
                val more = buf.readBoolean()
                return BdStock(generation, revoked, List(buf.readVarInt().also { require(it in 0..LIMIT) }) {
                    BdEntry(buf.readVarInt(), IStackKey.STREAM_CODEC.decode(buf), buf.readVarLong(), buf.readLong())
                }, more)
            }
        }
        var receive: (BdStock) -> Unit = {}
    }
}

/** Drops a display subscription only. Has no authority to close a host or settle the crafting grid. */
internal data class BdUnsubscribe(val view: Long) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<BdUnsubscribe>(ResourceLocation.parse("latticeui_compat:bd_unsubscribe"))
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BdUnsubscribe> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: BdUnsubscribe) { buf.writeLong(value.view) }
            override fun decode(buf: RegistryFriendlyByteBuf) = BdUnsubscribe(buf.readLong())
        }
    }
}

internal fun registerBdStock(event: RegisterPayloadHandlersEvent, release: (ServerPlayer, Long) -> Unit) {
    val registrar = event.registrar("2").optional()
    registrar.playToClient(BdStock.TYPE, BdStock.CODEC) { stock, _ -> BdStock.receive(stock) }
    registrar.playToServer(BdUnsubscribe.TYPE, BdUnsubscribe.CODEC) { request, ctx ->
        release(ctx.player() as ServerPlayer, request.view)
    }
}
