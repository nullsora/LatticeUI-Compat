package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.carried.CarriedLocationProviders
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.recipe.RecipeFillAmount
import com.nullsora.latticeui.api.commands.recipe.RecipeFillQuery
import com.nullsora.latticeui.api.commands.recipe.RecipeFillRequest
import com.nullsora.latticeui.api.commands.recipe.RecipeFillScope
import com.nullsora.latticeui.api.commands.recipe.RecipeFillStatus
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui.shared.actions.DynamicSlotTarget
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.bd.craft.canProject
import com.nullsora.latticeui_compat.integration.bd.craft.workbench
import com.nullsora.latticeui_compat.integration.bd.shared.BD_CRAFT
import com.nullsora.latticeui_compat.integration.bd.shared.BdCommands
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.ExtractPlan
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.InsertPlan
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.common.init.BDDataComponents
import com.wintercogs.beyonddimensions.common.init.BDItems
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.DisconnectionDetails
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import java.util.function.Consumer

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object BdCraftingGameTests {
    private const val TEMPLATE = "curios_accessories_empty"
    private const val BATCH = "compat_bd_craft"

    private fun expect(value: Boolean, message: String) {
        if (!value) throw GameTestAssertException(message)
    }

    private fun <T> DynamicInventoryTestHost.Result<T>.completed(): T = when (val final = result) {
        is CommandFinal.Completed -> final.reply
        is CommandFinal.Rejected -> throw GameTestAssertException("BD command rejected: $final")
    }

    private fun DimensionsNet.store(stack: ItemStack) {
        expect(unifiedStorage.insert(ItemStackKey(stack), stack.count.toLong(), false).amount() == 0L,
            "fixture stock must be accepted by the real network")
    }

    private fun DimensionsNet.count(stack: ItemStack) = unifiedStorage.getStackByKey(ItemStackKey(stack)).amount()

    private fun DynamicInventoryTestHost.group() = stock().dynamicGroups.single { it.moduleType == BD_CRAFT }
    private fun DynamicInventoryTestHost.target(key: String) = DynamicSlotTarget(BD_CRAFT, group().generation, key)
    private fun DynamicInventoryTestHost.ender(player: ServerPlayer): Long {
        player.inventory.setItem(12, ItemStack(Items.ENDER_CHEST))
        val grant = open(SourceAddress(CarriedLocationProviders.PLAYER_MAIN, 12))
        expect(grant.status == 0 && ready(grant), "the ender storage source must be granted and ready")
        return grant.token
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun nativeMenuAndTerminalUseTheSameGridWithOneResultAndOneReturn(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val grid = BdNativeGrid(player)
            val cells = grid.items()
            val log = ItemStack(Items.OAK_LOG)
            val terminal = ItemStack(BDItems.NET_TERMINAL_ITEM.get()).apply { set(BDDataComponents.NET_ID_DATA, net.id) }
            player.inventory.setItem(9, terminal)
            grid.openStorageOnly(net)
            expect(canProject(player.containerMenu), "a real menu without a mounted crafting widget is not an owner")
            player.closeContainer()
            for (source in listOf(null, terminal)) {
                grid.setPreference(returnToStorage = true, keep = true)
                val host = DynamicInventoryTestHost(player)
                BdTestNetworks.selectCraft(host, net)
                player.containerMenu.carried = log.copy()
                host.click(host.capture(host.target("in8")))
                val late = host.capture(host.target("out"))
                expect(workbench.items(player) === cells && cells[8].`is`(Items.OAK_LOG),
                    "the addon's input click must mutate the actual native attachment")
                host.retire()
                player.closeContainer()

                net.store(log)
                player.inventory.setItem(0, log.copy())
                grid.openCraft(net, source)
                val menu = player.containerMenu
                expect(workbench.nativeOwner(menu) && !canProject(menu) && grid.input(8).item === cells[8] &&
                    ItemStack.matches(grid.result().item, ItemStack(Items.OAK_PLANKS, 4)),
                    "the native base and terminal menus own the result even without page selection")
                host.click(late)
                expect(menu.carried.isEmpty && net.count(log) == 1L && cells[8].count == 1,
                    "a late projected result click cannot consume the native owner's sample")
                val planks = player.inventory.countItem(Items.OAK_PLANKS)
                fun take(): Boolean {
                    val output = grid.result().safeTake(4, 4, player)
                    return ItemStack.matches(output, ItemStack(Items.OAK_PLANKS, 4)) && player.inventory.add(output)
                }
                expect(take() && net.count(log) == 0L && player.inventory.countItem(Items.OAK_LOG) == 1 && cells[8].count == 1,
                    "native refill takes network stock first")
                expect(take() && player.inventory.countItem(Items.OAK_LOG) == 0 && cells[8].count == 1 &&
                    take() && cells.all { it.isEmpty } && player.inventory.countItem(Items.OAK_PLANKS) == planks + 12,
                    "native refill then takes player stock and finally the sample")

                grid.input(2).set(ItemStack(Items.EMERALD, 2))
                expect(grid.input(2).item === cells[2], "native writes are visible to the projected grid")
                player.closeContainer()
                val next = DynamicInventoryTestHost(player)
                BdTestNetworks.selectCraft(next, net)
                expect(next.group().slots.single { it.key == "in2" }.item.count == 2, "native keep survives the handoff")
                next.retire()
                player.closeContainer()
                grid.openCraft(net, source)
                val gem = ItemStack(Items.EMERALD)
                val before = net.count(gem)
                grid.setPreference(returnToStorage = true, keep = false)
                player.closeContainer()
                player.doCloseContainer()
                expect(cells.all { it.isEmpty } && net.count(gem) == before + 2 && player.inventory.countItem(Items.EMERALD) == 0,
                    "only the native owner returns its two emeralds")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun switchingNetworkAndReplacingTheAttachmentRetireOldTargets(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val a = players.create()
            val b = players.create()
            val first = BdTestNetworks.create(a)
            val other = BdTestNetworks.create(b)
            other.addPlayer(a.uuid)
            val host = DynamicInventoryTestHost(a)
            val peer = DynamicInventoryTestHost(b)
            val grid = BdNativeGrid(a)
            val old = grid.items()
            val paper = ItemStack(Items.SUGAR_CANE, 3)
            first.store(paper)
            other.store(paper)
            old[6] = ItemStack(Items.DIAMOND)
            BdNativeGrid(b).items()[6] = ItemStack(Items.EMERALD)
            val binding = BdTestNetworks.selectCraft(host, first)
            BdTestNetworks.selectCraft(peer, other)
            val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("paper"), RecipeFillAmount.SINGLE,
                RecipeFillScope(emptyList(), emptyList()))
            val commands = BdCommands.crafting
            fun preview() = RecipeFillRequest(query, requireNotNull(host.command(commands.preview, query).completed().ticket))
            val ticket = preview()
            val switched = BdTestNetworks.selectCraft(host, other)
            expect(host.command(commands.fill, ticket).result is CommandFinal.Rejected &&
                host.command(BdCommands.clear, binding).result is CommandFinal.Rejected &&
                first.count(paper) == 3L && other.count(paper) == 3L && grid.items() === old &&
                host.group().slots.single { it.key == "in6" }.item.`is`(Items.DIAMOND) &&
                peer.group().slots.single { it.key == "in6" }.item.`is`(Items.EMERALD),
                "switching retains only this player's grid, never the old network ticket")
            val current = preview()
            val click = host.capture(host.target("in6"))
            grid.replace()
            grid.setPreference(returnToStorage = true, keep = false)
            grid.items()[6] = ItemStack(Items.GOLD_INGOT)
            host.click(click)
            expect(host.group().slots.isEmpty() && a.containerMenu.carried.isEmpty &&
                host.command(commands.fill, current).result is CommandFinal.Rejected &&
                host.command(BdCommands.clear, switched).result is CommandFinal.Rejected,
                "the existing projection, ticket and binding must not follow a replacement attachment")
            a.closeContainer()
            expect(old[6].`is`(Items.DIAMOND) && grid.items()[6].`is`(Items.GOLD_INGOT) &&
                other.count(paper) == 3L && other.count(ItemStack(Items.GOLD_INGOT)) == 0L &&
                BdNativeGrid(b).items()[6].`is`(Items.EMERALD), "retirement cannot return a different grid")
            peer.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun realResultUsesOnlySelectedNetworkThenInventoryThenScopedExtra(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
                    ChestMenu.threeRows(id, inventory, SimpleContainer(27))
                }, Component.literal("BD shared grid fixture")))
                val menu = player.containerMenu
                val native = menu.slots.toList()
                val host = DynamicInventoryTestHost(player)
                val net = BdTestNetworks.create(player)
                val grid = BdNativeGrid(player).items()
                val log = ItemStack(Items.OAK_LOG).apply { set(DataComponents.CUSTOM_NAME, Component.literal("sample")) }
                val plain = ItemStack(Items.OAK_LOG)
                net.store(log)
                net.store(plain)
                player.inventory.setItem(0, plain.copy())
                player.inventory.setItem(1, log.copy())
                player.enderChestInventory.setItem(0, log.copy())
                val token = host.ender(player)
                BdTestNetworks.selectCraft(host, net)
                var events = 0
                val crafted = Consumer<PlayerEvent.ItemCraftedEvent> { event ->
                    if (event.entity === player && event.crafting.`is`(Items.OAK_PLANKS) &&
                        event.inventory.containerSize == 9 && event.inventory.getItem(8) === grid[8]) events++
                }
                NeoForge.EVENT_BUS.addListener(crafted)
                try {
                    menu.carried = log.copy()
                    host.click(host.capture(host.target("in8")))
                    val output = host.group().slots.single { it.key == "out" }
                    expect(grid.size == 9 && ItemStack.matches(grid[8], log) && menu.carried.isEmpty &&
                        ItemStack.matches(output.item, ItemStack(Items.OAK_PLANKS, 4)) && events == 0,
                        "input click updates the actual attachment and observes (but does not take) its result")
                    val target = host.target("out")
                    fun take() = host.click(host.capture(target, materialScope = listOf(token)))
                    take()
                    expect(net.count(log) == 0L && net.count(plain) == 1L && ItemStack.matches(grid[8], log) &&
                        ItemStack.matches(player.inventory.getItem(1), log) && player.enderChestInventory.getItem(0).count == 1,
                        "refill takes only the exact component variant from the network before inventory")
                    take()
                    expect(player.inventory.getItem(1).isEmpty && player.inventory.getItem(0).count == 1 &&
                        !grid[8].isEmpty && player.enderChestInventory.getItem(0).count == 1,
                        "the real player pool precedes extra storage")
                    take()
                    expect(player.enderChestInventory.getItem(0).isEmpty && ItemStack.matches(grid[8], log),
                        "a scoped extra can preserve the sample once the original pool runs out")
                    player.enderChestInventory.setItem(0, log.copy())
                    host.click(host.capture(target)) // Ready does not mean participating.
                    expect(grid[8].isEmpty && player.enderChestInventory.getItem(0).count == 1 &&
                        host.group().slots.single { it.key == "out" }.item.isEmpty &&
                        ItemStack.matches(menu.carried, ItemStack(Items.OAK_PLANKS, 16)) && events == 4 &&
                        player.recipeBook.contains(ResourceLocation.withDefaultNamespace("oak_planks")) &&
                        menu.slots.toList() == native, "four paid crafts fire native events and recipe awards with one cursor")
                } finally {
                    NeoForge.EVENT_BUS.unregister(crafted)
                    host.retire()
                }
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun shiftCakeReturnsBucketsToEmptyCellsOrTheSelectedNetwork(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player).items()
            listOf(Items.MILK_BUCKET, Items.MILK_BUCKET, Items.MILK_BUCKET,
                Items.SUGAR, Items.EGG, Items.SUGAR, Items.WHEAT, Items.WHEAT, Items.WHEAT)
                .forEachIndexed { i, item -> grid[i] = ItemStack(item) }
            net.store(ItemStack(Items.MILK_BUCKET))
            BdTestNetworks.selectCraft(host, net)
            host.click(host.capture(host.target("out"), type = ClickType.QUICK_MOVE))
            expect(player.inventory.countItem(Items.CAKE) == 1 && player.containerMenu.carried.isEmpty &&
                grid[0].`is`(Items.MILK_BUCKET) && grid[1].`is`(Items.BUCKET) && grid[2].`is`(Items.BUCKET) &&
                grid.drop(3).all { it.isEmpty } && net.count(ItemStack(Items.MILK_BUCKET)) == 0L &&
                net.count(ItemStack(Items.BUCKET)) == 1L, "Shift crafts one real cake and accounts for all three buckets")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun fillUsesHollowShapeRealSourcesRefundAndSingleUseTicket(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player)
            grid.setPreference(true, false)
            grid.items()[4] = ItemStack(Items.DIAMOND, 2)
            val plank = ItemStack(Items.OAK_PLANKS)
            player.inventory.setItem(0, plank.copyWithCount(2))
            net.store(plank.copyWithCount(10))
            player.enderChestInventory.setItem(0, plank.copyWithCount(4))
            val tokens = listOf(host.ender(player))
            BdTestNetworks.selectCraft(host, net)
            val commands = BdCommands.crafting
            val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("chest"), RecipeFillAmount.SINGLE,
                RecipeFillScope(tokens, tokens))
            val preview = host.command(commands.preview, query).completed()
            expect(preview.report.status == RecipeFillStatus.COMPLETE && grid.items()[4].count == 2 &&
                player.inventory.getItem(0).count == 2 && net.count(plank) == 10L, "simulation does not clear or reserve")
            val request = RecipeFillRequest(query, requireNotNull(preview.ticket))
            val single = host.command(commands.fill, request).completed()
            fun hollow(count: Int) = grid.items().withIndex().all { (i, stack) ->
                if (i == 4) stack.isEmpty else ItemStack.matches(stack, plank.copyWithCount(count))
            }
            expect(single.copies == 1 && hollow(1) && player.inventory.getItem(0).isEmpty && net.count(plank) == 4L &&
                player.enderChestInventory.getItem(0).count == 4 && net.count(ItemStack(Items.DIAMOND)) == 2L,
                "explicit fill takes player then network, routes displaced stock by BD preference and leaves the hole")
            expect(host.command(commands.fill, request).result is CommandFinal.Rejected && hollow(1) && net.count(plank) == 4L,
                "a replay cannot consume another layer")
            val max = query.copy(amount = RecipeFillAmount.MAXIMUM)
            val ticket = requireNotNull(host.command(commands.preview, max).completed().ticket)
            val filled = host.command(commands.fill, RecipeFillRequest(max, ticket)).completed()
            expect(filled.copies == 2 && hollow(2) && net.count(plank) == 0L && player.enderChestInventory.getItem(0).isEmpty &&
                host.group().slots.single { it.key == "out" }.item.`is`(Items.CHEST) && player.containerMenu.carried.isEmpty &&
                player.inventory.countItem(Items.CHEST) == 0, "maximum uses the scoped extra but leaves the result unclaimed")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun partialFillHonorsRuleDeletionAndDropsOnlyRejectedOverflow(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player)
            grid.setPreference(true, false)
            val deleted = ItemStack(Items.AMETHYST_SHARD, 3)
            val refused = ItemStack(Items.QUARTZ, 5).apply { set(DataComponents.CUSTOM_NAME, Component.literal(player.scoreboardName)) }
            grid.items()[0] = deleted.copy()
            grid.items()[8] = refused.copy()
            player.inventory.items.indices.forEach { player.inventory.setItem(it, ItemStack(Items.STONE, 64)) }
            net.store(ItemStack(Items.OAK_PLANKS))
            BdTestNetworks.selectCraft(host, net)
            val deleteId = ResourceLocation.parse("latticeui_compat:fixture_craft_discard")
            val refuseId = ResourceLocation.parse("latticeui_compat:fixture_craft_reject")
            var commits = 0
            UnifiedStorageRules.insert(deleteId, ItemStackKey(deleted), { request ->
                if (request.net() !== net) null else InsertPlan.discard().onCommit { _, _ -> commits++ }
            }, UnifiedStorageRules.first())
            try {
                UnifiedStorageRules.insert(refuseId, ItemStackKey(refused), { request ->
                    if (request.net() !== net) null else InsertPlan.reject()
                }, UnifiedStorageRules.first())
                val commands = BdCommands.crafting
                val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("stick"), RecipeFillAmount.SINGLE,
                    RecipeFillScope(emptyList(), emptyList()))
                val preview = host.command(commands.preview, query).completed()
                expect(preview.report.status == RecipeFillStatus.PARTIAL && commits == 0, "partial preview never commits rules")
                val result = host.command(commands.fill, RecipeFillRequest(query, requireNotNull(preview.ticket))).completed()
                val drops = player.serverLevel().getEntitiesOfClass(ItemEntity::class.java, player.boundingBox.inflate(8.0))
                expect(result.status == RecipeFillStatus.PARTIAL && result.filledInputs == 1 &&
                    grid.items().single { !it.isEmpty }.`is`(Items.OAK_PLANKS) && commits == 1 &&
                    net.count(deleted) == 0L && net.count(refused) == 0L &&
                    drops.single { ItemStack.isSameItemSameComponents(it.item, refused) }.item.count == 5,
                    "the network legally consumes one displaced stack; only the rejected stack overflows the full inventory")
            } finally {
                UnifiedStorageRules.removeInsert(refuseId)
                UnifiedStorageRules.removeInsert(deleteId)
                host.retire()
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun closingInNetworkCommitReturnsBothWithdrawalsWithoutPlacingOrReplaying(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player)
            grid.setPreference(true, false)
            val coal = ItemStack(Items.COAL)
            net.store(coal)
            player.inventory.setItem(3, ItemStack(Items.STICK))
            BdTestNetworks.selectCraft(host, net)
            val rule = ResourceLocation.parse("latticeui_compat:fixture_close_during_fill")
            var commits = 0
            var stickWithdrawn = false
            UnifiedStorageRules.extract(rule, ItemStackKey(coal), { request ->
                if (request.net() !== net) null else ExtractPlan.allow().onCommit { _, _ ->
                    commits++
                    stickWithdrawn = player.inventory.countItem(Items.STICK) == 0
                    player.closeContainer()
                }
            }, UnifiedStorageRules.first())
            try {
                val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("torch"), RecipeFillAmount.SINGLE,
                    RecipeFillScope(emptyList(), emptyList()))
                val commands = BdCommands.crafting
                val preview = host.command(commands.preview, query).completed()
                expect(commits == 0 && preview.report.status == RecipeFillStatus.COMPLETE, "preview is read-only")
                val request = RecipeFillRequest(query, requireNotNull(preview.ticket))
                expect(host.command(commands.fill, request).result is CommandFinal.Rejected && stickWithdrawn,
                    "network commit closed the host after the player's withdrawal")
                expect(host.command(commands.fill, request).result is CommandFinal.Rejected && commits == 1 &&
                    grid.items().all { it.isEmpty } && player.inventory.countItem(Items.STICK) == 1 &&
                    player.inventory.countItem(Items.COAL) == 1 && net.count(coal) == 0L,
                    "both measured withdrawals return to the player once, never to a retired target")
            } finally {
                UnifiedStorageRules.removeExtract(rule)
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun nativePageRetiresAccessButOnlyActualMenuCloseSettlesTheSharedGrid(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
                    ChestMenu.threeRows(id, inventory, SimpleContainer(27))
                }, Component.literal("BD native page fixture")))
                val menu = player.containerMenu
                val net = BdTestNetworks.create(player)
                val grid = BdNativeGrid(player)
                grid.setPreference(true, false)
                val gem = ItemStack(Items.EMERALD, 5)
                grid.items()[0] = gem.copy()
                val first = DynamicInventoryTestHost(player)
                val old = BdTestNetworks.selectCraft(first, net)
                val storage = BdTestNetworks.selectStorage(player, first, net)
                first.retire()
                expect(!storage.valid() && player.containerMenu === menu &&
                    ItemStack.matches(grid.items()[0], gem) && net.count(gem) == 0L,
                    "opening the child page only retires presentation and subscriptions")
                val returned = DynamicInventoryTestHost(player)
                returned.expand(BD_CRAFT).completed()
                expect(returned.group().slots.isEmpty() &&
                    returned.command(BdCommands.clear, old).result is CommandFinal.Rejected,
                    "the same Menu still needs a fresh selection")
                if (overlay) {
                    expect(BdTestNetworks.selectCraft(returned, net) != old && returned.group().slots.size == 10,
                        "requalification installs a new generation")
                }
                returned.retire()
                expect(ItemStack.matches(grid.items()[0], gem), "second page retirement is also inert")
                player.closeContainer()
                expect(grid.items().all { it.isEmpty } && net.count(gem) == 5L && player.inventory.countItem(Items.EMERALD) == 0,
                    "real close settles once, even without a second selection")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun revokedMembershipRejectsPreviewTicketAndNeverRetargetsClose(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val primary = BdTestNetworks.create(player)
            val selected = BdTestNetworks.create(players.create())
            selected.addPlayer(player.uuid)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player)
            grid.setPreference(true, false)
            val gem = ItemStack(Items.DIAMOND, 2)
            val cane = ItemStack(Items.SUGAR_CANE, 3)
            grid.items()[0] = gem.copy()
            selected.store(cane)
            primary.store(cane)
            BdTestNetworks.selectCraft(host, selected)
            val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("paper"), RecipeFillAmount.SINGLE,
                RecipeFillScope(emptyList(), emptyList()))
            val commands = BdCommands.crafting
            val ticket = requireNotNull(host.command(commands.preview, query).completed().ticket)
            selected.removePlayer(player.uuid)
            expect(host.command(commands.fill, RecipeFillRequest(query, ticket)).result is CommandFinal.Rejected &&
                host.group().slots.isEmpty() && ItemStack.matches(grid.items()[0], gem) &&
                primary.count(cane) == 3L && selected.count(cane) == 3L,
                "revocation retires the exact target without borrowing a different network")
            host.retire()
            player.closeContainer()
            expect(grid.items().all { it.isEmpty } && player.inventory.countItem(Items.DIAMOND) == 2 &&
                primary.count(gem) == 0L && selected.count(gem) == 0L, "invalid close falls back to the player only")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun unboundTerminalCannotUseAnotherProofForClearOrClose(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val selected = BdTestNetworks.create(players.create())
            val terminal = ItemStack(BDItems.NET_TERMINAL_ITEM.get()).apply { set(BDDataComponents.NET_ID_DATA, selected.id) }
            player.inventory.setItem(40, terminal)
            val host = DynamicInventoryTestHost(player)
            host.expand(BD_CRAFT).completed()
            val choice = host.command(BdCommands.choices(BD_CRAFT), 0).completed().single()
            val generation = BdTestNetworks.bind(host, BD_CRAFT, choice.preference)
            val grid = BdNativeGrid(player)
            grid.setPreference(returnToStorage = true, keep = false)
            val gem = ItemStack(Items.DIAMOND, 3)
            grid.items()[5] = gem.copy()
            val click = host.capture(host.target("in5"))
            terminal.remove(BDDataComponents.NET_ID_DATA)
            terminal.set(BDDataComponents.NET_ID_DATA, selected.id)
            selected.addPlayer(player.uuid)
            host.click(click)
            expect(host.group().slots.isEmpty() && host.command(BdCommands.clear, generation).result is CommandFinal.Rejected &&
                player.containerMenu.carried.isEmpty && ItemStack.matches(grid.items()[5], gem),
                "rebinding and subsequent membership cannot replace a revoked terminal proof")
            player.closeContainer()
            expect(grid.items().all { it.isEmpty } && selected.count(gem) == 0L && player.inventory.countItem(Items.DIAMOND) == 3,
                "the retired terminal's close may return to the player but not to a newly accessible network")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun preferenceMatrixSettlesOnceInEitherCloseOrder(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val grid = BdNativeGrid(player)
            val gem = ItemStack(Items.EMERALD)
            val both = listOf(false, true)
            for (keep in both) for (toNetwork in both) for (retireFirst in both) {
                val stored = net.count(gem)
                val carried = player.inventory.countItem(Items.EMERALD)
                val host = DynamicInventoryTestHost(player)
                BdTestNetworks.selectCraft(host, net)
                grid.setPreference(returnToStorage = toNetwork, keep = keep)
                grid.items()[3] = gem.copyWithCount(3)
                if (retireFirst) host.retire()
                player.closeContainer()
                if (!retireFirst) host.retire()
                player.doCloseContainer()
                expect(grid.items().sumOf { it.count } == (if (keep) 3 else 0) &&
                    net.count(gem) == stored + (if (!keep && toNetwork) 3 else 0) &&
                    player.inventory.countItem(Items.EMERALD) == carried + (if (!keep && !toNetwork) 3 else 0),
                    "incorrect close: keep=$keep returnToStorage=$toNetwork retireFirst=$retireFirst")
                if (keep) {
                    val reopened = DynamicInventoryTestHost(player)
                    val generation = BdTestNetworks.selectCraft(reopened, net)
                    expect(reopened.command(BdCommands.clear, generation).completed(), "explicit clear overrides keep")
                    player.closeContainer()
                }
                expect(grid.items().all { it.isEmpty } && net.count(gem) == stored + (if (toNetwork) 3 else 0) &&
                    player.inventory.countItem(Items.EMERALD) == carried + (if (toNetwork) 0 else 3),
                    "exactly one authorized return, independent of close order")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun returnRevalidatesMembershipBetweenCellsEvenAfterRejoin(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val selected = BdTestNetworks.create(players.create())
            selected.addPlayer(player.uuid)
            val host = DynamicInventoryTestHost(player)
            val grid = BdNativeGrid(player)
            val gem = ItemStack(Items.DIAMOND)
            grid.setPreference(returnToStorage = true, keep = false)
            grid.items()[0] = gem.copyWithCount(2)
            grid.items()[8] = gem.copyWithCount(5)
            BdTestNetworks.selectCraft(host, selected)
            val id = ResourceLocation.parse("latticeui_compat:fixture_revoke_during_return")
            var commits = 0
            var detached = false
            UnifiedStorageRules.insert(id, ItemStackKey(gem), { request ->
                if (request.net() !== selected) null else InsertPlan.store().onCommit { _, _ ->
                    commits++
                    detached = grid.items()[0].isEmpty && grid.items()[8].count == 5
                    selected.removePlayer(player.uuid)
                    selected.addPlayer(player.uuid)
                }
            }, UnifiedStorageRules.first())
            try {
                player.closeContainer()
                player.doCloseContainer()
                expect(detached && commits == 1 && selected.count(gem) == 2L &&
                    player.inventory.countItem(Items.DIAMOND) == 5 && grid.items().all { it.isEmpty },
                    "only the detached first cell can use the original membership")
            } finally {
                UnifiedStorageRules.removeInsert(id)
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun closingDuringRefillFinishesOnePaidCraftBeforeReturningTheSample(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val grid = BdNativeGrid(player)
            val log = ItemStack(Items.OAK_LOG)
            grid.setPreference(returnToStorage = false, keep = false)
            grid.items()[8] = log.copy()
            net.store(log)
            val host = DynamicInventoryTestHost(player)
            BdTestNetworks.selectCraft(host, net)
            val request = host.capture(host.target("out"), type = ClickType.QUICK_MOVE)
            val id = ResourceLocation.parse("latticeui_compat:fixture_close_during_refill")
            var commits = 0
            var stillPaying = false
            UnifiedStorageRules.extract(id, ItemStackKey(log), { request ->
                if (request.net() !== net) null else ExtractPlan.allow().onCommit { _, _ ->
                    commits++
                    player.closeContainer()
                    stillPaying = ItemStack.matches(grid.items()[8], log)
                }
            }, UnifiedStorageRules.first())
            try {
                host.click(request)
                host.click(request)
                player.doCloseContainer()
                expect(stillPaying && commits == 1 && grid.items().all { it.isEmpty } && net.count(log) == 0L &&
                    player.inventory.countItem(Items.OAK_LOG) == 1 && player.inventory.countItem(Items.OAK_PLANKS) == 4 &&
                    player.containerMenu.carried.isEmpty, "one network payment, one sample returned and no replay")
            } finally {
                UnifiedStorageRules.removeExtract(id)
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun disconnectKeepsTheSavedAttachmentUntilTheReconnectedPlayerCloses(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val old = players.create()
            val net = BdTestNetworks.create(old)
            val gem = ItemStack(Items.EMERALD, 7)
            val saved = BdNativeGrid(old)
            saved.setPreference(returnToStorage = true, keep = false)
            saved.items()[5] = gem.copy()
            val first = DynamicInventoryTestHost(old)
            val generation = BdTestNetworks.selectCraft(first, net)
            old.connection.onDisconnect(DisconnectionDetails(Component.literal("BD shared grid disconnect")))
            old.doCloseContainer()
            expect(old.hasDisconnected() && net.count(gem) == 0L && old.inventory.countItem(Items.EMERALD) == 0,
                "no close return after player data was saved")
            val player = players.create(old.gameProfile)
            val loaded = BdNativeGrid(player)
            expect(loaded.items() !== saved.items() && ItemStack.matches(loaded.items()[5], gem) &&
                player.inventory.countItem(Items.EMERALD) == 0, "only the persisted grid owns the seven emeralds")
            val host = DynamicInventoryTestHost(player)
            BdTestNetworks.selectCraft(host, net)
            expect(host.command(BdCommands.clear, generation).result is CommandFinal.Rejected,
                "the old connection's credentials cannot clear the loaded attachment")
            player.closeContainer()
            player.doCloseContainer()
            expect(loaded.items().all { it.isEmpty } && net.count(gem) == 7L && player.inventory.countItem(Items.EMERALD) == 0,
                "the new connection settles the saved stack once")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun keepCollapseClearAndNormalHostCloseShareExactlyNineCells(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val net = BdTestNetworks.create(player)
            val grid = BdNativeGrid(player)
            val gem = ItemStack(Items.EMERALD)
            grid.items()[3] = gem.copyWithCount(5)
            grid.setPreference(true, true)
            val first = DynamicInventoryTestHost(player)
            val old = BdTestNetworks.selectCraft(first, net)
            first.expand(BD_CRAFT, false).completed()
            expect(grid.items()[3].count == 5 && net.count(gem) == 0L, "view collapse must not clear the shared grid")
            first.retire()
            player.closeContainer()
            expect(grid.items()[3].count == 5 && net.count(gem) == 0L, "keep applies to the whole host")
            val second = DynamicInventoryTestHost(player)
            val current = BdTestNetworks.selectCraft(second, net)
            expect(second.command(BdCommands.clear, old).result is CommandFinal.Rejected && grid.items()[3].count == 5,
                "a retired binding cannot clear the new host's stock")
            expect(second.command(BdCommands.clear, current).completed() && grid.items().all { it.isEmpty } &&
                net.count(gem) == 5L, "explicit clear honors network-first even with keep enabled")
            grid.setPreference(false, false)
            grid.items()[6] = gem.copyWithCount(3)
            second.expand(BD_CRAFT, false).completed()
            expect(grid.items()[6].count == 3, "even with keep disabled, hiding a view does not close the host")
            second.retire()
            player.closeContainer()
            expect(grid.items().all { it.isEmpty } && net.count(gem) == 5L && player.inventory.countItem(Items.EMERALD) == 3,
                "normal close after collapse uses the latest player-first policy once")
        }
        helper.succeed()
    }
}
