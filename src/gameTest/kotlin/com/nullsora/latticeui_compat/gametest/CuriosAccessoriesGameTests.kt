package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlots.MAX_SLOTS_PER_GROUP
import com.nullsora.latticeui.gametest.DynamicInventoryTestHost
import com.nullsora.latticeui.shared.actions.DynamicSlotGroupRef
import com.nullsora.latticeui.shared.actions.DynamicSlotTarget
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.curios.binding.CuriosVersions
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosStock
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosViewRequest
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_CURIO_STRIP_SLOTS
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosView
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import com.nullsora.latticeui_compat.integration.curios.target.CuriosInventory
import com.nullsora.latticeui_compat.integration.curios.target.CuriosObservation
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSourceHooks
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
import net.neoforged.fml.ModList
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

    private fun selectedVersion(): String {
        val version = ModList.get().getModContainerById("curios").orElseThrow().modInfo.version.toString()
        assert(CuriosVersions.SELECTION.matches(version) && CuriosVersions.SELECTION.registered(),
            "Curios Mixin selection and registration must match runtime $version")
        return version
    }

    private fun owned(player: ServerPlayer, item: Item): Int =
        player.inventory.countItem(item) +
            player.serverLevel().getEntitiesOfClass(ItemEntity::class.java, player.boundingBox.inflate(8.0))
                .filter { it.item.`is`(item) }.sumOf { it.item.count }

    private fun assertRemoved(player: ServerPlayer, version: String, item: Item, before: Int, expectedReturn: Int) {
        val returned = owned(player, item) - before
        val retained = CuriosApi.getCuriosInventory(player).orElseThrow().curios.values.sumOf { group ->
            listOf(group.stacks, group.cosmeticStacks).sumOf { handler ->
                (0 until handler.slots).sumOf { index ->
                    val stack = handler.getStackInSlot(index)
                    if (stack.`is`(item)) stack.count else 0
                }
            }
        }
        assert(returned == expectedReturn && retained == 0,
            "Curios $version $item: expected $expectedReturn returned, got $returned in inventory/drops and $retained in remaining slots")
    }

    private fun view(player: ServerPlayer, tailStart: Int = MAX_CURIO_STRIP_SLOTS, cosmetic: Boolean = false) =
        requireNotNull(CuriosInventory.view(player, CuriosViewRequest(tailStart, cosmetic)))

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun actualHostSlotsUseOneCursorAndNativeRulesInBothMenus(helper: GameTestHelper) {
        val version = selectedVersion()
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
                assert(CuriosObservation.attachment(player) != null && CuriosObservation.read(group) != null &&
                    CuriosSourceHooks.extractionAvailable(), "Curios $version requires both observers and the extraction guard")
                assert(CuriosSourceHooks.available(), "Curios $version requires mutation, resize, replacement and active guards")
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
                    assert(functional.slots.map { it.source } == (0..2).map {
                        SourceAddress(ResourceLocation.parse("latticeui_compat:curios_function"), it, "i:$BAND")
                    }, "both hosts receive semantic carried positions for functional Curios slots")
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
                    val selection = host.command(CuriosCommands.SELECT_VIEW,
                        SelectCuriosView(functional.generation, CuriosViewRequest(cosmetic = true)))
                    assert(selection.result is CommandFinal.Completed, "mode is server-authorized")
                    val cosmetic = requireNotNull(selection.stock).stock.dynamicGroups.single()
                    assert(cosmetic.slots.all { it.source == null }, "cosmetic cells cannot target carried access")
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
            val realSlot = view(player).cells.first().slot(player)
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
    fun authenticatedWindowsRenderingReplacementAndLifecycleStayPlayerScoped(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val band = group(player, size = 150)
            val noToggle = group(player, "no_toggle", 1, cosmetics = false, toggle = false)
            val foreign = group(other, size = 150)
            install(player, BAND to band, "no_toggle" to noToggle)
            install(other, BAND to foreign)
            val host = DynamicInventoryTestHost(player)
            val otherHost = DynamicInventoryTestHost(other)
            try {
                val lateIndex = 149
                val functionalKey = CuriosAddress(BAND, lateIndex, false).key
                val bandKey = CuriosAddress(BAND, lateIndex, true).key
                val fallbackKey = CuriosAddress("no_toggle", 0, false).key
                band.stacks.setStackInSlot(lateIndex, ItemStack(Items.APPLE))
                band.cosmeticStacks.setStackInSlot(lateIndex, ItemStack(Items.CARROT, 3))

                val first = requireNotNull(host.expand(ACCESSORIES_ID).stock).stock.dynamicGroups.single()
                val firstDisplay = requireNotNull(CuriosStock.decode(first.metadata, first.slots.size))
                assert(firstDisplay.total == 151 && first.slots.size == MAX_SLOTS_PER_GROUP &&
                    firstDisplay.stockIndex(lateIndex) == null, "the initial stock is bounded without losing the total")
                val noPermission = host.command(CuriosCommands.SET_RENDERING,
                    SetCuriosRendering(first.generation, functionalKey, false))
                assert(noPermission.result == CommandFinal.Rejected(CommandRejection.TARGET_MISSING), "off-window address is not authorized")
                val tail = CuriosViewRequest(firstDisplay.windowStart(lateIndex))
                val invalid = host.command(CuriosCommands.SELECT_VIEW, SelectCuriosView(first.generation, tail.copy(tailStart = tail.tailStart + 1)))
                assert(invalid.result == CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS) &&
                    host.stock().dynamicGroups.single().generation == first.generation, "a noncanonical request cannot change the current window")

                val windowRequest = SelectCuriosView(first.generation, tail)
                val windowChange = host.command(CuriosCommands.SELECT_VIEW, windowRequest)
                val shifted = requireNotNull(windowChange.stock).stock.dynamicGroups.single()
                val shiftedDisplay = requireNotNull(CuriosStock.decode(shifted.metadata, shifted.slots.size))
                assert(windowChange.result is CommandFinal.Completed && shifted.generation != first.generation &&
                    shiftedDisplay.selected == tail && shifted.slots.size == MAX_SLOTS_PER_GROUP &&
                    shifted.slots.take(MAX_CURIO_STRIP_SLOTS).map { it.key } == first.slots.take(MAX_CURIO_STRIP_SLOTS).map { it.key } &&
                    shifted.slots.takeLast(2).map { it.key } == listOf(functionalKey, fallbackKey),
                    "window movement retains the strip keys and supplies late physical slots under a fresh generation")
                assert(host.command(CuriosCommands.SELECT_VIEW, windowRequest).result == CommandFinal.Rejected(CommandRejection.STALE_TARGET),
                    "a request for an upcoming window must qualify against the generation it actually follows")
                val stalePrefix = host.capture(DynamicSlotTarget(ACCESSORIES_ID, first.generation, first.slots.first().key))
                assert(host.click(stalePrefix).status != 0, "even the same prefix key cannot reuse a prior window generation")

                val latePickup = host.capture(DynamicSlotTarget(ACCESSORIES_ID, shifted.generation, functionalKey))
                val picked = host.click(latePickup)
                assert(picked.status == 0 && picked.stock.cursor.`is`(Items.APPLE) && band.stacks.getStackInSlot(lateIndex).isEmpty &&
                    band.cosmeticStacks.getStackInSlot(lateIndex).count == 3,
                    "a late visible key uses the original functional handler and the single host cursor")
                assert(host.click(latePickup).status != 0 && player.containerMenu.carried.`is`(Items.APPLE) &&
                    band.stacks.getStackInSlot(lateIndex).isEmpty, "replaying the same late click cannot apply it twice")
                val returned = player.containerMenu.carried
                player.containerMenu.carried = ItemStack.EMPTY
                band.stacks.setStackInSlot(lateIndex, returned)

                val mode = CuriosViewRequest(cosmetic = true)
                val modeChange = host.command(CuriosCommands.SELECT_VIEW, SelectCuriosView(shifted.generation, mode))
                val cosmeticStart = requireNotNull(modeChange.stock).stock.dynamicGroups.single()
                val startDisplay = requireNotNull(CuriosStock.decode(cosmeticStart.metadata, cosmeticStart.slots.size))
                assert(modeChange.result is CommandFinal.Completed && cosmeticStart.generation != shifted.generation &&
                    startDisplay.selected == mode && cosmeticStart.slots.first().key == CuriosAddress(BAND, 0, true).key &&
                    startDisplay.stockIndex(lateIndex) == null, "the same command switches category and the requested window resets to the prefix")
                val cosmeticTail = tail.copy(cosmetic = true)
                val cosmeticChange = host.command(CuriosCommands.SELECT_VIEW, SelectCuriosView(cosmeticStart.generation, cosmeticTail))
                val current = requireNotNull(cosmeticChange.stock).stock.dynamicGroups.single()
                val display = requireNotNull(CuriosStock.decode(current.metadata, current.slots.size))
                val stockIndex = requireNotNull(display.stockIndex(lateIndex))
                assert(cosmeticChange.result is CommandFinal.Completed && display.selected == cosmeticTail &&
                    current.slots.takeLast(2).map { it.key } == listOf(bandKey, fallbackKey),
                    "cosmetic mode retains the late logical order and falls back to real functional-only slots")
                band.activeStates[lateIndex] = false
                val disallowed = host.command(CuriosCommands.SET_RENDERING,
                    SetCuriosRendering(current.generation, fallbackKey, false))
                assert(disallowed.result == CommandFinal.Rejected(CommandRejection.UNAUTHORIZED) && noToggle.renders[0],
                    "Curios must permit rendering control on the current exact type")
                val foreignStart = otherHost.expand(ACCESSORIES_ID)
                val foreignGen = requireNotNull(foreignStart.stock).stock.dynamicGroups.single().generation
                assert(foreignGen != current.generation, "player generations are isolated")
                val rejected = otherHost.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                assert(rejected.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) && foreign.renders[lateIndex],
                    "another actual player's generation cannot mutate this player's corresponding slot")
                val applied = host.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                val updated = requireNotNull(applied.stock).stock.dynamicGroups.single()
                val updatedFlags = requireNotNull(CuriosStock.decode(updated.metadata, updated.slots.size)).cells[stockIndex]
                assert(applied.result is CommandFinal.Completed && !band.renders[lateIndex] && band.renders[stockIndex] &&
                    !updatedFlags.rendering && !updatedFlags.active && updatedFlags.toggleAllowed &&
                    updated.slots[stockIndex].active &&
                    band.stacks.getStackInSlot(lateIndex).count == 1 && band.cosmeticStacks.getStackInSlot(lateIndex).count == 3,
                    "authoritative render command changes the real index, not the flattened index or either item")

                val replacement = group(player, size = 150)
                replacement.cosmeticStacks.setStackInSlot(lateIndex, ItemStack(Items.CHARCOAL, 2))
                install(player, BAND to replacement, "no_toggle" to noToggle)
                val staleAction = host.click(host.capture(DynamicSlotTarget(ACCESSORIES_ID, current.generation, bandKey)))
                val staleRender = host.command(CuriosCommands.SET_RENDERING, SetCuriosRendering(current.generation, bandKey, false))
                val staleView = host.command(CuriosCommands.SELECT_VIEW, SelectCuriosView(current.generation, CuriosViewRequest()))
                assert(staleAction.status != 0 && staleRender.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) &&
                    staleView.result == CommandFinal.Rejected(CommandRejection.STALE_TARGET) && player.containerMenu.carried.isEmpty &&
                    replacement.renders[lateIndex] && replacement.cosmeticStacks.getStackInSlot(lateIndex).count == 2,
                    "same-sized replacement retires the old slot, view and render commands")

                replacement.cosmeticStacks.setStackInSlot(lateIndex, ItemStack.EMPTY)
                val late = host.stock().dynamicGroups.single()
                replacement.shrink(148)
                assert(host.stock().dynamicGroups.isEmpty(), "pending Curios resize is not driven by a host observation")
                replacement.update()
                val shrunk = host.stock().dynamicGroups.single()
                val clamped = requireNotNull(CuriosStock.decode(shrunk.metadata, shrunk.slots.size))
                assert(shrunk.generation != late.generation && clamped.total == 3 && clamped.selected == mode &&
                    shrunk.slots.none { it.key == bandKey },
                    "live native shrink clamps the vanished window while keeping the surviving inventory category")
                host.expand(ACCESSORIES_ID, expanded = false)
                assert(host.stock().dynamicGroups.isEmpty(), "collapse revokes the dynamic group")
                val fresh = requireNotNull(host.expand(ACCESSORIES_ID).stock).stock.dynamicGroups.single()
                val freshDisplay = requireNotNull(CuriosStock.decode(fresh.metadata, fresh.slots.size))
                assert(fresh.generation != current.generation && freshDisplay.selected == CuriosViewRequest(),
                    "re-expansion obtains fresh stock and authority; it does not restore old UI selection")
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
    fun nativeStockWindowsCoverAllVisibleCellsAndUseIndependentRealHandlers(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val other = players.create()
            val first = group(player, BAND, 233)
            val hidden = group(player, "invisible", 7, visible = false)
            val last = group(player, "functional_only", 5, cosmetics = false, toggle = false)
            install(player, BAND to first, "invisible" to hidden, "functional_only" to last)
            val native = player.containerMenu.slots.toList()
            val initial = view(player)
            val intermediate = view(player, 104)
            val functional = view(player, Int.MAX_VALUE)
            val cosmetic = view(player, Int.MAX_VALUE, true)
            assert(initial.display.total == 238 && functional.display.selected.tailStart == 142 &&
                initial.display.windowStart(Int.MIN_VALUE) == MAX_CURIO_STRIP_SLOTS && initial.display.windowStart(Int.MAX_VALUE) == 142 &&
                listOf(initial, intermediate, functional, cosmetic).all { it.cells.size == MAX_SLOTS_PER_GROUP },
                "bounded stock never truncates the real total and clamps requests at the edges")
            val orderedKeys = (0 until 233).map { CuriosAddress(BAND, it, false).key } +
                (0 until 5).map { CuriosAddress("functional_only", it, false).key }
            val allWindowKeys = listOf(initial, intermediate, functional)
                .flatMap { it.cells.map { cell -> cell.address.key } }.distinct()
            assert(allWindowKeys == orderedKeys &&
                functional.cells.take(MAX_CURIO_STRIP_SLOTS).map { it.address.key } == orderedKeys.take(MAX_CURIO_STRIP_SLOTS),
                "ordered successive stock windows reach every real visible position and preserve the strip")
            assert(functional.display.stockIndex(31) == 31 && functional.display.stockIndex(32) == null &&
                functional.display.stockIndex(141) == null && functional.display.stockIndex(142) == 32 &&
                functional.display.stockIndex(237) == MAX_SLOTS_PER_GROUP - 1 && functional.display.stockIndex(238) == null &&
                functional.display.stockIndex(-1) == null,
                "flattened stock lookup rejects gaps and resolves both the strip and the current tail")
            assert(cosmetic.cells[MAX_CURIO_STRIP_SLOTS].address.index == 142 &&
                cosmetic.cells.dropLast(5).all { it.address.cosmetic && it.backing === first.cosmeticStacks } &&
                cosmetic.cells.takeLast(5).all { !it.address.cosmetic && it.backing === last.stacks },
                "cosmetic mode substitutes only capable groups and preserves real index and native order")
            assert(functional.cells.first().backing === first.stacks && functional.cells.first().address.key != cosmetic.cells.first().address.key,
                "functional and cosmetic positions never alias")
            val encoded = cosmetic.display.encode()
            assert(CuriosStock.decode(encoded, cosmetic.cells.size) == cosmetic.display &&
                CuriosStock.decode(encoded, cosmetic.cells.size - 1) == null &&
                CuriosStock.decode(cosmetic.display.copy(selected = CuriosViewRequest(143, true)).encode(), cosmetic.cells.size) == null,
                "metadata decodes only a canonical stock window with flags for every real slot")
            assert(view(other).cells.none { it.backing === first.stacks } &&
                player.containerMenu.slots.zip(native).all { (actual, prior) -> actual === prior } &&
                player.containerMenu.slots.size == native.size, "real players and the host's original native slots stay separate")

            install(player, "invisible" to hidden, "functional_only" to last)
            val fallback = view(player, Int.MAX_VALUE, true)
            assert(fallback.display.total == 5 && !fallback.display.hasCosmetics && fallback.display.selected == CuriosViewRequest() &&
                fallback.cells.all { it.backing === last.stacks }, "hidden cosmetic groups cannot prevent fallback to the surviving functional view")

            val fits = group(player, size = MAX_SLOTS_PER_GROUP)
            install(player, BAND to fits)
            val all = view(player, Int.MAX_VALUE)
            assert(all.display.total == MAX_SLOTS_PER_GROUP && all.display.selected == CuriosViewRequest() &&
                all.cells.indices.all { all.display.stockIndex(it) == it && all.cells[it].address.index == it },
                "at the stock limit the window remains canonical and contiguous")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = TEMPLATE, batch = "compat_curios")
    fun nativeEquipmentModifierRemovalAccountsForBothTailsByVersion(helper: GameTestHelper) {
        val version = selectedVersion()
        val expectedCosmetic = when (version) {
            // Confirmed upstream loss on equipment modifier removal only, not on datapack reload.
            "9.5.1+1.21.1", "9.6.0+1.21.1", "9.6.1+1.21.1" -> 0
            else -> throw GameTestAssertException("No live shrink expectation for Curios $version")
        }
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = group(player)
            install(player, BAND to group)
            val baseline = view(player)
            val cosmeticBaseline = view(player, cosmetic = true)
            val apples = owned(player, Items.APPLE)
            val carrots = owned(player, Items.CARROT)
            val modifier = ResourceLocation.fromNamespaceAndPath("latticeui_compat", "equip_expansion")
            val equipped = ItemStack(Items.PRISMARINE_SHARD)
            CuriosApi.addSlotModifier(equipped, BAND, modifier, 2.0, AttributeModifier.Operation.ADD_VALUE, BAND)
            group.stacks.setStackInSlot(0, equipped)
            val nativeTick = CuriosEventHandler()
            nativeTick.tick(EntityTickEvent.Post(player))
            val expanded = view(player)
            assert(expanded.cells.size == 4 && view(player, cosmetic = true).cells.size == 4 && expanded.structure != baseline.structure,
                "native equipment modifier expands both handlers, invalidating the previous real slot generation")
            group.stacks.setStackInSlot(3, ItemStack(Items.APPLE, 3))
            group.cosmeticStacks.setStackInSlot(3, ItemStack(Items.CARROT, 2))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.GOLD_NUGGET))

            val menu = player.containerMenu
            val cursor = ItemStack(Items.EMERALD, 7)
            menu.carried = cursor.copy()
            group.stacks.setStackInSlot(0, ItemStack.EMPTY)
            nativeTick.tick(EntityTickEvent.Post(player))
            val functional = view(player)
            val cosmetic = view(player, cosmetic = true)
            inventory.handleInvalidStacks()
            inventory.handleInvalidStacks()
            assert(functional.cells.size == 2 && cosmetic.cells.size == 2 &&
                functional.structure != baseline.structure && cosmetic.structure != cosmeticBaseline.structure,
                "native modifier removal truncates both true handlers without reviving the old request")
            assertRemoved(player, version, Items.APPLE, apples, 3)
            assertRemoved(player, version, Items.CARROT, carrots, expectedCosmetic)
            assert(player.containerMenu === menu && ItemStack.matches(menu.carried, cursor),
                "Curios $version live shrink leaves the unique menu cursor unchanged")
            assert(group.cosmeticStacks.getStackInSlot(0).`is`(Items.GOLD_NUGGET),
                "Curios $version retains the unaffected cosmetic slot")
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
            val prior = view(player).cells[1].slot(player)
            band.shrink(1)
            // Curios' own dirty signal can be drained independently (e.g. its clear-cache
            // guard leaves update pending). Only the observed flag is authoritative.
            inventory.updatingInventories.clear()
            assert(CuriosInventory.view(player, CuriosViewRequest()) == null &&
                CuriosSources.resolve(player, CuriosSources.Position(BAND, 1)) == null &&
                !prior.mayPickup(player) && !prior.mayPlace(ItemStack(Items.APPLE)) &&
                functional.slots == 2 && cosmetic.slots == 2 &&
                functional.getStackInSlot(1).count == 3 && cosmetic.getStackInSlot(1).count == 2,
                "host, source and prior validation must not drive Curios' pending modifier or cosmetic truncation")
            band.update()
            assert(view(player).cells.size == 1 && functional.slots == 1 && cosmetic.slots == 1,
                "only the native Curios update settles the shrink")
            val tag = inventory.writeTag()
            inventory.readTag(tag)
            assert(CuriosInventory.view(player, CuriosViewRequest()) == null &&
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
        val version = selectedVersion()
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
            val before = view(player)
            val apples = owned(player, Items.APPLE)
            val carrots = owned(player, Items.CARROT)
            val charcoal = owned(player, Items.CHARCOAL)
            val gold = owned(player, Items.GOLD_NUGGET)
            val menu = player.containerMenu
            val cursor = ItemStack(Items.EMERALD, 7)
            menu.carried = cursor.copy()
            CuriosEventHandler().onDatapackSync(OnDatapackSyncEvent(player.server.playerList, player))
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val after = view(player)
            inventory.handleInvalidStacks()
            inventory.handleInvalidStacks()
            assert(after.structure != before.structure && inventory.curios[BAND] !== oversized &&
                after.cells.count { it.address.identifier == BAND } == 2 && "no_longer_configured" !in inventory.curios,
                "native datapack path retires removed types and rebuilds the current handler")
            assertRemoved(player, version, Items.APPLE, apples, 3)
            assertRemoved(player, version, Items.CARROT, carrots, 2)
            assertRemoved(player, version, Items.CHARCOAL, charcoal, 1)
            assertRemoved(player, version, Items.GOLD_NUGGET, gold, 1)
            assert(player.containerMenu === menu && ItemStack.matches(menu.carried, cursor),
                "Curios $version datapack reload leaves the unique menu cursor unchanged")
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
            assert(at.stack.`is`(Items.APPLE) && CuriosSources.positions(player).count() == 2 && view(player).cells.isEmpty(),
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
                val functional = view(player).cells[0].slot(player)
                val cosmetic = view(player, cosmetic = true).cells[1].slot(player)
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
