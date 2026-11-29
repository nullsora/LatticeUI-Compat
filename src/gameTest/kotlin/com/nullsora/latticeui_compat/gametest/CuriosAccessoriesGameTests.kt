package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui.shared.actions.DynamicSlotGroupRef
import com.nullsora.latticeui.shared.actions.DynamicSlotTarget
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPageRequest
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import com.nullsora.latticeui_compat.integration.curios.target.CuriosInventory
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.gametest.framework.GameTestServer
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.IntTag
import net.minecraft.nbt.ListTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.TriState
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.event.tick.EntityTickEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.SlotContext
import top.theillusivec4.curios.api.event.CurioCanEquipEvent
import top.theillusivec4.curios.api.event.CurioCanUnequipEvent
import top.theillusivec4.curios.api.type.capability.ICurio
import top.theillusivec4.curios.api.type.capability.ICurioItem
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.event.CuriosEventHandler
import top.theillusivec4.curios.common.inventory.CurioStacksHandler
import top.theillusivec4.curios.mixin.core.AccessorEntity
import java.util.function.Consumer

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object CuriosAccessoriesGameTests {
    private const val TEMPLATE = "curios_accessories_empty"
    private const val BAND = "fixture_band"

    init {
        NeoForge.EVENT_BUS.addListener { event: ServerStartingEvent ->
            if (event.server is GameTestServer) {
                val template = CompoundTag().apply {
                    put("size", ListTag().apply { repeat(3) { add(IntTag.valueOf(1)) } })
                    put("blocks", ListTag())
                    put("palette", ListTag())
                    put("entities", ListTag())
                }
                event.server.structureManager.getOrCreate(ResourceLocation.fromNamespaceAndPath("latticeui_compat", TEMPLATE))
                    .load(event.server.registryAccess().lookupOrThrow(Registries.BLOCK), template)
            }
        }
    }

    private fun assert(value: Boolean, message: String) {
        if (!value) throw GameTestAssertException(message)
    }

    private fun group(player: ServerPlayer, id: String = BAND, size: Int = 2, visible: Boolean = true,
                      cosmetics: Boolean = true, toggle: Boolean = true): CurioStacksHandler =
        CurioStacksHandler(CuriosApi.getCuriosInventory(player).orElseThrow(), id, size, visible, cosmetics, toggle, ICurio.DropRule.DEFAULT)

    private fun install(player: ServerPlayer, vararg groups: Pair<String, CurioStacksHandler>) =
        CuriosApi.getCuriosInventory(player).orElseThrow().setCurios(linkedMapOf<String, ICurioStacksHandler>(*groups))

    private fun owned(player: ServerPlayer, item: Item): Int =
        player.inventory.items.filter { it.`is`(item) }.sumOf { it.count } +
            player.serverLevel().getEntitiesOfClass(ItemEntity::class.java, player.boundingBox.inflate(8.0))
                .filter { it.item.`is`(item) }.sumOf { it.item.count }

    private fun page(player: ServerPlayer, page: Int = 0, cosmetic: Boolean = false) =
        requireNotNull(CuriosInventory.page(player, CuriosPageRequest(page, cosmetic)))

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun actualHostSlotsUseOneCursorAndNativeRulesInBothMenus(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (overlay in listOf(false, true)) {
                val player = players.create()
                if (overlay) {
                    player.openMenu(SimpleMenuProvider({ id, inventory, _ ->
                        ChestMenu.threeRows(id, inventory, SimpleContainer(27))
                    }, Component.literal("Curios host fixture")))
                    assert(player.containerMenu is ChestMenu, "shared overlay test needs a real native chest menu")
                }
                val group = group(player, size = 3)
                install(player, BAND to group)
                val menu = player.containerMenu
                val native = menu.slots.toList()
                val host = DynamicInventoryTestHost(player)
                val restrictions = Consumer<CurioCanEquipEvent> { event ->
                    if (event.entity === player) {
                        val allowed = if (event.slotContext.cosmetic()) Items.CARROT else Items.APPLE
                        event.equipResult = if (event.stack.`is`(allowed)) TriState.TRUE else TriState.FALSE
                    }
                }
                val removal = Consumer<CurioCanUnequipEvent> { event ->
                    if (event.entity === player && event.slotContext.cosmetic()) event.unequipResult = TriState.FALSE
                }
                NeoForge.EVENT_BUS.addListener(restrictions)
                NeoForge.EVENT_BUS.addListener(removal)
                try {
                    val expansion = host.expand(ACCESSORIES_ID)
                    assert(expansion.result is CommandFinal.Completed, "the same adapter expands in either real host")
                    val functional = requireNotNull(expansion.stock).stock.dynamicGroups.single()
                    val targets = functional.slots.map { DynamicSlotTarget(ACCESSORIES_ID, functional.generation, it.key) }

                    menu.carried = ItemStack(Items.CARROT, 2)
                    val denied = host.click(host.capture(targets[0]))
                    assert(denied.stock.cursor.count == 2 && group.stacks.getStackInSlot(0).isEmpty,
                        "an incompatible actual cursor cannot enter the functional slot")
                    menu.carried = ItemStack(Items.APPLE, 4)
                    host.click(host.capture(targets[0], button = 1))
                    assert(group.stacks.getStackInSlot(0).count == 1 && menu.carried.count == 3,
                        "real Curios and the unique host cursor share right-click placement")
                    menu.carried = ItemStack.EMPTY
                    host.click(host.capture(targets[0], type = ClickType.QUICK_MOVE))
                    assert(group.stacks.getStackInSlot(0).isEmpty && player.inventory.items.sumOf { if (it.`is`(Items.APPLE)) it.count else 0 } == 1,
                        "native Shift returns the actual accessory to the same player's main inventory")

                    menu.carried = ItemStack(Items.APPLE, 6)
                    fun quick(header: Int) = AbstractContainerMenu.getQuickcraftMask(header, 0)
                    host.click(host.capture(button = quick(0), type = ClickType.QUICK_CRAFT))
                    host.click(host.capture(targets[0], button = quick(1), type = ClickType.QUICK_CRAFT))
                    host.click(host.capture(targets[1], button = quick(1), type = ClickType.QUICK_CRAFT))
                    host.click(host.capture(button = quick(2), type = ClickType.QUICK_CRAFT))
                    assert(menu.carried.isEmpty && group.stacks.getStackInSlot(0).count == 3 && group.stacks.getStackInSlot(1).count == 3,
                        "host drag distribution uses both real slots and conserves the one cursor")

                    menu.carried = ItemStack(Items.APPLE)
                    val collect = DynamicSlotGroupRef(ACCESSORIES_ID, functional.generation, targets.take(2).map { it.key })
                    host.click(host.capture(targets[2], type = ClickType.PICKUP_ALL, dynamicCollectionScope = listOf(collect)))
                    assert(menu.carried.count == 8 && group.stacks.getStackInSlot(0).isEmpty && group.stacks.getStackInSlot(1).isEmpty,
                        "double-collect can use only the scoped dynamic cells and the same native stock")

                    menu.carried = ItemStack(Items.CARROT, 2)
                    val selection = host.command(CuriosCommands.SELECT_PAGE,
                        SelectCuriosPage(functional.generation, CuriosPageRequest(cosmetic = true)))
                    assert(selection.result is CommandFinal.Completed, "mode is server-authorized")
                    val cosmetic = requireNotNull(selection.stock).stock.dynamicGroups.single()
                    val address = DynamicSlotTarget(ACCESSORIES_ID, cosmetic.generation, cosmetic.slots.first().key)
                    host.click(host.capture(address))
                    assert(menu.carried.isEmpty && group.stacks.getStackInSlot(0).isEmpty && group.cosmeticStacks.getStackInSlot(0).count == 2,
                        "cosmetic mode puts the actual stack only in its correct handler")
                    host.click(host.capture(address, type = ClickType.THROW, button = 1))
                    host.click(host.capture(address))
                    assert(menu.carried.isEmpty && group.cosmeticStacks.getStackInSlot(0).count == 2,
                        "Curios removal restrictions survive ordinary and Ctrl-drop gestures")
                    assert(menu.slots.size == native.size && menu.slots.zip(native).all { (seen, prior) -> seen === prior },
                        "no native Menu slot table entry was replaced or appended")
                } finally {
                    NeoForge.EVENT_BUS.unregister(restrictions)
                    NeoForge.EVENT_BUS.unregister(removal)
                    host.retire()
                }
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun reentrantNativePlaceDoesNotSpendCursorIntoDetachedCuriosStorage(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            for (replaceInPolicy in listOf(false, true)) {
                val player = players.create()
                val original = group(player)
                val replacement = group(player)
                install(player, BAND to original)
                // Separate unchanged items make it possible to detect an abandoned or fabricated
                // Curios transfer as well as the visible result.
                original.stacks.setStackInSlot(1, ItemStack(Items.GOLD_NUGGET, 2))
                replacement.stacks.setStackInSlot(1, ItemStack(Items.CHARCOAL, 3))
                val host = DynamicInventoryTestHost(player)
                var entered = false
                var replacements = 0
                fun replace() {
                    if (++replacements == 1) install(player, BAND to replacement)
                }
                val click = Consumer<ItemStackedOnOtherEvent> { event ->
                    if (event.player === player && event.carriedItem.`is`(Items.APPLE)) {
                        entered = true
                        if (!replaceInPolicy) replace()
                    }
                }
                val equip = Consumer<CurioCanEquipEvent> { event ->
                    if (event.entity === player && event.stack.`is`(Items.APPLE)) {
                        event.equipResult = TriState.TRUE
                        if (replaceInPolicy && entered && replacements == 0) replace()
                    }
                }
                NeoForge.EVENT_BUS.addListener(click)
                NeoForge.EVENT_BUS.addListener(equip)
                try {
                    val expanded = requireNotNull(host.expand(ACCESSORIES_ID).stock).stock.dynamicGroups.single()
                    val target = DynamicSlotTarget(ACCESSORIES_ID, expanded.generation, expanded.slots.first().key)
                    val menu = player.containerMenu
                    menu.carried = ItemStack(Items.APPLE, 4)
                    val receipt = host.click(host.capture(target, button = 1))
                    val newGeneration = receipt.stock.dynamicGroups.single().generation
                    assert(entered && replacements == 1 && newGeneration != expanded.generation,
                        "a noncancelling native ${if (replaceInPolicy) "equip policy" else "stacking listener"} replaced the actual group during placement")
                    assert(menu.carried.`is`(Items.APPLE) && menu.carried.count == 4 &&
                        original.stacks.getStackInSlot(0).isEmpty && replacement.stacks.getStackInSlot(0).isEmpty &&
                        original.stacks.getStackInSlot(1).count == 2 && replacement.stacks.getStackInSlot(1).count == 3,
                        "the reentrant replacement cannot consume cursor into detached or replacement stock")
                    val stale = host.click(host.capture(target))
                    assert(stale.status != 0 && menu.carried.count == 4 && replacements == 1,
                        "the preceding generation is rejected even at the same semantic position and capacity")
                } finally {
                    NeoForge.EVENT_BUS.unregister(click)
                    NeoForge.EVENT_BUS.unregister(equip)
                    host.retire()
                }
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun reentrantEquipCloseRevokesTheReusedInventoryMenuBeforePlacement(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val group = group(player)
            install(player, BAND to group)
            val menu = player.inventoryMenu
            assert(player.containerMenu === menu, "the regression is the reused native backpack Menu")
            player.inventory.setItem(0, ItemStack(Items.CHARCOAL, 2))
            val before = player.inventory.items.map(ItemStack::copy)
            val host = DynamicInventoryTestHost(player)
            var stackingEvent = false
            var closes = 0
            val stacking = Consumer<ItemStackedOnOtherEvent> { event ->
                if (event.player === player && event.carriedItem.`is`(Items.APPLE)) stackingEvent = true
            }
            val equip = Consumer<CurioCanEquipEvent> { event ->
                if (event.entity === player && event.stack.`is`(Items.APPLE)) {
                    event.equipResult = TriState.TRUE
                    // Stock probes also post this policy event. Retire only during the real
                    // insertion, after vanilla emitted ItemStackedOnOtherEvent.
                    if (stackingEvent && closes == 0) {
                        closes++
                        player.doCloseContainer()
                        assert(player.containerMenu === menu && menu.carried.count == 4,
                            "native close reused InventoryMenu and deferred restoring the cursor until this click exits")
                    }
                }
            }
            NeoForge.EVENT_BUS.addListener(stacking)
            NeoForge.EVENT_BUS.addListener(equip)
            try {
                val expanded = requireNotNull(host.expand(ACCESSORIES_ID).stock).stock
                val slots = expanded.dynamicGroups.single()
                val target = DynamicSlotTarget(ACCESSORIES_ID, slots.generation, slots.slots.first().key)
                menu.carried = ItemStack(Items.APPLE, 4)
                val captured = host.capture(target, button = 1)
                val receipt = host.click(captured)
                val after = host.stock()
                assert(closes == 1 && after.epoch != expanded.epoch && after.dynamicGroups.isEmpty() && receipt.nativeStateId < 0,
                    "close retired the old epoch; it did not produce a qualified receipt")
                assert(player.containerMenu === menu && CuriosApi.getCuriosInventory(player).orElseThrow().curios[BAND] === group &&
                    group.stacks.getStackInSlot(0).isEmpty && group.cosmeticStacks.getStackInSlot(0).isEmpty && menu.carried.isEmpty,
                    "unchanged Menu and backing identities cannot resurrect a revoked slot or cursor")
                val returned = player.inventory.items
                assert(returned.filter { it.`is`(Items.APPLE) }.sumOf { it.count } == 4 &&
                    before.indices.all { ItemStack.matches(before[it], if (returned[it].`is`(Items.APPLE)) ItemStack.EMPTY else returned[it]) },
                    "the held stack returned to the original inventory exactly once without modifying other items")
                assert(host.click(captured).nativeStateId < 0 && closes == 1 && group.stacks.getStackInSlot(0).isEmpty,
                    "even replaying the exact old request cannot use the retired slot")
            } finally {
                NeoForge.EVENT_BUS.unregister(stacking)
                NeoForge.EVENT_BUS.unregister(equip)
                host.retire()
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun reentrantNativeExtractionRejectsAfterRealUnequipPolicyWithoutMovingItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val original = group(player)
            val replacement = group(player)
            install(player, BAND to original)
            original.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            replacement.stacks.setStackInSlot(0, ItemStack(Items.CARROT, 3))
            val realSlot = page(player).cells.first().slot(player)
            var callbacks = 0
            val unequip = Consumer<CurioCanUnequipEvent> { event ->
                if (event.entity === player && event.slotContext.index() == 0) {
                    callbacks++
                    install(player, BAND to replacement)
                    event.unequipResult = TriState.TRUE
                }
            }
            NeoForge.EVENT_BUS.addListener(unequip)
            try {
                // A direct real Slot removal isolates actual extraction (no simulated mayPickup
                // probes from a stock receipt); the host uses this same removal implementation.
                assert(realSlot.remove(1).isEmpty && callbacks == 1 &&
                    original.stacks.getStackInSlot(0).count == 4 && replacement.stacks.getStackInSlot(0).count == 3 &&
                    player.containerMenu.carried.isEmpty, "the second native policy boundary is checked before committing extractItem")
                assert(!realSlot.mayPickup(player) && !realSlot.mayPlace(ItemStack(Items.APPLE)),
                    "neither native predicate will run policy against stale storage")
            } finally { NeoForge.EVENT_BUS.unregister(unequip) }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun authenticatedPagingRenderingReplacementAndLifecycleStayPlayerScoped(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val band = group(player, size = 50)
            val noToggle = group(player, "no_toggle", 1, cosmetics = false, toggle = false)
            val foreign = group(other, size = 50)
            install(player, BAND to band, "no_toggle" to noToggle)
            install(other, BAND to foreign)
            val host = DynamicInventoryTestHost(player)
            val otherHost = DynamicInventoryTestHost(other)
            try {
                val bandKey = CuriosAddress(BAND, 49, true).key
                val start = host.expand(ACCESSORIES_ID)
                val first = requireNotNull(start.stock).stock.dynamicGroups.single()
                val secondPage = CuriosPageRequest(1, true)
                val noPermission = host.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(first.generation, bandKey, false))
                assert(noPermission.result == CommandFinal.Rejected(CommandRejection.TARGET_MISSING), "off-page address is not authorized")
                val pageChange = host.command(CuriosCommands.SELECT_PAGE, SelectCuriosPage(first.generation, secondPage))
                val current = requireNotNull(pageChange.stock).stock.dynamicGroups.single()
                val display = requireNotNull(CuriosPage.decode(current.metadata, current.slots.size))
                assert(pageChange.result is CommandFinal.Completed && current.generation != first.generation &&
                    display.selected == secondPage && current.slots.map { it.key } == listOf(
                    CuriosAddress(BAND, 48, true).key, bandKey, CuriosAddress("no_toggle", 0, false).key),
                    "a real visible-page change retires prior stock and sends ordered semantic addresses")
                band.stacks.setStackInSlot(49, ItemStack(Items.APPLE))
                band.cosmeticStacks.setStackInSlot(49, ItemStack(Items.CARROT, 3))
                band.activeStates[49] = false
                val disallowed = host.command(CuriosCommands.SET_RENDERING,
                    SetCuriosRendering(current.generation, CuriosAddress("no_toggle", 0, false).key, false))
                assert(disallowed.result == CommandFinal.Rejected(CommandRejection.UNAUTHORIZED) && noToggle.renders[0],
                    "Curios must permit rendering control on the current exact type")
                val foreignStart = otherHost.expand(ACCESSORIES_ID)
                val foreignGen = requireNotNull(foreignStart.stock).stock.dynamicGroups.single().generation
                assert(foreignGen != current.generation, "player generations are isolated")
                val rejected = otherHost.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                assert(rejected.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) && foreign.renders[49],
                    "another actual player's generation cannot mutate this player's corresponding slot")
                val applied = host.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                val updated = requireNotNull(applied.stock).stock.dynamicGroups.single()
                val updatedFlags = requireNotNull(CuriosPage.decode(updated.metadata, updated.slots.size)).cells[1]
                assert(applied.result is CommandFinal.Completed && !band.renders[49] && band.renders[1] &&
                    !updatedFlags.rendering && !updatedFlags.active && updatedFlags.toggleAllowed &&
                    updated.slots[1].active && band.stacks.getStackInSlot(49).count == 1 && band.cosmeticStacks.getStackInSlot(49).count == 3,
                    "authoritative render command changes the real index, not the flattened index or either item")

                val replacement = group(player, size = 50)
                replacement.cosmeticStacks.setStackInSlot(49, ItemStack(Items.CHARCOAL, 2))
                install(player, BAND to replacement, "no_toggle" to noToggle)
                val staleAction = host.click(host.capture(DynamicSlotTarget(ACCESSORIES_ID, current.generation, bandKey)))
                val staleRender = host.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                val stalePaging = host.command(CuriosCommands.SELECT_PAGE, SelectCuriosPage(current.generation, CuriosPageRequest()))
                assert(staleAction.status != 0 && staleRender.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) &&
                    stalePaging.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) && player.containerMenu.carried.isEmpty &&
                    replacement.renders[49] && replacement.cosmeticStacks.getStackInSlot(49).count == 2,
                    "same-sized replacement retires the old slot, paging and render commands")

                replacement.cosmeticStacks.setStackInSlot(49, ItemStack.EMPTY)
                val late = host.stock().dynamicGroups.single()
                replacement.shrink(48)
                assert(host.stock().dynamicGroups.isEmpty(), "pending Curios resize is not driven by a host observation")
                replacement.update()
                val shrunk = host.stock().dynamicGroups.single()
                val clamped = requireNotNull(CuriosPage.decode(shrunk.metadata, shrunk.slots.size))
                assert(shrunk.generation != late.generation && clamped.pages == 1 && clamped.selected == CuriosPageRequest(cosmetic = true) &&
                    shrunk.slots.none { it.key == bandKey },
                    "live native shrink clamps the gone page while keeping the surviving inventory category")
                host.expand(ACCESSORIES_ID, expanded = false)
                assert(host.stock().dynamicGroups.isEmpty(), "collapse revokes the dynamic group")
                val fresh = requireNotNull(host.expand(ACCESSORIES_ID).stock).stock.dynamicGroups.single()
                val freshDisplay = requireNotNull(CuriosPage.decode(fresh.metadata, fresh.slots.size))
                assert(fresh.generation != current.generation && freshDisplay.selected == CuriosPageRequest(),
                    "re-expansion obtains a fresh page and authority; it does not restore old UI selection")
                val oldIntent = host.capture(DynamicSlotTarget(ACCESSORIES_ID, fresh.generation, fresh.slots.first().key))
                host.retire()
                val retired = host.click(oldIntent)
                assert(retired.status != 0 && retired.nativeStateId < 0 && player.containerMenu.carried.isEmpty,
                    "retired host cannot send an applicable old inventory receipt to the live cursor")
            } finally {
                otherHost.retire()
                host.retire()
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nativePagesBoundOnlyVisibleCellsAndUseIndependentRealHandlers(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val first = group(player, BAND, 134)
            val hidden = group(player, "invisible", 7, visible = false)
            val last = group(player, "functional_only", 5, cosmetics = false, toggle = false)
            install(player, BAND to first, "invisible" to hidden, "functional_only" to last)
            val native = player.containerMenu.slots.toList()
            val functional = page(player, 2)
            val cosmetic = page(player, Int.MAX_VALUE, true)
            assert(functional.display.pages == 3 && cosmetic.display.selected.page == 2 &&
                page(player).cells.size == 48 && cosmetic.cells.size == 43, "native page limit must not truncate the 139 visible real positions")
            assert(cosmetic.cells.first().address.index == 96 &&
                cosmetic.cells.take(38).all { it.address.cosmetic && it.backing === first.cosmeticStacks } &&
                cosmetic.cells.takeLast(5).all { !it.address.cosmetic && it.backing === last.stacks },
                "cosmetic mode substitutes only capable groups and preserves real index and native order")
            assert(functional.cells.first().backing === first.stacks && functional.cells.first().address.key != cosmetic.cells.first().address.key,
                "functional and cosmetic positions never alias")
            assert(CuriosPage.decode(cosmetic.display.encode(), cosmetic.cells.size) == cosmetic.display,
                "metadata keeps bounded atomic page state with no item contents")
            assert(page(other).cells.none { it.backing === first.stacks } &&
                player.containerMenu.slots.zip(native).all { (actual, prior) -> actual === prior } &&
                player.containerMenu.slots.size == native.size, "real players and the host's original native slots stay separate")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nativeRuntimeResizeReturnsFunctionalTailButLosesCosmeticTailIn951(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = group(player)
            install(player, BAND to group)
            val baseline = page(player)
            val cosmeticBaseline = page(player, cosmetic = true)
            val apples = owned(player, Items.APPLE)
            val carrots = owned(player, Items.CARROT)
            val modifier = ResourceLocation.fromNamespaceAndPath("latticeui_compat", "equip_expansion")
            val equipped = ItemStack(Items.PRISMARINE_SHARD)
            CuriosApi.addSlotModifier(equipped, BAND, modifier, 2.0, AttributeModifier.Operation.ADD_VALUE, BAND)
            group.stacks.setStackInSlot(0, equipped)
            val nativeTick = CuriosEventHandler()
            nativeTick.tick(EntityTickEvent.Post(player))
            val expanded = page(player)
            assert(expanded.cells.size == 4 && page(player, cosmetic = true).cells.size == 4 && expanded.structure != baseline.structure,
                "native equipment modifier expands both handlers, invalidating the previous real slot generation")
            group.stacks.setStackInSlot(3, ItemStack(Items.APPLE, 3))
            group.cosmeticStacks.setStackInSlot(3, ItemStack(Items.CARROT, 2))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.GOLD_NUGGET))

            group.stacks.setStackInSlot(0, ItemStack.EMPTY)
            nativeTick.tick(EntityTickEvent.Post(player))
            val functional = page(player)
            val cosmetic = page(player, cosmetic = true)
            inventory.handleInvalidStacks()
            inventory.handleInvalidStacks()
            assert(functional.cells.size == 2 && cosmetic.cells.size == 2 &&
                functional.structure != baseline.structure && cosmetic.structure != cosmeticBaseline.structure,
                "native modifier removal truncates both true handlers without reviving the old request")
            assert(owned(player, Items.APPLE) == apples + 3 && owned(player, Items.CARROT) == carrots &&
                group.cosmeticStacks.getStackInSlot(0).`is`(Items.GOLD_NUGGET),
                "upstream 9.5.1 queues only functional tail items; cosmetic tail is gone and never returned")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun observingPendingResizeOrReloadNeverRunsNativeMutation(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val band = group(player)
            install(player, BAND to band)
            val functional = band.stacks
            val cosmetic = band.cosmeticStacks
            functional.setStackInSlot(1, ItemStack(Items.APPLE, 3))
            cosmetic.setStackInSlot(1, ItemStack(Items.CARROT, 2))
            val prior = page(player).cells[1].slot(player)
            band.shrink(1)
            // Curios' own dirty signal can be drained independently (e.g. its clear-cache
            // guard leaves update pending). Only the observed flag is authoritative.
            inventory.updatingInventories.clear()
            assert(CuriosInventory.page(player, CuriosPageRequest()) == null &&
                CuriosSources.resolve(player, CuriosSources.Position(BAND, 1)) == null &&
                !prior.mayPickup(player) && !prior.mayPlace(ItemStack(Items.APPLE)) &&
                functional.slots == 2 && cosmetic.slots == 2 &&
                functional.getStackInSlot(1).count == 3 && cosmetic.getStackInSlot(1).count == 2,
                "host, source and prior validation must not drive Curios' pending modifier or cosmetic truncation")
            band.update()
            assert(page(player).cells.size == 1 && functional.slots == 1 && cosmetic.slots == 1,
                "only the native Curios update settles the shrink")
            val tag = inventory.writeTag()
            inventory.readTag(tag)
            assert(CuriosInventory.page(player, CuriosPageRequest()) == null &&
                CuriosSources.positions(player).isEmpty() && inventory.curios[BAND] === band,
                "observation does not initialize Curios' deserialized attachment")
            assert(CuriosApi.getCuriosInventory(player).orElseThrow().curios[BAND] !== band,
                "Curios' own capability access initializes the pending attachment")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nativeDatapackResyncReplacesHandlersAndReturnsBothRemovedCategories(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            assert(CuriosApi.getPlayerSlots(player).getValue(BAND).size == 2, "real datapack fixture defines two slots")
            val oversized = group(player, BAND, 4)
            val removed = group(player, "no_longer_configured", 1)
            install(player, BAND to oversized, "no_longer_configured" to removed)
            oversized.stacks.setStackInSlot(3, ItemStack(Items.APPLE, 3))
            oversized.cosmeticStacks.setStackInSlot(3, ItemStack(Items.CARROT, 2))
            removed.stacks.setStackInSlot(0, ItemStack(Items.CHARCOAL))
            removed.cosmeticStacks.setStackInSlot(0, ItemStack(Items.GOLD_NUGGET))
            val before = page(player)
            val apples = owned(player, Items.APPLE)
            val carrots = owned(player, Items.CARROT)
            val charcoal = owned(player, Items.CHARCOAL)
            val gold = owned(player, Items.GOLD_NUGGET)
            CuriosEventHandler().onDatapackSync(OnDatapackSyncEvent(player.server.playerList, player))
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val after = page(player)
            inventory.handleInvalidStacks()
            inventory.handleInvalidStacks()
            assert(after.structure != before.structure && inventory.curios[BAND] !== oversized &&
                after.cells.count { it.address.identifier == BAND } == 2 && "no_longer_configured" !in inventory.curios,
                "native datapack path retires removed types and rebuilds the current handler")
            assert(owned(player, Items.APPLE) == apples + 3 && owned(player, Items.CARROT) == carrots + 2 &&
                owned(player, Items.CHARCOAL) == charcoal + 1 && owned(player, Items.GOLD_NUGGET) == gold + 1,
                "distinct from live modifier resize: Curios' own reload returns both removed categories exactly once")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun functionalQueryAndWatchedNativeWritesAreBeforeMutationAndDoNotSeeCosmetics(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val real = group(player, visible = false)
            val foreign = group(other)
            install(player, BAND to real)
            install(other, BAND to foreign)
            real.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            real.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT, 2))
            val address = CuriosSources.Position(BAND, 0)
            val at = requireNotNull(CuriosSources.resolve(player, address))
            assert(at.stack.`is`(Items.APPLE) && CuriosSources.positions(player).count() == 2 && page(player).cells.isEmpty(),
                "hidden functional inventory is real carried stock, unlike cosmetics or GUI visibility")
            val calls = mutableListOf<Pair<Int, Int>>()
            requireNotNull(CuriosSources.watchHandlerMutation(at) { old ->
                calls += old.count to real.stacks.getStackInSlot(0).count
            }).use {
                real.stacks.extractItem(0, 1, true)
                real.cosmeticStacks.extractItem(0, 1, false)
                foreign.stacks.setStackInSlot(0, ItemStack(Items.APPLE))
                assert(calls.isEmpty(), "simulation, cosmetics and another player must not revoke this position")
                real.stacks.extractItem(0, 1, false)
                assert(calls == listOf(4 to 4) && real.stacks.getStackInSlot(0).count == 3,
                    "guard sees original live quantity before the real extraction")
            }
            assert(CuriosSources.watchHandlerMutation(at) {} == null, "a changed observed stack cannot enroll a stale watch")
            real.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            assert(CuriosSources.watchHandlerMutation(at) {} == null, "restoring equal stack data cannot revive an old mutation token")
            real.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 3))
            val newSource = requireNotNull(CuriosSources.resolve(player, address))
            requireNotNull(CuriosSources.watchHandlerMutation(newSource) { old ->
                calls += old.count to requireNotNull(CuriosSources.resolve(player, address)).stack.count
            }).use {
                install(player)
                install(player, BAND to real)
                assert(calls.last() == (3 to 3) && CuriosSources.watchHandlerMutation(newSource) {} == null,
                    "replacement signals before detachment; identical handler reinstatement cannot revive the stale watch")
            }
            val newer = requireNotNull(CuriosSources.resolve(player, address))
            requireNotNull(CuriosSources.watchHandlerMutation(newer) { error("closed subscriber received a mutation") }).close()
            real.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 5))
            assert(calls.size == 2, "notifications are one-shot and a disposed subscriber is not retained")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nonfatalSourceObserverFailureCannotInterruptNativeWrite(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val installed = group(player)
            install(player, BAND to installed)
            installed.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            val source = requireNotNull(CuriosSources.resolve(player, CuriosSources.Position(BAND, 0)))
            var callbacks = 0
            requireNotNull(CuriosSources.watchHandlerMutation(source) { stack ->
                if (stack.count == 4) callbacks++
                throw LinkageError("test-only observer failure")
            }).use {
                installed.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 3))
                installed.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 2))
                assert(callbacks == 1 && installed.stacks.getStackInSlot(0).count == 2,
                    "nonfatal observer failure does not interrupt either real handler write or resurrect its watch")
            }
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nativeSlotsKeepRestrictionsAndEquipCallbackForBothInventoryCategories(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            // Vanilla's logical player tick (not ServerPlayer.tick) clears Entity.firstTick.
            // The embedded GameTest connection need not advance that native player state.
            player.doTick()
            assert(!(player as AccessorEntity).firstTick, "native equip callback fixture requires Entity.firstTick == false")
            val group = group(player)
            install(player, BAND to group)
            val equipped = mutableListOf<Int>()
            val validations = mutableListOf<Boolean>()
            CuriosApi.registerCurio(Items.PRISMARINE_SHARD, object : ICurioItem {
                override fun onEquipFromUse(context: SlotContext, stack: ItemStack) {
                    if (context.entity() === player) equipped += context.index()
                }
            })
            val restrictions = Consumer<CurioCanEquipEvent> { event ->
                if (event.entity === player) {
                    validations += event.slotContext.cosmetic()
                    event.equipResult = if (event.stack.`is`(Items.PRISMARINE_SHARD)) TriState.TRUE else TriState.FALSE
                }
            }
            val removal = Consumer<CurioCanUnequipEvent> { event ->
                if (event.entity === player && event.slotContext.cosmetic()) event.unequipResult = TriState.FALSE
            }
            NeoForge.EVENT_BUS.addListener(restrictions)
            NeoForge.EVENT_BUS.addListener(removal)
            try {
                assert(CuriosApi.getCurio(ItemStack(Items.PRISMARINE_SHARD)).isPresent,
                    "the runtime Curios item capability must see the test registration")
                val functional = page(player).cells[0].slot(player)
                val cosmetic = page(player, cosmetic = true).cells[1].slot(player)
                assert(functional.safeInsert(ItemStack(Items.APPLE)).`is`(Items.APPLE) && functional.item.isEmpty,
                    "Curios' real item validation rejects an incompatible item")
                assert(functional.safeInsert(ItemStack(Items.PRISMARINE_SHARD)).isEmpty &&
                    cosmetic.safeInsert(ItemStack(Items.PRISMARINE_SHARD)).isEmpty,
                    "valid interactions set the corresponding real storage cells")
                assert(equipped == listOf(0, 1),
                    "native equip-from-use must fire once for each true slot; observed indices: $equipped")
                assert(validations.containsAll(listOf(false, true)),
                    "native validators must distinguish both categories; observed cosmetic flags: $validations")
                assert(functional.mayPickup(player) && !cosmetic.mayPickup(player) && cosmetic.remove(1).isEmpty &&
                    group.cosmeticStacks.getStackInSlot(1).`is`(Items.PRISMARINE_SHARD),
                    "Curios extraction restrictions apply to the real cosmetic handler")
            } finally {
                NeoForge.EVENT_BUS.unregister(restrictions)
                NeoForge.EVENT_BUS.unregister(removal)
                CuriosApi.registerCurio(Items.PRISMARINE_SHARD, object : ICurioItem {})
            }
        }
        helper.succeed()
    }
}
