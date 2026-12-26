package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.carried.CarriedLocationProviders
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.recipe.RecipeFillAmount
import com.nullsora.latticeui.api.commands.recipe.RecipeFillCommands
import com.nullsora.latticeui.api.commands.recipe.RecipeFillQuery
import com.nullsora.latticeui.api.commands.recipe.RecipeFillRequest
import com.nullsora.latticeui.api.commands.recipe.RecipeFillScope
import com.nullsora.latticeui.api.commands.recipe.RecipeFillStatus
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui.shared.carried.CarriedAccessModel
import com.nullsora.latticeui.shared.carried.CarriedExtensionStock
import com.nullsora.latticeui.shared.carried.CarriedKind
import com.nullsora.latticeui.shared.carried.CarriedSlotRole
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.InventorySelection
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackIntegration
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_FAMILY
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackCommands
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackPage
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackStock
import com.nullsora.latticeui_compat.integration.backpack.shared.ToggleBackpackUpgrade
import com.nullsora.latticeui_compat.integration.backpack.shared.storageKey
import com.nullsora.latticeui_compat.integration.backpack.shared.upgradeKey
import com.nullsora.latticeui_compat.integration.backpack.target.BackpackSort
import com.nullsora.latticeui_compat.integration.backpack.target.BackpackTarget
import com.nullsora.latticeui_compat.integration.backpack.target.NativeBackpackAccess
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosCarriedLocations
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.fml.ModList
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackSettingsContainerMenu
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModItems
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents
import net.p3pp3rf1y.sophisticatedcore.settings.memory.MemorySettingsCategory
import net.p3pp3rf1y.sophisticatedcore.settings.nosort.NoSortSettingsCategory
import net.p3pp3rf1y.sophisticatedcore.upgrades.compacting.CompactingUpgradeWrapper
import net.p3pp3rf1y.sophisticatedcore.upgrades.voiding.VoidType
import net.p3pp3rf1y.sophisticatedcore.upgrades.voiding.VoidUpgradeWrapper
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.type.capability.ICurio
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.inventory.CurioStacksHandler
import java.util.function.IntConsumer

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object SophisticatedBackpackGameTests {
    private const val TEMPLATE = "curios_accessories_empty"
    private const val BATCH = "compat_backpacks"

    private fun expect(condition: Boolean, message: String) {
        if (!condition) throw GameTestAssertException(message)
    }

    private fun main(index: Int) = SourceAddress(CarriedLocationProviders.PLAYER_MAIN, index)

    private fun <T> DynamicInventoryTestHost.Result<T>.completed() = when (val final = result) {
        is CommandFinal.Completed -> final.reply
        is CommandFinal.Rejected -> throw GameTestAssertException("Expected recipe command completion, got $final")
    }

    private fun useChest(player: ServerPlayer) {
        player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
            ChestMenu.threeRows(id, inventory, SimpleContainer(27))
        }, Component.literal("Backpack shared-overlay fixture")))
        expect(player.containerMenu is ChestMenu, "the shared-overlay host is a real chest menu")
    }

    private fun DynamicInventoryTestHost.openReady(source: SourceAddress): CarriedAccessModel.State {
        val grant = open(source)
        expect(grant.status == 0 && grant.kind == CarriedKind.EXTENSION && grant.descriptor?.family == BACKPACK_FAMILY,
            "real backpack must reserve from $source, got status ${grant.status}")
        expect(ready(grant), "real backpack must become ready from $source")
        return grant
    }

    private fun DynamicInventoryTestHost.stock(grant: CarriedAccessModel.State): CarriedExtensionStock {
        val bank = stock().banks.single { it.token == grant.token }
        expect(bank.items.isEmpty(), "backpack never acquires a fixed native bank")
        return requireNotNull(bank.extension).also {
            expect(it.generation > 0, "real backpack must publish current storage and management targets")
        }
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun actualBackpackSlotsAndUpgradesShareTheNativeCursorInBothHosts(helper: GameTestHelper) {
        val versions = BackpackVersions.installed(ModList.get()::getModFileById)
        expect(BackpackVersions.SELECTION.matches(versions) && BackpackIntegration.registered,
            "Backpack Mixin selection and registration must match $versions")
        expect(NativeBackpackAccess.TrackedMenu::class.java.isAssignableFrom(BackpackContainer::class.java) &&
            NativeBackpackAccess.TrackedMenu::class.java.isAssignableFrom(BackpackSettingsContainerMenu::class.java),
            "both native menu constructors must be guarded for $versions")
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) useChest(player)
                val menu = player.containerMenu
                val nativeSlots = menu.slots.toList()
                val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
                player.inventory.setItem(9, backpack)
                val host = DynamicInventoryTestHost(player)
                val grant = host.open(main(9))
                expect(grant.status == 0, "normal uninitialized backpack can reserve")
                expect(!backpack.has(ModCoreDataComponents.STORAGE_UUID), "reservation does not initialize saved contents")
                expect(host.ready(grant), "Ready initializes actual upstream contents")
                val original = host.stock(grant)
                val wrapper = BackpackWrapper.fromStack(backpack)
                expect(wrapper.inventoryHandler is BackpackSort.BatchingInventory &&
                    wrapper.inventoryHandler.slotTracker is BackpackSort.BatchingTracker,
                    "real storage and tracker must both batch sort writes for $versions")
                val storage = original.slots.filter { it.role == CarriedSlotRole.STORAGE }
                expect(storage.size == wrapper.inventoryHandler.slots && storage.size > 27, "full upstream capacity is reported")
                val upgrade = original.target(grant.token, upgradeKey(0))
                menu.carried = ItemStack(ModItems.STACK_UPGRADE_TIER_1.get())
                host.click(host.capture(upgrade))
                expect(menu.carried.isEmpty && wrapper.upgradeHandler.getStackInSlot(0).`is`(ModItems.STACK_UPGRADE_TIER_1.get()),
                    "the actual stack upgrade is installed by a host click")
                val grown = host.stock(grant)
                expect(grown.generation != original.generation, "changed limits retire old slot/command generation")
                val old = original.target(grant.token, storageKey(0))
                menu.carried = ItemStack(Items.APPLE, 100)
                val rejected = host.click(host.capture(old))
                expect(rejected.status != 0 && menu.carried.count == 100 && wrapper.inventoryHandler.getStackInSlot(0).isEmpty,
                    "an old generation spends no cursor even with a fresh outer request")
                val cell = grown.target(grant.token, storageKey(0))
                val deposited = host.click(host.capture(cell))
                expect(deposited.stock.banks.single().extension?.slots?.first()?.slot?.item?.count == 100 &&
                    menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 100,
                    "real stock and round-tripped receipt preserve the full large stack")
                host.click(host.capture(grown.target(grant.token, upgradeKey(0))))
                expect(menu.carried.isEmpty && wrapper.upgradeHandler.getStackInSlot(0).`is`(ModItems.STACK_UPGRADE_TIER_1.get()) &&
                    wrapper.inventoryHandler.getStackInSlot(0).count == 100, "native limit rejects a lossy upgrade removal")
                host.click(host.capture(cell, button = 1))
                expect(menu.carried.count == 32 && wrapper.inventoryHandler.getStackInSlot(0).count == 68,
                    "right-click splits one ordinary stack from larger real backpack stock")
                host.click(host.capture(cell))
                expect(menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 100,
                    "rejoining the split uses the upgraded slot limit")
                player.inventory.setItem(0, ItemStack(Items.CARROT))
                host.click(host.capture(cell, type = ClickType.SWAP))
                expect(player.inventory.getItem(0).`is`(Items.CARROT) && wrapper.inventoryHandler.getStackInSlot(0).count == 100,
                    "number-key exchange rejects an oversized stack when the hotbar slot is occupied")
                player.inventory.setItem(0, ItemStack.EMPTY)
                host.click(host.capture(cell, type = ClickType.SWAP))
                expect(player.inventory.getItem(0).count == 64 && wrapper.inventoryHandler.getStackInSlot(0).count == 36,
                    "number-key extraction takes a normal stack and preserves the excess")
                host.click(host.capture(cell, type = ClickType.QUICK_MOVE))
                expect(wrapper.inventoryHandler.getStackInSlot(0).isEmpty &&
                    player.inventory.items.filter { it.`is`(Items.APPLE) }.sumOf { it.count } == 100,
                    "shift transfer does not truncate the large stack")
                wrapper.inventoryHandler.setStackInSlot(0, ItemStack(Items.IRON_INGOT, 100))
                wrapper.inventoryHandler.setStackInSlot(1, ItemStack(Items.IRON_INGOT, 110))
                menu.carried = ItemStack(Items.IRON_INGOT, 32)
                fun drag(phase: Int) = AbstractContainerMenu.getQuickcraftMask(phase, 0)
                host.click(host.capture(button = drag(0), type = ClickType.QUICK_CRAFT))
                host.click(host.capture(cell, button = drag(1), type = ClickType.QUICK_CRAFT))
                host.click(host.capture(grown.target(grant.token, storageKey(1)), button = drag(1), type = ClickType.QUICK_CRAFT))
                host.click(host.capture(button = drag(2), type = ClickType.QUICK_CRAFT))
                expect(menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 116 &&
                    wrapper.inventoryHandler.getStackInSlot(1).count == 126,
                    "one drag distributes the whole cursor into stacks already above the vanilla limit")
                expect(menu.slots.size == nativeSlots.size && menu.slots.zip(nativeSlots).all { (actual, prior) -> actual === prior },
                    "the original Menu and Slot table are preserved")
                host.retire()
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun canonicalSourcesAndAliasGrantsDoNotFollowMovingItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            useChest(player)
            val host = DynamicInventoryTestHost(player)
            val otherHost = DynamicInventoryTestHost(other)
            val backpack = ItemStack(ModItems.BACKPACK.get())
            val larger = ItemStack(ModItems.NETHERITE_BACKPACK.get())
            player.inventory.setItem(0, backpack)
            player.inventory.setItem(40, larger)
            val first = host.openReady(main(0))
            val second = host.openReady(SourceAddress(CarriedLocationProviders.PLAYER_OFFHAND, 0))
            expect(host.stock(first).slots.count { it.role == CarriedSlotRole.STORAGE } <
                host.stock(second).slots.count { it.role == CarriedSlotRole.STORAGE }, "two real tiers expose different capacities")
            val nativeAlias = backpack.copy()
            player.inventory.setItem(12, nativeAlias)
            other.inventory.setItem(8, backpack.copy())
            expect(host.open(main(12)).status != 0 && otherHost.open(main(8)).status != 0,
                "same persistent inventory cannot acquire a concurrent alias, even for another player")
            other.inventory.setItem(9, ItemStack(ModItems.BACKPACK.get()))
            val otherGrant = otherHost.openReady(main(9))
            expect(otherHost.stock().banks.single().token == otherGrant.token, "different players have independent storage and authority")

            val target = host.stock(first).target(first.token, storageKey(0))
            player.containerMenu.carried = ItemStack(Items.CARROT, 3)
            val pending = host.capture(target)
            player.inventory.setItem(0, ItemStack.EMPTY)
            player.inventory.setItem(0, backpack)
            val stale = host.click(pending)
            expect(stale.status != 0 && stale.stock.cursor.count == 3 &&
                stale.stock.banks.map { it.token } == listOf(second.token), "moving a source out and back retires only the old grant")
            expect(BackpackWrapper.fromStack(backpack).inventoryHandler.getStackInSlot(0).isEmpty, "the retired access cannot spend the cursor")
            val reopened = otherHost.openReady(main(8))
            expect(reopened.token != first.token, "an alias must establish new authority after the original grant ends")
            host.retire()
            otherHost.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun chestAndFunctionalCurioAreWatchedButCosmeticIsNotASource(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val host = DynamicInventoryTestHost(player)
            val chest = ItemStack(ModItems.BACKPACK.get())
            player.inventory.setItem(38, chest)
            val armor = host.openReady(SourceAddress(CarriedLocationProviders.PLAYER_CHEST, 0))
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "back", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("back" to group))
            val backpack = ItemStack(ModItems.GOLD_BACKPACK.get())
            group.stacks.setStackInSlot(0, backpack)
            group.cosmeticStacks.setStackInSlot(1, ItemStack(ModItems.BACKPACK.get()))
            val address = CuriosCarriedLocations.address("back", 0)
            expect(host.open(CuriosCarriedLocations.address("back", 1)).status != 0, "cosmetic slot cannot grant access")
            val curio = host.openReady(address)
            val target = host.stock(curio).target(curio.token, storageKey(0))
            player.containerMenu.carried = ItemStack(Items.CARROT, 2)
            val pending = host.capture(target)
            group.activeStates[0] = false
            group.activeStates[0] = true
            val deactivated = host.click(pending)
            expect(deactivated.status != 0 && deactivated.stock.cursor.count == 2 &&
                deactivated.stock.banks.map { it.token } == listOf(armor.token), "same-tick reactivation does not revive a retired token")
            val reactivated = host.openReady(address)
            val moved = host.capture(host.stock(reactivated).target(reactivated.token, storageKey(0)))
            group.stacks.setStackInSlot(0, ItemStack.EMPTY)
            group.stacks.setStackInSlot(0, backpack)
            val stale = host.click(moved)
            expect(stale.status != 0 && stale.stock.cursor.count == 2 &&
                stale.stock.banks.map { it.token } == listOf(armor.token), "native Curios moves revoke before that address can be reused")
            player.inventory.setItem(38, ItemStack.EMPTY)
            expect(host.stock().banks.isEmpty(), "chest equipment replacement revokes its own grant")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun collectionScopeUsesTheWholeRealPageAndNativeEntryEndsTheHost(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) useChest(player)
                val menu = player.containerMenu
                val firstStack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
                val secondStack = ItemStack(ModItems.BACKPACK.get())
                player.inventory.setItem(12, firstStack)
                player.inventory.setItem(13, secondStack)
                val host = DynamicInventoryTestHost(player)
                val first = host.openReady(main(12))
                val second = host.openReady(main(13))
                val firstWrapper = BackpackWrapper.fromStack(firstStack)
                val secondWrapper = BackpackWrapper.fromStack(secondStack)
                val last = firstWrapper.inventoryHandler.slots - 1
                firstWrapper.inventoryHandler.setStackInSlot(last, ItemStack(Items.APPLE, 9))
                secondWrapper.inventoryHandler.setStackInSlot(0, ItemStack(Items.APPLE, 8))
                menu.carried = ItemStack(Items.APPLE)
                val current = host.stock(first)
                host.click(host.capture(current.target(first.token, storageKey(0)), type = ClickType.PICKUP_ALL,
                    collectionScope = listOf(first.token)))
                expect(menu.carried.count == 10 && firstWrapper.inventoryHandler.getStackInSlot(last).isEmpty &&
                    secondWrapper.inventoryHandler.getStackInSlot(0).count == 8,
                    "default collection can reach the last off-screen row and leaves the background page alone")
                host.click(host.capture(current.target(first.token, storageKey(0)), type = ClickType.PICKUP_ALL,
                    collectionScope = listOf(first.token, second.token)))
                expect(menu.carried.count == 18 && secondWrapper.inventoryHandler.getStackInSlot(0).isEmpty,
                    "explicit inclusion of a background page reaches its real inventory")
                val latest = host.stock(first)
                host.command(BackpackCommands.OPEN, BackpackPage(first.token, latest.generation))
                expect(player.containerMenu is BackpackContainer && player.containerMenu !== menu,
                    "native management takes over with a real backpack Menu")
                expect(menu.carried.isEmpty && player.containerMenu.carried.isEmpty &&
                    player.inventory.items.filter { it.`is`(Items.APPLE) }.sumOf { it.count } == 18,
                    "switching either real host settles its unique cursor exactly once")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun nativeBackpackReturnRevalidatesAllCarriedSources(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) useChest(player)
                player.inventory.setItem(9, ItemStack(ModItems.BACKPACK.get()))
                player.inventory.setItem(10, ItemStack(Items.ENDER_CHEST))
                player.inventory.setItem(11, ItemStack(Items.SHULKER_BOX))
                player.inventory.setItem(12, ItemStack(Items.SHULKER_BOX))
                val host = DynamicInventoryTestHost(player)
                val pack = host.openReady(main(9))
                val grants = listOf(pack) + (10..12).map { index ->
                    host.open(main(index)).also { expect(it.status == 0 && host.ready(it), "open sibling $index") }
                }
                host.command(BackpackCommands.OPEN, BackpackPage(pack.token, host.stock(pack).generation))
                expect(player.containerMenu is BackpackContainer, "a real native backpack replaces the host")
                // The retiring screen sends these only after the server has switched menus.
                grants.forEach { host.close(it, restore = true) }
                host.retire()
                player.inventory.setItem(12, ItemStack(Items.SHULKER_BOX))
                player.closeContainer()
                if (overlay) useChest(player)
                val next = DynamicInventoryTestHost(player)
                val saved = next.restore()
                val restored = saved.results.filter { it.status == 0 }
                expect(restored.map { it.source }.toSet() == setOf(main(9), main(10), main(11)) &&
                    restored.none { fresh -> grants.any { it.token == fresh.token } },
                    "only unchanged sources reopen with fresh grants after native management")
                expect(next.ready(saved, restored.map { it.token }) && next.stock().banks.size == 3,
                    "the backpack, ender chest and unchanged shulker all receive stock")
                next.retire()
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun upgradeControlsAreBoundToTheirGenerationAndSortingUsesNativeStock(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val stack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, stack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val menu = player.containerMenu
            menu.carried = ItemStack(ModItems.FEEDING_UPGRADE.get())
            host.click(host.capture(host.stock(grant).target(grant.token, upgradeKey(0))))
            expect(menu.carried.isEmpty, "real toggle-capable upgrade is installed")
            val installed = host.stock(grant)
            val button = ToggleBackpackUpgrade(BackpackPage(grant.token, installed.generation), 0, false)
            val stockBefore = requireNotNull(BackpackStock.decode(installed.metadata))
            expect(stockBefore.upgrades.first().canDisable && stockBefore.upgrades.first().enabled, "native toggle state is visible")
            expect(host.command(BackpackCommands.TOGGLE, button).result is CommandFinal.Completed,
                "a current command can disable the requested upgrade")
            expect(host.command(BackpackCommands.TOGGLE, button.copy(enable = true)).result is CommandFinal.Rejected,
                "an old control cannot re-enable even the same upgrade after the generation changes")
            val wrapper = BackpackWrapper.fromStack(stack)
            expect(!wrapper.upgradeHandler.slotWrappers.getValue(0).isEnabled, "the actual installed upgrade stays disabled")
            wrapper.inventoryHandler.setStackInSlot(6, ItemStack(Items.CARROT))
            wrapper.inventoryHandler.setStackInSlot(5, ItemStack(Items.APPLE))
            val current = host.stock(grant)
            expect(host.command(BackpackCommands.SORT, BackpackPage(grant.token, current.generation)).result is CommandFinal.Completed &&
                wrapper.inventoryHandler.getStackInSlot(0).`is`(Items.APPLE) && wrapper.inventoryHandler.getStackInSlot(1).`is`(Items.CARROT),
                "sorting acts on the actual inventory in its default native order")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun manualInventoryUsesNativeMemoryAndGuiOverflowRules(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val wrapper = BackpackWrapper.fromStack(backpack)
            val menu = player.containerMenu
            val memory = wrapper.settingsHandler.getTypeCategory(MemorySettingsCategory::class.java)
            memory.setFilter(2, ItemStack(Items.CARROT))
            menu.carried = ItemStack(Items.APPLE, 3)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(2))))
            expect(wrapper.inventoryHandler.getStackInSlot(2).isEmpty && menu.carried.count == 3,
                "native GUI prevents insertion of the wrong item in a remembered cell")
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(0))))
            expect(menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 3,
                "a real unrestricted cell accepts the same items")

            menu.carried = ItemStack(ModItems.VOID_UPGRADE.get())
            host.click(host.capture(host.stock(grant).target(grant.token, upgradeKey(0))))
            val upgrade = wrapper.upgradeHandler.slotWrappers.getValue(0) as VoidUpgradeWrapper
            upgrade.setVoidType(VoidType.SLOT_OVERFLOW)
            upgrade.setShouldWorkdInGUI(true)
            upgrade.filterLogic.filterHandler.setStackInSlot(0, ItemStack(Items.APPLE))
            wrapper.inventoryHandler.setStackInSlot(0, ItemStack(Items.APPLE, 60))
            menu.carried = ItemStack(Items.APPLE, 12)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(0))))
            expect(menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 64,
                "GUI overflow voids the excess and the live click places the remainder")
            wrapper.inventoryHandler.setStackInSlot(1, ItemStack(Items.CARROT, 64))
            menu.carried = ItemStack(Items.CARROT, 12)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(1))))
            expect(menu.carried.count == 12 && wrapper.inventoryHandler.getStackInSlot(1).count == 64,
                "the GUI overflow filter leaves nonmatching stock and cursor alone")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun inventoryFillUsesApprovedPagesByOpenTimeEvenAfterBankReuse(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val menu = player.inventoryMenu
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(0, ItemStack(Items.OAK_PLANKS))
            player.inventory.setItem(9, backpack)
            player.inventory.setItem(10, ItemStack(Items.ENDER_CHEST))
            player.enderChestInventory.setItem(0, ItemStack(Items.OAK_PLANKS, 3))
            val host = DynamicInventoryTestHost(player)
            val old = host.open(main(10))
            expect(host.ready(old), "first Ender view must be ready")
            val first = host.openReady(main(9))
            host.close(old)
            val last = host.open(main(10))
            expect(host.ready(last) && last.bankId == old.bankId, "a newer Ender grant reuses the lower bank")
            val wrapper = BackpackWrapper.fromStack(backpack)
            val storage = wrapper.inventoryHandler
            val index = storage.slots - 1
            storage.setStackInSlot(index, ItemStack(Items.OAK_PLANKS))
            val commands = RecipeFillCommands.INVENTORY
            val tokens = listOf(last.token, first.token)
            val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("stick"), RecipeFillAmount.SINGLE,
                RecipeFillScope(tokens, tokens))
            val excluded = query.copy(scope = query.scope.copy(participating = emptyList()))
            expect(host.command(commands.preview, excluded).completed().report.status == RecipeFillStatus.MISSING_MATERIALS,
                "open but nonparticipating pages do not supply the second ingredient")
            val preview = host.command(commands.preview, query).completed()
            expect(storage.getStackInSlot(index).count == 1 && player.inventory.getItem(0).count == 1,
                "preview borrows no items from the player or the off-screen row")
            val request = RecipeFillRequest(query, requireNotNull(preview.ticket))
            val fill = host.command(commands.fill, request)
            val receipt = fill.stock
            expect(fill.completed().status == RecipeFillStatus.COMPLETE && menu.getSlot(0).item.`is`(Items.STICK) &&
                player.inventory.getItem(0).isEmpty && storage.getStackInSlot(index).isEmpty &&
                player.enderChestInventory.getItem(0).count == 3 && receipt?.sequence == fill.sequence &&
                receipt.stock.banks.single { it.token == first.token }.extension?.slots
                    ?.single { it.slot.key == storageKey(index) }?.slot?.item?.isEmpty == true,
                "player and oldest off-screen SB cell pay once before the reused Ender bank, with associated stock")
            expect(host.command(commands.fill, request).result is CommandFinal.Rejected, "a used fill ticket cannot replay")
            menu.carried = ItemStack(ModItems.STACK_UPGRADE_TIER_1.get())
            host.click(host.capture(host.stock(first).target(first.token, upgradeKey(0))))
            storage.setStackInSlot(index, ItemStack(Items.OAK_PLANKS, 100))
            val max = query.copy(amount = RecipeFillAmount.MAXIMUM)
            val observed = host.command(commands.preview, max).completed()
            expect(observed.report.copies == 52, "real XXL stacks and Ender counts are not capped to one stack or counted twice")
            val placed = host.command(commands.fill, RecipeFillRequest(max, requireNotNull(observed.ticket))).completed()
            expect(placed.copies == 52 && menu.getSlot(1).item.count == 52 && menu.getSlot(3).item.count == 52 &&
                storage.getStackInSlot(index).isEmpty && player.enderChestInventory.getItem(0).count == 1 &&
                wrapper.upgradeHandler.getStackInSlot(0).`is`(ModItems.STACK_UPGRADE_TIER_1.get()),
                "normal-sized native removals consume the large cell before the next page without touching the installed upgrade")
            storage.setStackInSlot(index, ItemStack(Items.OAK_PLANKS, 3))
            val pending = host.command(commands.preview, query).completed()
            host.close(first)
            expect(host.command(commands.fill, RecipeFillRequest(query, requireNotNull(pending.ticket))).result is CommandFinal.Rejected &&
                storage.getStackInSlot(index).count == 3 && menu.getSlot(1).item.count == 52,
                "a user-closed page invalidates its pending plan without extracting stock")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun compactingRunsOnUpstreamTickAfterOneRealSlotChange(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val menu = player.containerMenu
            menu.carried = ItemStack(ModItems.ADVANCED_COMPACTING_UPGRADE.get())
            host.click(host.capture(host.stock(grant).target(grant.token, upgradeKey(0))))
            val wrapper = BackpackWrapper.fromStack(backpack)
            val compacting = wrapper.upgradeHandler.slotWrappers.getValue(0) as CompactingUpgradeWrapper
            compacting.setShouldWorkdInGUI(true)
            menu.carried = ItemStack(Items.IRON_INGOT, 10)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(0))))
            repeat(3) { host.stock(grant) }
            expect(menu.carried.isEmpty && wrapper.inventoryHandler.getStackInSlot(0).count == 10,
                "stock observation and GUI clicks do not drive the compacting tick")
            val commands = RecipeFillCommands.INVENTORY
            val tokens = listOf(grant.token)
            val query = RecipeFillQuery(ResourceLocation.withDefaultNamespace("iron_nugget"), RecipeFillAmount.MAXIMUM,
                RecipeFillScope(tokens, tokens))
            val preview = host.command(commands.preview, query).completed()
            expect(preview.report.copies == 10, "the original real iron stock is available without running the upgrade")
            ModItems.DIAMOND_BACKPACK.get().inventoryTick(backpack, player.level(), player, 9, false)
            expect(host.command(commands.fill, RecipeFillRequest(query, requireNotNull(preview.ticket))).result is CommandFinal.Rejected &&
                menu.getSlot(1).item.isEmpty, "compacting after preview retires the ticket even with fresh outer request state")
            val resulting = host.stock(grant).slots.filter { it.role == CarriedSlotRole.STORAGE }.map { it.slot.item }
            expect(resulting.filter { it.`is`(Items.IRON_BLOCK) }.sumOf { it.count } == 1 &&
                resulting.filter { it.`is`(Items.IRON_INGOT) }.sumOf { it.count } == 1,
                "the actual item tick observes the real slot-change callback and compacts once")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun restoreReopensOnlyRetainedRealSourcesAndKeepsSavedStock(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.BACKPACK.get())
            player.inventory.setItem(9, backpack)
            player.inventory.setItem(10, ItemStack(ModItems.DIAMOND_BACKPACK.get()))
            val host = DynamicInventoryTestHost(player)
            val first = host.openReady(main(9))
            val second = host.openReady(main(10))
            player.containerMenu.carried = ItemStack(Items.DIAMOND, 4)
            val oldTarget = host.stock(first).target(first.token, storageKey(0))
            host.click(host.capture(oldTarget))
            host.close(first, restore = true)
            host.close(second, restore = true)
            player.inventory.setItem(10, ItemStack(ModItems.DIAMOND_BACKPACK.get()))
            host.retire()

            val next = DynamicInventoryTestHost(player)
            val saved = next.restore()
            val fresh = saved.results.single { it.status == 0 }
            expect(fresh.source == main(9) && fresh.token != first.token, "retained source reopens with fresh authorization")
            expect(next.ready(saved, listOf(fresh.token)), "only the eligible restoration receives access")
            val stock = requireNotNull(next.stock().banks.single().extension)
            expect(stock.slots.first().slot.item.count == 4 && stock.slots.first().slot.item.`is`(Items.DIAMOND) &&
                next.click(next.capture(oldTarget)).status != 0, "a fresh grant sees the saved native contents and rejects the retired target")
            next.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun reconnectRestoresTheEquivalentFunctionalCurioFromTheActualArchive(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val original = players.create()
            val curios = CuriosApi.getCuriosInventory(original).orElseThrow()
            val group = curios.getStacksHandler("back").orElseThrow()
            val backpack = ItemStack(ModItems.BACKPACK.get())
            group.stacks.setStackInSlot(0, backpack)
            val source = CuriosCarriedLocations.address("back", 0)
            val host = DynamicInventoryTestHost(original)
            val grant = host.openReady(source)
            original.containerMenu.carried = ItemStack(Items.DIAMOND, 7)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(0))))
            original.doCloseContainer()
            original.server.playerList.remove(original)

            val next = players.create(original.gameProfile)
            val equipped = CuriosApi.getCuriosInventory(next).orElseThrow().getStacksHandler("back").orElseThrow().stacks.getStackInSlot(0)
            expect(equipped !== backpack && ItemStack.matches(backpack, equipped), "Curios restored the actual equivalent stack")
            val reopened = DynamicInventoryTestHost(next)
            val catalog = reopened.restore()
            val restored = catalog.results.singleOrNull { it.status == 0 }
            expect(restored?.source == source && restored.token != grant.token, "Curios initialization does not consume the native restore record")
            expect(reopened.ready(catalog, listOf(requireNotNull(restored).token)), "restore batch grants new access to the real equivalent slot")
            val cell = requireNotNull(reopened.stock().banks.single().extension).slots.first().slot.item
            expect(cell.count == 7 && cell.`is`(Items.DIAMOND), "the reopened backpack contains only the saved real stock")
            reopened.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun upgradeSwapAndFullInventoryRemovalRecheckTheInstalledItem(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val menu = player.containerMenu
            val upgrades = BackpackWrapper.fromStack(backpack).upgradeHandler
            fun target() = host.stock(grant).target(grant.token, upgradeKey(0))
            menu.carried = ItemStack(ModItems.STACK_UPGRADE_TIER_1.get())
            host.click(host.capture(target()))
            menu.carried = ItemStack(ModItems.FEEDING_UPGRADE.get())
            host.click(host.capture(target()))
            expect(menu.carried.`is`(ModItems.STACK_UPGRADE_TIER_1.get()) &&
                upgrades.getStackInSlot(0).`is`(ModItems.FEEDING_UPGRADE.get()), "swap returns the previous upgrade to the hand")
            player.inventory.setItem(10, menu.carried)
            menu.carried = ItemStack.EMPTY
            for (i in 0 until 36) {
                if (player.inventory.getItem(i).isEmpty) player.inventory.setItem(i, ItemStack(Items.STONE, 64))
            }
            val installed = host.stock(grant)
            host.click(host.capture(target(), type = ClickType.QUICK_MOVE))
            expect(menu.carried.isEmpty && upgrades.getStackInSlot(0).`is`(ModItems.FEEDING_UPGRADE.get()),
                "shift removal with no destination leaves the upgrade installed")
            val old = ToggleBackpackUpgrade(BackpackPage(grant.token, installed.generation), 0, false)
            upgrades.setStackInSlot(0, ItemStack(ModItems.FEEDING_UPGRADE.get()))
            expect(host.command(BackpackCommands.TOGGLE, old).result is CommandFinal.Rejected &&
                upgrades.slotWrappers.getValue(0).isEnabled, "a replacement of the same type rejects the old toggle")
            player.inventory.setItem(0, ItemStack.EMPTY)
            host.click(host.capture(target(), type = ClickType.QUICK_MOVE))
            expect(upgrades.getStackInSlot(0).isEmpty && player.inventory.getItem(0).`is`(ModItems.FEEDING_UPGRADE.get()) &&
                menu.carried.isEmpty, "one free slot receives the replacement once")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun sortLosingAuthorityBeforeCommitRestoresOriginalStacksAndOnlyRetrySaves(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val wrapper = BackpackWrapper.fromStack(backpack) as BackpackWrapper
            val handler = wrapper.inventoryHandler
            handler.setStackInSlot(0, ItemStack(Items.CARROT, 5))
            handler.setStackInSlot(1, ItemStack(Items.APPLE, 3))
            handler.setStackInSlot(2, ItemStack(Items.APPLE, 4))
            val originals = List(handler.slots, handler::getSlotStack)
            val before = originals.map { it.copy() }
            val saved = wrapper.backpackContents.orElseThrow().copy()
            fun sorted() = handler.getSlotStack(0).`is`(Items.APPLE) && handler.getSlotStack(0).count == 7 &&
                handler.getSlotStack(1).`is`(Items.CARROT) && handler.getSlotStack(1).count == 5 &&
                (2 until handler.slots).all { handler.getSlotStack(it).isEmpty }

            var saves = 0
            var notifications = 0
            // SB's server-side save callback, not SC's per-slot change listener.
            wrapper.setInventorySlotChangeHandler {
                expect(sorted(), "native save must see the complete permutation")
                saves++
            }
            val listener = IntConsumer {
                expect(saves == 1 && sorted(), "slot listeners must see only the saved permutation")
                notifications++
            }
            handler.addListener(listener)
            try {
                var revoked = false
                val source = BackpackTarget.Source(BackpackTarget.Position.MAIN, "", 9)
                val view = requireNotNull(BackpackTarget.resolve(player, source, backpack) {
                    if (sorted()) {
                        expect(originals.indices.all { ItemStack.matches(originals[it], before[it]) },
                            "native sorting must not mutate the journal's original stacks in place")
                        revoked = true
                    }
                    !revoked
                })
                expect(!view.sort() && revoked, "authority must be lost after native writes, before commit")
                expect(saves == 0 && notifications == 0 && wrapper.backpackContents.orElseThrow() == saved,
                    "aborted sorting cannot save or notify")
                expect(originals.indices.all { handler.getSlotStack(it) === originals[it] && ItemStack.matches(originals[it], before[it]) },
                    "rollback restores each original stack reference, count and components")

                val page = BackpackPage(grant.token, host.stock(grant).generation)
                expect(host.command(BackpackCommands.SORT, page).result is CommandFinal.Completed &&
                    sorted() && saves == 1 && notifications > 0, "a fresh sort must commit and save exactly once")
            } finally {
                handler.removeListener(listener)
                wrapper.setInventorySlotChangeHandler {}
            }
            val reopened = BackpackWrapper.fromStack(backpack.copy()).inventoryHandler
            expect((0 until handler.slots).all { ItemStack.matches(reopened.getSlotStack(it), handler.getSlotStack(it)) },
                "an independent alias must load the complete saved permutation")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun trackingCallbackCanRetireAndExtractOnlyAfterTheSortCommits(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val handler = BackpackWrapper.fromStack(backpack).inventoryHandler
            handler.setStackInSlot(0, ItemStack(Items.CARROT, 5))
            handler.setStackInSlot(1, ItemStack(Items.APPLE, 3))
            var retired = false
            var delivered = ItemStack.EMPTY
            fun retire() {
                if (retired) return
                retired = true
                player.inventory.setItem(9, ItemStack.EMPTY)
                delivered = handler.extractItem(1, 64, false)
            }
            val observed = handler.trackedStacks.toMutableSet()
            handler.registerTrackingListeners({ observed.add(it); retire() }, { observed.remove(it); retire() }, ::retire, ::retire)
            val stock = host.stock(grant)
            host.command(BackpackCommands.SORT, BackpackPage(grant.token, stock.generation))
            handler.unregisterStackKeyListeners()
            expect(retired && delivered.`is`(Items.CARROT) && delivered.count == 5,
                "the first tracking callback can only withdraw from the completed permutation")
            expect(observed == handler.trackedStacks, "a deferred add cannot resurrect the key withdrawn by a listener")
            expect(host.stock().banks.isEmpty(), "the callback retired the original grant")
            player.inventory.setItem(9, backpack)
            val reopened = host.stock(host.openReady(main(9)))
            val remaining = reopened.slots.map { it.slot.item }.filterNot { it.isEmpty }
            expect(remaining.size == 1 && remaining.single().`is`(Items.APPLE) && remaining.single().count == 3,
                "neither rollback nor a later sort write restores the delivered carrots")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun nativeAliasReloadsColumnsBeforeBindingAndSavingExpandedStock(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val backpack = ItemStack(ModItems.DIAMOND_BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val initial = host.openReady(main(9))
            val menu = player.containerMenu
            val original = host.stock(initial)
            val last = original.slots.count { it.role == CarriedSlotRole.STORAGE } - 1
            menu.carried = ItemStack(Items.EMERALD)
            host.click(host.capture(original.target(initial.token, storageKey(0))))
            expect(menu.carried.isEmpty, "the inventory was already saved at its original capacity")
            menu.carried = ItemStack(ModItems.TANK_UPGRADE.get())
            host.click(host.capture(original.target(initial.token, upgradeKey(0))))
            expect(host.stock(initial).slots.size < original.slots.size, "installing the tank refreshes the live page")
            host.close(initial)
            val grant = host.openReady(main(9))
            val reduced = host.stock(grant)
            expect(menu.carried.isEmpty && reduced.slots.size < original.slots.size, "a real tank occupies columns")
            expect(reduced.slots.first().slot.item.`is`(Items.EMERALD), "shrinking keeps the saved cell")
            val alias = backpack.copy()
            other.inventory.setItem(9, alias)
            val stale = BackpackWrapper.fromStack(alias)
            val cached = stale.inventoryHandler
            val columns = stale.columnsTaken
            expect(cached.slots <= last, "alias cached the smaller handler")
            host.click(host.capture(reduced.target(grant.token, upgradeKey(0))))
            expect(menu.carried.`is`(ModItems.TANK_UPGRADE.get()), "removing the tank releases its columns")
            player.inventory.setItem(10, menu.carried)
            menu.carried = ItemStack(Items.DIAMOND, 7)
            host.click(host.capture(host.stock(grant).target(grant.token, storageKey(last))))
            expect(menu.carried.isEmpty, "the expanded tail accepted the diamonds")
            val selection = InventorySelection<BackpackVersions> { BackpackVersions.supports(it.sb, it.sc) }
            expect(selection.select(BackpackVersions.installed(ModList.get()::getModFileById)) &&
                !selection.register(BackpackVersions(null, null)) { error("missing runtime builds must not register") },
                "simulate a selected bridge with unreadable runtime metadata")
            val disabled = NativeBackpackAccess(selection)
            val savedBefore = stale.backpackContents.orElseThrow().copy()
            expect(disabled.beforeNativeInit(other, stale) === stale && stale.inventoryHandler === cached &&
                stale.columnsTaken == columns && stale.backpackContents.orElseThrow() == savedBefore,
                "without runtime registration the native constructor must not reconcile, replace or save the alias")
            val context = BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, "", 9, false)
            other.openMenu(SimpleMenuProvider({ id, _, owner -> BackpackContainer(id, owner, context) }, alias.hoverName),
                { context.toBuffer(it, other) })
            val native = other.containerMenu as BackpackContainer
            disabled.constructed(other, native)
            val uuid = stale.contentsUuid.orElseThrow()
            expect(!disabled.isClaimed(other, uuid) && NativeBackpackAccess.MENUS.isClaimed(other, uuid),
                "only the successfully registered hook may claim the real native menu")
            val live = native.storageWrapper.inventoryHandler
            expect(live.slots == last + 1 && live.getStackInSlot(last).count == 7,
                "a native alias must bind the full saved capacity before its first click")
            native.carried = ItemStack(Items.APPLE)
            native.clicked(1, 0, ClickType.PICKUP, other)
            other.closeContainer()
            host.close(grant)
            val saved = host.stock(host.openReady(main(9)))
            expect(saved.slots.first().slot.item.`is`(Items.EMERALD) && saved.slots[1].slot.item.`is`(Items.APPLE) &&
                saved.slots[last].slot.item.count == 7,
                "the native save preserves the expanded tail")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun savedNoSortRulesInvalidateOldPagesAndSurviveAliasSwitches(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val backpack = ItemStack(ModItems.BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val wrapper = BackpackWrapper.fromStack(backpack)
            val handler = wrapper.inventoryHandler
            handler.setStackInSlot(5, ItemStack(Items.CARROT, 5))
            handler.setStackInSlot(6, ItemStack(Items.APPLE, 3))
            val oldPage = BackpackPage(grant.token, host.stock(grant).generation)
            val alias = backpack.copy()
            val other = BackpackWrapper.fromStack(alias)
            expect(other !== wrapper && other.contentsUuid == wrapper.contentsUuid, "two wrappers must share one saved inventory")
            other.settingsHandler.getTypeCategory(NoSortSettingsCategory::class.java).selectSlot(5)
            expect(host.command(BackpackCommands.SORT, oldPage).result is CommandFinal.Rejected &&
                handler.getSlotStack(5).count == 5 && handler.getSlotStack(6).count == 3,
                "a saved no-sort rule alone must invalidate the old sort command without moving stock")
            host.close(grant)
            val fresh = host.openReady(main(9))
            val page = BackpackPage(fresh.token, host.stock(fresh).generation)
            expect(host.command(BackpackCommands.SORT, page).result is CommandFinal.Completed,
                "reopening loads the alias's saved no-sort rule")
            val sorted = wrapper.inventoryHandler
            expect(sorted.getSlotStack(0).`is`(Items.APPLE) && sorted.getSlotStack(0).count == 3 &&
                sorted.getSlotStack(5).`is`(Items.CARROT) && sorted.getSlotStack(5).count == 5 &&
                (0 until sorted.slots).filterNot { it == 0 || it == 5 }.all { sorted.getSlotStack(it).isEmpty },
                "the pinned slot does not move while the other stack sorts normally")
            host.close(fresh)
            player.inventory.setItem(9, alias)
            val switched = host.stock(host.openReady(main(9)))
            val rules = other.settingsHandler.getTypeCategory(NoSortSettingsCategory::class.java)
            expect(rules.noSortSlots == setOf(5) && switched.slots[0].slot.item.count == 3 &&
                switched.slots[5].slot.item.count == 5 && switched.slots[6].slot.item.isEmpty,
                "switching back to the original rule writer sees both persisted stock and the no-sort selection")
            host.retire()
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = BATCH)
    fun nativeAliasMenuAndSavedRuleChangesCannotUseOldStock(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val backpack = ItemStack(ModItems.BACKPACK.get())
            player.inventory.setItem(9, backpack)
            val host = DynamicInventoryTestHost(player)
            val grant = host.openReady(main(9))
            val alias = backpack.copy()
            other.inventory.setItem(9, alias)
            val aliasWrapper = BackpackWrapper.fromStack(alias)
            expect(aliasWrapper.inventoryHandler.getStackInSlot(0).isEmpty, "native alias holds an older cached wrapper")
            val cell = host.stock(grant).target(grant.token, storageKey(0))
            player.containerMenu.carried = ItemStack(Items.APPLE, 6)
            host.click(host.capture(cell))

            val context = BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, "", 9, false)
            other.openMenu(SimpleMenuProvider({ id, _, owner -> BackpackContainer(id, owner, context) }, alias.hoverName),
                { context.toBuffer(it, other) })
            val native = other.containerMenu as BackpackContainer
            expect(native.storageWrapper.inventoryHandler.getStackInSlot(0).count == 6,
                "opening a stale native alias reloads actual stock before binding native slots")
            player.containerMenu.carried = ItemStack(Items.APPLE, 4)
            expect(host.click(host.capture(cell)).status != 0 && player.containerMenu.carried.count == 4,
                "an active native alias disables the old extension generation before it can write")
            native.carried = ItemStack(Items.CARROT, 3)
            native.clicked(1, 0, ClickType.PICKUP, other)
            expect(native.carried.isEmpty && native.storageWrapper.inventoryHandler.getStackInSlot(1).count == 3,
                "normal native clicks can still write the freshly loaded authoritative stock")
            other.closeContainer()
            host.close(grant)
            val reopened = host.openReady(main(9))
            val saved = host.stock(reopened)
            expect(saved.slots[0].slot.item.count == 6 && saved.slots[1].slot.item.count == 3,
                "closing the native alias and reopening sees both real stock changes")

            val memory = aliasWrapper.settingsHandler.getTypeCategory(MemorySettingsCategory::class.java)
            memory.setFilter(2, ItemStack(Items.CARROT))
            val before = host.capture(saved.target(reopened.token, storageKey(2)))
            expect(host.click(before).status != 0 && player.containerMenu.carried.count == 4,
                "an alias that changes only the saved memory rule makes old writes stale")
            host.close(reopened)
            val next = host.openReady(main(9))
            val target = host.stock(next).target(next.token, storageKey(2))
            host.click(host.capture(target))
            expect(player.containerMenu.carried.count == 4, "the real replacement cell enforces the latest memory rule")
            host.retire()
        }
        helper.succeed()
    }
}
