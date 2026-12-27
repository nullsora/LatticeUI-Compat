package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui_compat.integration.bd.server.BdAccess
import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.nullsora.latticeui_compat.integration.bd.server.BdSubscription
import com.nullsora.latticeui_compat.integration.bd.shared.*
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.common.init.BDDataComponents
import com.wintercogs.beyonddimensions.common.init.BDItems
import io.netty.buffer.Unpooled
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.fluids.FluidStack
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
    fun networkReloadWithSameIdRequiresFreshStorageAndCraftBindings(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val key = ItemStackKey(ItemStack(Items.EMERALD))
            check(net.unifiedStorage.insert(key, 2, false).isEmpty)
            val lease = BdTestNetworks.selectStorage(player, host, net)
            val subscription = requireNotNull(BdAccess.storage(player, lease.generation))
            val row = buildList<BdEntry> { subscription.flush(player) { addAll(it.entries) } }.single()
            val take = BdTransfer(lease.generation, row.handle, BdOperation.TAKE, 1)
            val craft = BdTestNetworks.selectCraft(host, net)
            val grid = BdNativeGrid(player)
            grid.setPreference(returnToStorage = true, keep = false)
            grid.items()[4] = ItemStack(Items.EMERALD, 3)
            val data = player.server.overworld().dataStorage
            val name = DimensionsNet.buildNetDataName(net.id)
            val reload = DimensionsNet.load(net.save(CompoundTag(), player.registryAccess()), player.registryAccess())
            try {
                data.set(name, reload)
                check(reload !== net && DimensionsNet.getNetFromId(net.id) === reload && player.uuid in reload.players)
                check(host.command(BdCommands.transfer, take).result is CommandFinal.Rejected)
                check(host.command(BdCommands.clear, craft).result is CommandFinal.Rejected)
                check(!lease.valid() && grid.items()[4].count == 3 && player.containerMenu.carried.isEmpty)
                check(reload.unifiedStorage.getStackByKey(key).amount() == 2L)
            } finally {
                data.set(name, net)
                reload.deleted = true
            }
            check(!lease.valid() && host.command(BdCommands.clear, craft).result is CommandFinal.Rejected)
            player.closeContainer()
            check(net.unifiedStorage.getStackByKey(key).amount() == 2L && player.inventory.countItem(Items.EMERALD) == 3)
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun earlierDeltaListenerRestockingAnEmptyRowCannotReviveItsHandle(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val host = DynamicInventoryTestHost(player)
            val net = BdTestNetworks.create(player)
            val storage = net.unifiedStorage
            val key = ItemStackKey(ItemStack(Items.APPLE))
            fun stock() = storage.getStackByKey(key).amount()
            check(storage.insert(key, 2, false).isEmpty)
            var replacement = 1L
            val trace = mutableListOf<Triple<Long, Boolean, Long>>()
            // Register before selecting the network: the inner insert reaches the view first.
            storage.subscribeDelta(host) { changed, _, _ ->
                if (changed == key && stock() == 0L && replacement > 0) {
                    replacement = storage.insert(key, replacement, false).amount()
                }
            }.use {
                val lease = BdTestNetworks.selectStorage(player, host, net)
                val subscription = requireNotNull(BdAccess.storage(player, lease.generation))
                fun flush() = buildList<BdEntry> { subscription.flush(player) { addAll(it.entries) } }
                val row = flush().single()
                check(row.amount == 2L && row.key == key)
                check(storage.insert(key, 1, false).isEmpty)
                check(flush().single().let { it.handle == row.handle && it.amount == 3L })
                check(storage.extract(key, 2, false, false).amount() == 2L)
                check(flush().single().let { it.handle == row.handle && it.amount == 1L })
                storage.subscribeDelta(trace) { changed, amount, insert ->
                    if (changed == key) trace += Triple(amount, insert, stock())
                }.use {
                    check(storage.extract(key, 1, false, false).amount() == 1L)
                }
                check(replacement == 0L && stock() == 1L && trace == listOf(Triple(1L, true, 1L), Triple(1L, false, 1L)))
                val stale = BdTransfer(lease.generation, row.handle, BdOperation.TAKE, 1)
                val result = host.command(BdCommands.transfer, stale).result
                check(result is CommandFinal.Rejected) { "old handle consumed replacement: $result, deltas=$trace" }
                check(player.containerMenu.carried.isEmpty && stock() == 1L)
                val changes = flush()
                check(changes.size == 2 && changes.all { it.key == key })
                check(changes.first().handle == row.handle && changes.first().amount == 0L)
                val fresh = changes.last()
                check(fresh.handle != row.handle && fresh.amount == 1L && flush().isEmpty())
                check(host.command(BdCommands.transfer, stale.copy(handle = fresh.handle)).result == CommandFinal.Completed(1L))
                check(stock() == 0L && ItemStack.matches(player.containerMenu.carried, ItemStack(Items.APPLE)))
            }
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun nestedRefillsRetireEveryHandleBeforeAnyListenerCanReuseTheRow(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val host = DynamicInventoryTestHost(player)
            val net = BdTestNetworks.create(player)
            val storage = net.unifiedStorage
            val key = ItemStackKey(ItemStack(Items.APPLE))
            fun stock() = storage.getStackByKey(key).amount()
            check(storage.insert(key, 1, false).isEmpty)
            val before = mutableListOf<Long>()
            val after = mutableListOf<Triple<Long, Boolean, Long>>()
            var refills = 2
            var invalidBeforeViewListener = false
            lateinit var oldHandlesInvalid: () -> Boolean
            storage.subscribeDelta(host) { changed, _, _ ->
                if (changed == key && refills > 0) {
                    before += stock()
                    refills--
                    storage.insert(key, 1, false)
                } else if (changed == key && stock() == 2L) {
                    invalidBeforeViewListener = oldHandlesInvalid()
                }
            }.use {
                val views = List(2) {
                    val lease = BdTestNetworks.selectStorage(player, host, net)
                    requireNotNull(BdAccess.storage(player, lease.generation))
                }
                fun flush(view: BdSubscription) =
                    buildList<BdEntry> { view.flush(player) { addAll(it.entries) } }
                val old = views.map { flush(it).single() }
                oldHandlesInvalid = { views.zip(old).all { (view, row) -> view.key(row.handle) == null } }
                storage.subscribeDelta(after) { changed, amount, insert ->
                    if (changed == key) after += Triple(amount, insert, stock())
                }.use {
                    check(storage.extract(key, 1, false, false).amount() == 1L)
                }
                check(before == listOf(0L, 1L) && stock() == 2L)
                check(after == listOf(Triple(1L, true, 2L), Triple(1L, true, 2L), Triple(1L, false, 2L)))
                check(invalidBeforeViewListener)
                for ((view, row) in views.zip(old)) {
                    val stale = BdTransfer(view.lease.generation, row.handle, BdOperation.TAKE, 1)
                    val reply = host.command(BdCommands.transfer, stale).result
                    check(reply is CommandFinal.Rejected) { "nested refill reused old handle: $reply, deltas=$after" }
                    check(stock() == 2L && player.containerMenu.carried.isEmpty)
                    val changes = flush(view)
                    check(changes.size == 2 && changes.all { it.key == key })
                    check(changes.first().handle == row.handle && changes.first().amount == 0L)
                    check(changes.last().handle != row.handle && changes.last().amount == 2L)
                }
            }
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun nestedPartialExtractionKeepsTheContinuouslyNonemptyRow(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val host = DynamicInventoryTestHost(player)
            val net = BdTestNetworks.create(player)
            val storage = net.unifiedStorage
            val key = ItemStackKey(ItemStack(Items.APPLE))
            fun stock() = storage.getStackByKey(key).amount()
            check(storage.insert(key, 1, false).isEmpty)
            val before = mutableListOf<Long>()
            val after = mutableListOf<Triple<Long, Boolean, Long>>()
            var taken = 0L
            storage.subscribeDelta(host) { changed, _, insert ->
                if (changed == key) {
                    before += stock()
                    if (insert) taken = storage.extract(key, 2, false, false).amount()
                }
            }.use {
                val lease = BdTestNetworks.selectStorage(player, host, net)
                val view = requireNotNull(BdAccess.storage(player, lease.generation))
                fun flush() = buildList<BdEntry> { view.flush(player) { addAll(it.entries) } }
                val row = flush().single()
                storage.subscribeDelta(after) { changed, amount, insert ->
                    if (changed == key) after += Triple(amount, insert, stock())
                }.use {
                    check(storage.insert(key, 2, false).isEmpty)
                }
                check(before == listOf(3L, 1L) && taken == 2L && stock() == 1L)
                check(after == listOf(Triple(2L, false, 1L), Triple(2L, true, 1L)))
                val changes = flush()
                check(changes.size == 1 && changes.single().handle == row.handle && changes.single().amount == 1L) {
                    "nonempty row lost handle: $changes, deltas=$after"
                }
                val take = BdTransfer(lease.generation, row.handle, BdOperation.TAKE, 1)
                check(host.command(BdCommands.transfer, take).result == CommandFinal.Completed(1L))
                check(stock() == 0L && ItemStack.matches(player.containerMenu.carried, ItemStack(Items.APPLE)))
            }
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_accessories_empty", batch = "bd_network")
    fun itemFluidAndEnergyRowsFollowTheNativeIndexAcrossBulkRebuilds(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val host = DynamicInventoryTestHost(player)
            val net = BdTestNetworks.create(player)
            val storage = net.unifiedStorage
            val keys = listOf<IStackKey<*>>(
                ItemStackKey(ItemStack(Items.APPLE)),
                FluidStackKey(FluidStack(Fluids.WATER, 1)),
                EnergyStackKey.INSTANCE,
            )
            keys.forEach { check(storage.insert(it, 4, false).isEmpty) }
            val markers = keys.associateWith { requireNotNull(storage.getOutStackByKey(it)) }
            val lease = BdTestNetworks.selectStorage(player, host, net)
            val view = requireNotNull(BdAccess.storage(player, lease.generation))
            fun flush() = buildList<BdEntry> { view.flush(player) { addAll(it.entries) } }
            val original = flush().associateBy { it.key }
            check(original.keys == keys.toSet())
            for (key in keys) {
                check(storage.extract(key, 1, false, false).amount() == 1L)
                check(storage.getOutStackByKey(key) === markers.getValue(key))
                check(view.key(original.getValue(key).handle) == key)
            }
            check(flush().let { it.size == keys.size && it.all { row -> row.amount == 3L } })
            val saved = storage.serializeNBT(player.registryAccess())
            storage.deserializeNBT(player.registryAccess(), saved)
            for (key in keys) {
                check(storage.getStackByKey(key).amount() == 3L)
                check(storage.getOutStackByKey(key) !== markers.getValue(key))
                check(view.key(original.getValue(key).handle) == null)
            }
            val reloaded = flush()
            check(reloaded.size == keys.size * 2)
            for (key in keys) {
                val pair = reloaded.filter { it.key == key }
                check(pair.size == 2 && pair.first().handle == original.getValue(key).handle && pair.first().amount == 0L)
                val row = pair.last()
                check(row.amount == 3L && row.handle != pair.first().handle && view.key(row.handle) == key)
                // Removing another resource can move this row in the index without replacing it.
                check(storage.extract(key, 3, false, false).amount() == 3L)
                check(storage.insert(key, 3, false).isEmpty)
                check(view.key(row.handle) == null)
                val changes = flush()
                check(changes.size == 2 && changes.first().handle == row.handle && changes.first().amount == 0L)
                check(changes.last().key == key && changes.last().amount == 3L && changes.last().handle != row.handle)
            }
            host.retire()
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
            // Even an identical resource restored before the next batch is a new row.
            net.unifiedStorage.insert(row.key, 1, false)
            val stale = BdTransfer(generation, row.handle, BdOperation.TAKE, 1)
            check(host.command(BdCommands.transfer, stale).result is CommandFinal.Rejected)
            val second = flush()
            check(batches == listOf(true, false))
            check(second.single { it.handle == row.handle }.amount == 0L)
            val restored = second.single { it.key == row.key && it.amount == 1L }
            check(restored.handle != row.handle)
            check((first + second).map { it.key }.toSet() == keys.toSet() && flush().isEmpty())
            net.unifiedStorage.extract(row.key, 1, false, false)
            check(flush().single().let { it.handle == restored.handle && it.amount == 0L })
            net.unifiedStorage.insert(row.key, 1, false)
            check(flush().single().handle !in listOf(row.handle, restored.handle))
            check(host.command(BdCommands.transfer, stale).result is CommandFinal.Rejected)
            check(player.containerMenu.carried.isEmpty && net.unifiedStorage.getStackByKey(row.key).amount() == 1L)
            // Leave room for the tombstone but not its replacement in the current packet.
            first.drop(1).forEach { check(net.unifiedStorage.insert(it.key, 1, false).isEmpty) }
            val boundary = second.first { it.key != row.key }
            check(net.unifiedStorage.extract(boundary.key, 1, false, false).amount() == 1L)
            check(net.unifiedStorage.insert(boundary.key, 1, false).isEmpty)
            val full = flush()
            check(full.size == BdStock.LIMIT && batches.last() && full.last().handle == boundary.handle && full.last().amount == 0L)
            check(subscription.key(boundary.handle) == null)
            val tail = flush().single()
            check(!batches.last() && tail.key == boundary.key && tail.handle != boundary.handle && tail.amount == 1L)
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
