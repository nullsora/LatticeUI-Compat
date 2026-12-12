package com.nullsora.latticeui_compat.gametest

import com.mojang.authlib.GameProfile
import io.netty.channel.embedded.EmbeddedChannel
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.Connection
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.GameType
import net.neoforged.neoforge.network.registration.NetworkRegistry
import java.util.UUID

/** Real server players and their transports; no imitation of a target mod's inventory. */
internal class CompatGameTestPlayers(private val helper: GameTestHelper) : AutoCloseable {
    private val players = mutableListOf<ServerPlayer>()
    private val channels = mutableListOf<EmbeddedChannel>()

    fun create(): ServerPlayer {
        val id = UUID.randomUUID()
        return create(GameProfile(id, "compat-${id.toString().take(8)}"))
    }

    fun create(profile: GameProfile): ServerPlayer {
        val cookie = CommonListenerCookie.createInitial(profile, false)
        val player = ServerPlayer(helper.level.server, helper.level, profile, cookie.clientInformation())
        players += player
        val connection = Connection(PacketFlow.SERVERBOUND)
        channels += EmbeddedChannel(connection)
        // NeoForge's supported GameTest setup negotiates the real mod payload registrations.
        NetworkRegistry.configureMockConnection(connection)
        helper.level.server.playerList.placeNewPlayer(connection, player, cookie)
        player.setGameMode(GameType.SURVIVAL)
        return player
    }

    override fun close() {
        var failure: Throwable? = null
        fun cleanup(action: () -> Unit) {
            try {
                action()
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure!!.addSuppressed(error)
            }
        }
        for (player in players.asReversed()) {
            cleanup { player.doCloseContainer() }
            cleanup {
                if (helper.level.server.playerList.getPlayer(player.uuid) === player) {
                    helper.level.server.playerList.remove(player)
                }
            }
            cleanup { if (!player.isRemoved) player.remove(Entity.RemovalReason.DISCARDED) }
        }
        channels.asReversed().forEach { channel -> cleanup { channel.finishAndReleaseAll() } }
        players.clear()
        channels.clear()
        failure?.let { throw it }
    }
}
