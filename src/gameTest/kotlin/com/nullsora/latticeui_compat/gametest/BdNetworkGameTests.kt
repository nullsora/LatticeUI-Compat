package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui_compat.integration.bd.server.BdAccess
import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.nullsora.latticeui_compat.integration.bd.shared.*
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.common.init.BDDataComponents
import com.wintercogs.beyonddimensions.common.init.BDItems
import io.netty.buffer.Unpooled
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.network.connection.ConnectionType
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.type.capability.ICurio
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.inventory.CurioStacksHandler
import java.util.concurrent.atomic.AtomicLong

internal object BdTestNetworks {
    private val views = AtomicLong()
    fun create(player: ServerPlayer): DimensionsNet =
        requireNotNull(DimensionsNet.createNewNetForPlayer(player, Long.MAX_VALUE, 4096))

    fun selectCraft(host: DynamicInventoryTestHost, net: DimensionsNet) = bind(host, BD_CRAFT, net.id.toString())

    fun selectStorage(player: ServerPlayer, host: DynamicInventoryTestHost, net: DimensionsNet): BdLease =
        requireNotNull(BdAccess.storage(player, bind(host, BD_STORAGE, net.id.toString()))).lease

    fun bind(host: DynamicInventoryTestHost, module: String, preference: String): Long {
        check(host.expand(module).result is CommandFinal.Completed)
        val response = host.command(BdCommands.select(module), BdSelection(views.incrementAndGet(), preference))
        return (response.result as CommandFinal.Completed).reply.generation
    }
}

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object BdNetworkGameTests {
    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun simultaneousSubscriptionsRevalidateMembershipAndNeverChangePrimary(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val primary = BdTestNetworks.create(player)
            val other = BdTestNetworks.create(players.create())
            other.addPlayer(player.uuid)
            // BD switches primary on joining a network. Establish the intended precondition
            // after both memberships exist, before either LatticeUI view opens.
            DimensionsNet.setPrimaryNetForPlayer(player, primary)
            check(DimensionsNet.getPrimaryNetFromPlayer(player) === primary) { "initial primary" }
            val host = DynamicInventoryTestHost(player)
            val a = BdTestNetworks.selectStorage(player, host, primary)
            val b = BdTestNetworks.selectStorage(player, host, other)
            val key = ItemStackKey(ItemStack(Items.APPLE))
            a.storage.insert(key, 9, false)
            b.storage.insert(key, 14, false)
            fun delta(lease: BdLease) = buildList {
                requireNotNull(BdAccess.storage(player, lease.generation)).flush(player) { message ->
                    val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), ConnectionType.NEOFORGE)
                    try {
                        BdStock.CODEC.encode(buf, message)
                        val copy = BdStock.CODEC.decode(buf)
                        check(!buf.isReadable && copy.generation == lease.generation && copy.more == message.more)
                        addAll(copy.entries)
                    } finally { buf.release() }
                }
            }
            check(delta(a).single().amount == 9L) { "first view stock" }
            val row = delta(b).single()
            check(row.amount == 14L && row.key == key) { "second view stock" }
            val take = BdTransfer(b.generation, row.handle, BdOperation.TAKE, 6)
            val result = host.command(BdCommands.transfer, take).result
            check(result == CommandFinal.Completed(6L)) { "take failed: $result" }
            check(delta(a).isEmpty() && delta(b).single().amount == 8L && player.containerMenu.carried.count == 6) { "independent updates" }
            check(DimensionsNet.getPrimaryNetFromPlayer(player) === primary) { "terminal changed primary" }
            other.removePlayer(player.uuid)
            other.addPlayer(player.uuid)
            check(host.command(BdCommands.transfer, take).result is CommandFinal.Rejected && a.valid()) { "membership ABA" }
            host.retire()
            check(!a.valid() && !b.valid())
            val reopened = DynamicInventoryTestHost(player)
            val fresh = BdTestNetworks.selectStorage(player, reopened, other)
            check(fresh.generation != b.generation && reopened.command(BdCommands.transfer, take).result is CommandFinal.Rejected)
            other.destroySelf()
            check(!fresh.valid())
            reopened.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun initialBatchesAndLiveDeltasDoNotRetargetOldHandles(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val keys = List(BdStock.LIMIT + 3) { index ->
                ItemStackKey(ItemStack(Items.DIAMOND_PICKAXE).apply { set(DataComponents.REPAIR_COST, index) })
            }
            keys.forEach { check(net.unifiedStorage.insert(it, 1, false).isEmpty) }
            check(host.expand(BD_STORAGE).result is CommandFinal.Completed)
            val view = 77L
            val binding = host.command(BdCommands.select(BD_STORAGE), BdSelection(view, net.id.toString())).result
            val generation = (binding as CommandFinal.Completed).reply.generation
            val subscription = requireNotNull(BdAccess.storage(player, generation))
            val batches = mutableListOf<Boolean>()
            fun flush() = buildList<BdEntry> { subscription.flush(player) { batches += it.more; addAll(it.entries) } }
            val first = flush()
            check(first.size == BdStock.LIMIT)
            val row = first.first()
            net.unifiedStorage.extract(row.key, 1, false, false)
            val second = flush()
            check(batches == listOf(true, false))
            check(second.single { it.handle == row.handle }.amount == 0L)
            check((first + second).map { it.key }.toSet() == keys.toSet() && flush().isEmpty())
            net.unifiedStorage.insert(row.key, 1, false)
            check(flush().single().handle != row.handle)
            val stale = BdTransfer(generation, row.handle, BdOperation.TAKE, 1)
            check(host.command(BdCommands.transfer, stale).result is CommandFinal.Rejected)
            check(player.containerMenu.carried.isEmpty && net.unifiedStorage.getStackByKey(row.key).amount() == 1L)
            BdAccess.unsubscribe(player, view)
            net.unifiedStorage.extract(row.key, 1, false, false)
            check(flush().isEmpty() && BdAccess.storage(player, generation) == null)
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun portableProofDoesNotFollowTheStackOrAcceptSameCellAba(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = BdTestNetworks.create(players.create())
            val host = DynamicInventoryTestHost(player)
            check(host.expand(BD_STORAGE).result is CommandFinal.Completed)
            check(host.command(BdCommands.select(BD_STORAGE), BdSelection(5, other.id.toString())).result is CommandFinal.Rejected)
            val terminal = ItemStack(BDItems.NET_TERMINAL_ITEM.get()).apply { set(BDDataComponents.NET_ID_DATA, other.id) }
            for (slot in listOf(0, 10, 40, 38)) {
                player.inventory.setItem(slot, terminal)
                val options = host.command(BdCommands.choices(BD_STORAGE), 0).result as CommandFinal.Completed
                val pref = options.reply.single().preference
                fun open() = requireNotNull(BdAccess.storage(player, BdTestNetworks.bind(host, BD_STORAGE, pref))).lease
                val original = open()
                player.inventory.setItem(slot, terminal.copy())
                player.inventory.setItem(slot, terminal)
                check(!original.valid())
                val next = open()
                terminal.remove(BDDataComponents.NET_ID_DATA)
                terminal.set(BDDataComponents.NET_ID_DATA, other.id)
                check(!next.valid())
                val moved = open()
                player.inventory.setItem(7, terminal)
                check(!moved.valid())
                player.inventory.setItem(7, ItemStack.EMPTY)
                player.inventory.setItem(slot, ItemStack.EMPTY)
            }
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "fixture_band", 1, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.cosmeticStacks.setStackInSlot(0, terminal.copy())
            fun choices() = (host.command(BdCommands.choices(BD_STORAGE), 0).result as CommandFinal.Completed).reply
            check(choices().isEmpty()) { "a cosmetic terminal cannot authorize a network" }
            group.stacks.setStackInSlot(0, terminal)
            val preference = choices().single().preference
            val curio = requireNotNull(BdAccess.storage(player, BdTestNetworks.bind(host, BD_STORAGE, preference)))
            group.activeStates[0] = false
            group.activeStates[0] = true
            check(!curio.lease.valid()) { "a reactivated Curios slot must not revive the original proof" }
            val fresh = requireNotNull(BdAccess.storage(player, BdTestNetworks.bind(host, BD_STORAGE, preference)))
            inventory.setCurios(linkedMapOf())
            check(!fresh.lease.valid() && choices().isEmpty()) { "removing the functional slot retires its proof" }
            host.retire()
        }
        helper.succeed()
    }
}
