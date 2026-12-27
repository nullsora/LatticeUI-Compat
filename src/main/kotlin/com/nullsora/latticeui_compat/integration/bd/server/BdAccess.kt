package com.nullsora.latticeui_compat.integration.bd.server

import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.carried.CarriedLocationProviders
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.carried.ServerSourceProof
import com.nullsora.latticeui.api.server.commands.ServerCommandContext
import com.nullsora.latticeui.api.server.commands.ServerHostLifetime
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.bd.craft.BdCrafting
import com.nullsora.latticeui_compat.integration.bd.craft.canProject
import com.nullsora.latticeui_compat.integration.bd.craft.workbench
import com.nullsora.latticeui_compat.integration.bd.shared.*
import com.nullsora.latticeui_compat.integration.bd.storage.BdTransfers
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.event.dimensionnet.DimensionsNetEvent
import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler
import com.wintercogs.beyonddimensions.common.init.BDDataComponents
import com.wintercogs.beyonddimensions.common.item.NetTerminalItem
import net.minecraft.core.NonNullList
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import net.neoforged.neoforge.network.PacketDistributor
import java.util.concurrent.atomic.AtomicLong

private fun ItemStack.terminal(): Int? = if (item is NetTerminalItem && count == 1)
    get(BDDataComponents.NET_ID_DATA)?.takeIf { it >= 0 } else null

internal class BdLease(
    val generation: Long, val accessId: Long, val net: DimensionsNet,
    private val player: ServerPlayer, private val lifetime: ServerHostLifetime, private val proof: ServerSourceProof?,
    val grid: NonNullList<ItemStack>?,
) : AutoCloseable {
    val storage: AbstractUnorderedStackHandler = net.unifiedStorage
    private val networkId = net.id
    private val menu = player.containerMenu
    private val connection = player.connection
    private var closed = false
    private var lostGrid = false

    fun valid(): Boolean = lifetime.current && player.containerMenu === menu &&
        (grid == null || ownsGrid(player)) && authorized()

    // Losing the credential still permits a player-only return. Losing the grid itself does not.
    fun ownsGrid(owner: ServerPlayer): Boolean {
        if (grid == null || player !== owner || lostGrid) return false
        if (player.connection === connection && canProject(menu) &&
            (player.containerMenu === menu || canProject(player.containerMenu)) &&
            workbench.items(player) === grid) return true
        lostGrid = true
        close()
        return false
    }

    /** Close settlement can only use the last credential. A failed proof is terminal, even if
     * the player later rejoins the same network or retrieves an identical portable terminal. */
    fun authorized(): Boolean {
        if (closed) return false
        if (player.connection === connection && player.isAlive && !player.isRemoved && !player.hasDisconnected() &&
            !player.isSpectator && !net.deleted && net.id == networkId &&
            DimensionsNet.getNetFromId(networkId) === net && net.unifiedStorage === storage &&
            (if (proof == null) player.uuid in net.players else proof.current()?.terminal() == networkId)) return true
        close()
        return false
    }

    fun membershipLost(network: DimensionsNet) {
        if (proof == null && net === network) close()
    }

    override fun close() {
        if (closed) return
        closed = true
        proof?.close()
    }
}

internal object BdAccess {
    private val logger = LogUtils.getLogger()
    private val sequence = AtomicLong()
    private val domains = setOf(CarriedLocationProviders.PLAYER_MAIN, CarriedLocationProviders.PLAYER_OFFHAND,
        CarriedLocationProviders.PLAYER_CHEST, ResourceLocation.parse("latticeui_compat:curios_function"))
    private val hosts = mutableMapOf<ServerPlayer, Workspace>()

    private class Workspace(val menuLifetime: ServerHostLifetime) {
        var stage: ServerHostLifetime? = null
        val views = mutableMapOf<Long, BdSubscription>()
        var craft: BdLease? = null
    }

    private class Candidate(val network: DimensionsNet, val source: SourceAddress? = null, val stack: ItemStack? = null) {
        val preference = if (source == null) "${network.id}" else
            "${network.id}|${source.domain}|${source.position}|${source.qualifier}"
        val name = "#${network.id} ${network.customName}".trimEnd()
    }

    private fun candidates(player: ServerPlayer) = sequence {
        for (net in DimensionsNet.getAllNetFromPlayer(player)) {
            if (!net.deleted && player.uuid in net.players) yield(Candidate(net))
        }
        for ((address, stack) in ServerSourceProof.discover(player)) {
            if (address.domain !in domains) continue
            val net = DimensionsNet.getNetFromId(stack.terminal() ?: continue) ?: continue
            yield(Candidate(net, address, stack))
        }
    }

    fun choices(context: ServerCommandContext, offset: Int) = CommandFinal.Completed(
        candidates(context.sender).drop(offset).take(9).map { BdChoice(it.preference, it.name) }.toList())

