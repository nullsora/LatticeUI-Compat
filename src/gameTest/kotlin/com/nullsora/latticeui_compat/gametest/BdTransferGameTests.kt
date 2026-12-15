package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui_compat.integration.bd.shared.BdOperation
import com.nullsora.latticeui_compat.integration.bd.storage.BdTransfers
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.ExtractPlan
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.InsertPlan
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.common.menu.widget.slot.ItemCapInteractionBlackList
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluids
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.energy.ComponentEnergyStorage
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.items.ComponentItemHandler

/** GameTest-only NeoForge component capabilities; neither fixture is present in the released mod. */
@EventBusSubscriber(modid = "latticeui_compat", bus = EventBusSubscriber.Bus.MOD)
object BdTransferCapabilities {
    @SubscribeEvent
    fun register(event: RegisterCapabilitiesEvent) {
        event.registerItem(Capabilities.EnergyStorage.ITEM, { stack, _ ->
            ComponentEnergyStorage(stack, DataComponents.REPAIR_COST, 150, 50)
        }, Items.LIGHTNING_ROD)
        event.registerItem(Capabilities.ItemHandler.ITEM, { stack, _ ->
            ComponentItemHandler(stack, DataComponents.CONTAINER, 2)
        }, Items.BRICK)
    }
}

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object BdTransferGameTests {
    private const val TEMPLATE = "curios_accessories_empty"
    private const val BATCH = "compat_bd_transfers"

    private class Session(val player: ServerPlayer) {
        val net = BdTestNetworks.create(player)
        val storage = net.unifiedStorage
        val menu = player.containerMenu
        val inventory = player.inventory.also { it.clearContent() }
        private val lease = BdTestNetworks.selectStorage(player, DynamicInventoryTestHost(player), net)
        fun stock(key: IStackKey<*>) = storage.getStackByKey(key).amount()
        fun move(action: BdOperation, key: IStackKey<*>? = null, amount: Long = Long.MAX_VALUE) =
            BdTransfers.execute(player, lease, key, action, amount)
    }

    private fun expect(condition: Boolean, message: String) {
        if (!condition) throw GameTestAssertException(message)
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun quantitiesAndBulkMovesUseOnlyTheActualPlayerSlots(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val chest = SimpleContainer(27)
            chest.setItem(0, ItemStack(Items.APPLE, 9))
            player.openMenu(SimpleMenuProvider({ id, inv, _ -> ChestMenu.threeRows(id, inv, chest) },
                Component.literal("BD overlay")))
            with(Session(player)) {
                val apple = ItemStackKey(ItemStack(Items.APPLE))
                storage.slotCapacity = 73
                menu.carried = ItemStack(Items.APPLE, 64)
                expect(move(BdOperation.PUT, amount = 60) == 60L && menu.carried.count == 4, "bounded cursor deposit")
                menu.carried = ItemStack(Items.APPLE, 22)
                expect(move(BdOperation.PUT) == 13L && menu.carried.count == 9 && stock(apple) == 73L,
                    "return the refused remainder instead of trusting the requested count")
                expect(move(BdOperation.TAKE, apple) == 0L && move(BdOperation.PUT, apple) == 0L,
                    "never replace a nonempty cursor or treat a key as a deposit")
                menu.carried = ItemStack.EMPTY
                expect(move(BdOperation.TAKE_HALF, apple) == 32L && menu.carried.count == 32, "half of one stack")
                inventory.setItem(9, ItemStack(Items.APPLE, 6))
                inventory.setItem(0, ItemStack(Items.APPLE, 4))
                inventory.setItem(10, ItemStack(Items.APPLE, 2).apply {
                    set(DataComponents.CUSTOM_NAME, Component.literal("distinct"))
                })
                inventory.setItem(40, ItemStack(Items.APPLE, 5))
                expect(move(BdOperation.PUT_SAME) == 10L && menu.carried.count == 32 && inventory.getItem(10).count == 2,
                    "same includes hotbar and main, compares components and leaves the cursor alone")
                inventory.setItem(1, ItemStack(Items.POTATO, 3))
                expect(move(BdOperation.PUT_MAIN) == 2L && inventory.getItem(1).count == 3, "main excludes hotbar")
                expect(move(BdOperation.PUT_HOTBAR) == 3L && inventory.getItem(40).count == 5 && chest.getItem(0).count == 9,
                    "never visit equipment, offhand or other host stock")
                storage.slotCapacity = 300
                storage.insert(apple, 100, false)
                expect(move(BdOperation.QUICK_MOVE, apple) == 64L && move(BdOperation.TAKE_ALL, apple, 80) == 80L &&
                    inventory.items.sumOf { if (it.`is`(Items.APPLE)) it.count else 0 } == 144 && stock(apple) == 7L,
                    "one stack versus a bounded multi-stack withdrawal")
                inventory.items.indices.forEach { inventory.setItem(it, ItemStack(Items.STONE, 64)) }
                expect(move(BdOperation.TAKE_ALL, apple) == 0L && stock(apple) == 7L, "no room means no charge")
                menu.carried = ItemStack.EMPTY
                expect(move(BdOperation.TAKE_HALF, apple) == 4L && move(BdOperation.PUT, amount = 0) == 0L,
                    "round up half of actual stock and refuse invalid amounts")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun rulesChargeOnlyAcceptedUnitsAndCommitOnce(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            with(Session(players.create())) {
                val key = ItemStackKey(ItemStack(Items.EMERALD))
                val energy = EnergyStackKey.INSTANCE
                val id = ResourceLocation.parse("latticeui_compat:fixture_transfer_fee")
                var commits = 0
                storage.insert(energy, 15, false)
                UnifiedStorageRules.insert(id, key, { request ->
                    if (request.net() !== net) null else InsertPlan.store().take(energy, 3).onCommit { _, _ -> commits++ }
                }, UnifiedStorageRules.first())
                try {
                    UnifiedStorageRules.extract(id, key, { request ->
                        if (request.net() !== net) null else ExtractPlan.allow().take(energy, 1).onCommit { _, _ -> commits++ }
                    }, UnifiedStorageRules.first())
                    try {
                        inventory.setItem(9, ItemStack(Items.EMERALD, 9))
                        expect(move(BdOperation.PUT_MAIN) == 5L && inventory.getItem(9).count == 4 &&
                            stock(energy) == 0L && stock(key) == 5L && commits == 1, "simulation never charges")
                        expect(move(BdOperation.TAKE, key) == 0L && menu.carried.isEmpty && commits == 1,
                            "unaffordable extraction must fail without changes")
                        storage.insert(energy, 2, false)
                        expect(move(BdOperation.TAKE, key, 4) == 2L && stock(energy) == 0L && stock(key) == 3L &&
                            menu.carried.count == 2 && commits == 2, "extract exactly the paid quantity")
                    } finally {
                        UnifiedStorageRules.removeExtract(id)
                    }
                } finally {
                    UnifiedStorageRules.removeInsert(id)
                }
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun bucketsReplaceTheCursorAndRequireAWholeUnit(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            with(Session(players.create())) {
                val water = FluidStackKey(FluidStack(Fluids.WATER, 1))
                val bucket = ItemStackKey(ItemStack(Items.BUCKET))
                storage.insert(water, 3500, false)
                menu.carried = ItemStack(Items.BUCKET, 2)
                expect(move(BdOperation.FILL, water, 999) == 0L && menu.carried.count == 2 && stock(water) == 3500L,
                    "do not extract a partial bucket")
                expect(move(BdOperation.FILL_ALL, water) == 2000L && menu.carried.`is`(Items.WATER_BUCKET) &&
                    inventory.items.count { it.`is`(Items.WATER_BUCKET) } == 1 && stock(water) == 1500L,
                    "the first filled container returns to inventory and the last replaces the cursor")
                storage.slotCapacity = 2499
                expect(move(BdOperation.DRAIN) == 0L && menu.carried.`is`(Items.WATER_BUCKET) && stock(water) == 1500L,
                    "capacity for 999 mB does not empty a bucket")
                storage.slotCapacity = 2500
                expect(move(BdOperation.DRAIN) == 1000L && menu.carried.`is`(Items.BUCKET) && stock(water) == 2500L,
                    "draining returns the actual empty container")
                expect(move(BdOperation.QUICK_MOVE, water) == 0L, "quick move requires a bucket in the network")
                storage.insert(bucket, 3, false)
                expect(move(BdOperation.TAKE_ALL, water) == 2000L && stock(bucket) == 1L && stock(water) == 500L &&
                    inventory.items.count { it.`is`(Items.WATER_BUCKET) } == 3, "charge both network resources per bucket")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun componentContainersObeyTransferRatesAndBlacklist(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            with(Session(players.create())) {
                val energy = EnergyStackKey.INSTANCE
                val initial = 5_000_000_000L
                storage.insert(energy, initial, false)
                menu.carried = ItemStack(Items.LIGHTNING_ROD)
                fun charge() = menu.carried.getCapability(Capabilities.EnergyStorage.ITEM)?.energyStored
                expect(move(BdOperation.FILL, energy, 42) == 42L && charge() == 42, "specified FE amount")
                expect(move(BdOperation.FILL, energy) == 50L && charge() == 92, "honor one-round receive rate")
                expect(move(BdOperation.FILL_ALL, energy) == 58L && charge() == 150 && stock(energy) == initial - 150,
                    "repeat only to real capacity without narrowing network counts")
                expect(move(BdOperation.DRAIN, amount = 33) == 33L && charge() == 117 &&
                    move(BdOperation.DRAIN_ALL) == 117L && charge() == 0 && stock(energy) == initial,
                    "extract limits and actual FE remainder")
                val item = ItemStackKey(ItemStack(Items.POTATO))
                storage.insert(item, 90, false)
                menu.carried = ItemStack(Items.BRICK)
                expect(ItemCapInteractionBlackList.addToBlackList(Items.BRICK), "test container is initially allowed")
                try {
                    expect(move(BdOperation.FILL, item) == 0L && stock(item) == 90L, "BD blacklist is authoritative")
                } finally {
                    ItemCapInteractionBlackList.removeFromBlackList(Items.BRICK)
                }
                expect(move(BdOperation.FILL_ALL, item) == 90L && stock(item) == 0L &&
                    menu.carried.getCapability(Capabilities.ItemHandler.ITEM)?.getStackInSlot(1)?.count == 26,
                    "real component-backed container spans multiple slots")
                expect(move(BdOperation.DRAIN) == 64L && move(BdOperation.DRAIN_ALL) == 26L && stock(item) == 90L,
                    "drain one stack, then all remaining slots")
            }
        }
        helper.succeed()
    }
}