    private fun workspace(player: ServerPlayer, menuLifetime: ServerHostLifetime): Workspace {
        hosts[player]?.takeIf { it.menuLifetime === menuLifetime }?.let { return it }
        val workspace = Workspace(menuLifetime)
        hosts[player] = workspace
        menuLifetime.onRetire { normal ->
            try {
                workspace.views.values.forEach { it.close() }
                workspace.craft?.use { lease ->
                    // Remain subscribed to membership loss while a per-cell return can re-enter BD.
                    if (normal && hosts[player] === workspace) BdCrafting.close(player, lease)
                }
            } finally {
                hosts.remove(player, workspace)
            }
        }
        return workspace
    }

    fun select(context: ServerCommandContext, request: BdSelection, craft: Boolean): CommandFinal<BdBinding> {
        val player = context.sender
        val access = context.moduleInventory ?: return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        val lifetime = context.lifetime ?: return CommandFinal.Rejected(CommandRejection.HOST_RETIRED)
        val menuLifetime = context.menuLifetime ?: return CommandFinal.Rejected(CommandRejection.HOST_RETIRED)
        if (context.menu !== player.containerMenu) return CommandFinal.Rejected(CommandRejection.HOST_RETIRED)
        if (craft && !canProject(context.menu)) return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        val choice = candidates(player).firstOrNull { it.preference == request.preference }
            ?: return CommandFinal.Rejected(CommandRejection.UNAUTHORIZED)
        val grid = if (craft) workbench.items(player) else null
        val proof = if (choice.source == null) null else
            ServerSourceProof.acquire(player, choice.source, requireNotNull(choice.stack))
                ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val lease = BdLease(sequence.incrementAndGet(), access.accessId, choice.network, player, lifetime, proof, grid)
        if (!lease.valid() || player.containerMenu !== context.menu) {
            lease.close()
            return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        }
        val host = workspace(player, menuLifetime)
        if (host.stage !== lifetime) {
            host.stage = lifetime
            lifetime.onRetire {
                // JEI navigation must drop all subscriptions and slot authority, but
                // the last credential stays watched solely for native close settlement.
                host.views.values.forEach { view -> view.close() }
                host.views.clear()
                host.stage = null
            }
        }
        if (craft) {
            host.craft?.close()
            host.craft = lease
        } else {
            if (request.view !in host.views && host.views.size >= 128) {
                lease.close()
                return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
            }
            host.views.put(request.view, BdSubscription(lease))?.close()
        }
        return CommandFinal.Completed(BdBinding(lease.generation, choice.name))
    }

    fun crafting(player: ServerPlayer, accessId: Long) =
        hosts[player]?.craft?.takeIf { it.accessId == accessId && it.valid() }

    fun unsubscribe(player: ServerPlayer, view: Long) { hosts[player]?.views?.remove(view)?.close() }

    fun storage(player: ServerPlayer, generation: Long): BdSubscription? =
        hosts[player]?.views?.values?.firstOrNull { it.lease.generation == generation && it.lease.valid() }

    fun transfer(context: ServerCommandContext, request: BdTransfer): CommandFinal<Long> {
        val view = storage(context.sender, request.generation)
            ?.takeIf { it.lease.accessId == context.moduleInventory?.accessId }
            ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val key = if (request.handle == 0) null else view.key(request.handle)
            ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        val needsKey = request.action in setOf(BdOperation.TAKE, BdOperation.TAKE_HALF, BdOperation.QUICK_MOVE,
            BdOperation.TAKE_ALL, BdOperation.FILL, BdOperation.FILL_ALL)
        if (needsKey != (key != null)) return CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS)
        return CommandFinal.Completed(BdTransfers.execute(context.sender, view.lease, key, request.action, request.amount))
    }

    fun clear(context: ServerCommandContext, generation: Long): CommandFinal<Boolean> {
        val lease = context.moduleInventory?.let { crafting(context.sender, it.accessId) }
            ?.takeIf { context.sender.containerMenu === context.menu && it.generation == generation }
            ?: return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
        BdCrafting.clear(context.sender, lease)
        return CommandFinal.Completed(true)
    }

    fun membership(event: DimensionsNetEvent.MemberChanged) {
        when (event.changeState) {
            DimensionsNetEvent.MemberChangeState.KICKED_AS_MANAGER, DimensionsNetEvent.MemberChangeState.KICKED_AS_MEMBER,
            DimensionsNetEvent.MemberChangeState.LEFT_AS_MANAGER, DimensionsNetEvent.MemberChangeState.LEFT_AS_MEMBER -> Unit
            else -> return
        }
        for ((player, workspace) in hosts) if (player.uuid == event.changedPlayer) {
            workspace.craft?.membershipLost(event.net)
            workspace.views.values.forEach { it.lease.membershipLost(event.net) }
        }
    }

    fun tick(event: PlayerTickEvent.Post) {
        val player = event.entity as? ServerPlayer ?: return
        val workspace = hosts[player] ?: return
        for ((id, view) in workspace.views.toMap()) {
            try {
                if (view.lease.valid()) {
                    view.flush(player)
                    continue
                }
            } catch (failure: Exception) {
                logger.warn("Failed to synchronize BD storage view", failure)
            }
            unsubscribe(player, id)
            if (!player.hasDisconnected()) PacketDistributor.sendToPlayer(player, BdStock(view.lease.generation, true, emptyList()))
        }
    }
}
