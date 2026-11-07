package com.nullsora.latticeui_compat.gametest

import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.commands.ServerCommands
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosControls
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosControlsSnapshot
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosIntegration
import com.nullsora.latticeui_compat.integration.curios.target.CuriosNativeDisplay
import com.nullsora.latticeui_compat.integration.curios.shared.ReadCuriosControls
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.core.registries.Registries
import net.minecraft.core.NonNullList
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.gametest.framework.GameTestServer
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.IntTag
import net.minecraft.nbt.ListTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.network.DisconnectionDetails
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.event.SlotModifiersUpdatedEvent
import top.theillusivec4.curios.api.type.capability.ICurio
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.inventory.CurioStacksHandler
import java.util.function.Consumer

@GameTestHolder("latticeui_compat")
@PrefixGameTestTemplate(false)
object CuriosControlGameTests {
    init {
        NeoForge.EVENT_BUS.addListener { event: ServerStartingEvent ->
            if (event.server is GameTestServer) {
                val template = CompoundTag().apply {
                    put("size", ListTag().apply { repeat(3) { add(IntTag.valueOf(1)) } })
                    put("blocks", ListTag())
                    put("palette", ListTag())
                    put("entities", ListTag())
                }
                event.server.structureManager.getOrCreate(ResourceLocation.fromNamespaceAndPath("latticeui_compat", "curios_control_empty"))
                    .load(event.server.registryAccess().lookupOrThrow(Registries.BLOCK), template)
            }
        }
    }

    private fun check(condition: Boolean, message: String) {
        if (!condition) throw GameTestAssertException(message)
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun productionRegistrationIsIdempotentAndListensToRealNativeResizeEvents(helper: GameTestHelper) {
        CuriosIntegration.register()
        CuriosIntegration.register()
        val readDuplicate = runCatching { ServerCommands.register(CuriosCommands.READ) { _, _ -> error("duplicate handler must never replace production read") } }.exceptionOrNull()
        val setDuplicate = runCatching { ServerCommands.register(CuriosCommands.SET_RENDERING) { _, _ -> error("duplicate handler must never replace production set") } }.exceptionOrNull()
        check(readDuplicate is IllegalArgumentException && setDuplicate is IllegalArgumentException,
            "public startup entry installs both real core handlers exactly once, without duplicate replacement")
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            // No cosmetic resize workaround: this native group has only its functional view.
            val group = CurioStacksHandler(inventory, "fixture_band", 2, true, false, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            val before = (CuriosControls.read(player) as CommandFinal.Completed).reply
            val sizes = mutableListOf<Int>()
            val listener = Consumer<SlotModifiersUpdatedEvent> { event ->
                if (event.entity === player && "fixture_band" in event.types) sizes += group.slots
            }
            NeoForge.EVENT_BUS.addListener(listener)
            try {
                group.grow(1)
                group.update()
                check(group.slots == 3, "native Curios modifier update really grows the target")
                group.shrink(1)
                group.update()
                check(group.slots == 2 && sizes == listOf(3, 2), "native Curios itself publishes both actual structure transitions")
            } finally { NeoForge.EVENT_BUS.unregister(listener) }
            check(CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 0, before.revision, false)) ==
                CommandFinal.Rejected(CommandRejection.STALE_TARGET) && group.renders.all { it } && group.stacks.getStackInSlot(0).count == 4,
                "unobserved native resize and restoration never revive old authority or move the original item")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun invalidIndicesAndIncompleteNativeSyncNeverInventControlFlagsOrMoveItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT, 2))
            val before = (CuriosControls.read(player) as CommandFinal.Completed).reply
            for (index in listOf(-1, 2, Int.MAX_VALUE)) {
                check(CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", index, before.revision, false)) ==
                    CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS), "invalid real group index is refused before native mutation: $index")
            }
            check(CuriosControls.setRendering(player, SetCuriosRendering("fixture_missing", 0, before.revision, false)) ==
                CommandFinal.Rejected(CommandRejection.TARGET_MISSING) && group.renders.all { it }, "missing group is not replaced by a page-local fallback address")
            val complete = group.syncTag.copy()
            for (field in listOf("Renders", "ActiveStates")) {
                // The target's own public sync loader creates the partial native state.
                val partial = CompoundTag().apply {
                    put(field, CompoundTag().apply { putInt("Size", 1) })
                }
                group.applySyncTag(partial)
                check(CuriosControls.read(player) == CommandFinal.Rejected(CommandRejection.UNAVAILABLE) &&
                    CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 0, before.revision, false)) ==
                    CommandFinal.Rejected(CommandRejection.UNAVAILABLE), "missing native $field is unavailable, never padded or used for mutation")
                group.applySyncTag(complete)
                val refreshed = (CuriosControls.read(player) as CommandFinal.Completed).reply
                check(refreshed.revision > before.revision && CuriosControls.setRendering(player,
                    SetCuriosRendering("fixture_band", 0, before.revision, false)) == CommandFinal.Rejected(CommandRejection.STALE_TARGET),
                    "restoring complete sync does not revive a revision retired by missing native state")
            }
            check(group.renders.all { it } && group.stacks.getStackInSlot(0).count == 4 && group.cosmeticStacks.getStackInSlot(0).count == 2 &&
                player.containerMenu === player.inventoryMenu && player.inventoryMenu.carried.isEmpty,
                "refusals and explicit native sync restoration preserve both inventories, Menu and cursor")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun boundedPagesKeepAllNativeTypesAndLifecycleNeverTransfersOldPlayerAuthority(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val groups = linkedMapOf<String, ICurioStacksHandler>()
            repeat(65) { index ->
                val id = "fixture_type_$index"
                groups[id] = CurioStacksHandler(inventory, id, 1, true, false, true, ICurio.DropRule.DEFAULT)
            }
            inventory.setCurios(groups)
            val first = (CuriosControls.read(player) as CommandFinal.Completed).reply
            val last = (CuriosControls.read(player, Int.MAX_VALUE, true) as CommandFinal.Completed).reply
            check(first.groups.size == 48 && last.groups.size == 17 && first.totalSlots == 65 && last.totalSlots == 65 &&
                last.page == 1 && last.cosmetic && last.revision == first.revision &&
                (first.groups + last.groups).map { it.identifier } == groups.keys.toList(),
                "per-page codec bounds are not a 32-type or 64-slot cap on the real player")
            check(CuriosCommands.READ.reply.decode(CuriosCommands.READ.reply.encode(first)) == first &&
                CuriosCommands.READ.reply.decode(CuriosCommands.READ.reply.encode(last)) == last,
                "both real pages retain every semantic type/index through bounded replies")
            player.health = 0f
            player.die(player.damageSources().genericKill())
            check(CuriosControls.read(player) == CommandFinal.Rejected(CommandRejection.UNAVAILABLE) &&
                CuriosControls.setRendering(player, SetCuriosRendering("fixture_type_0", 0, first.revision, false)) ==
                CommandFinal.Rejected(CommandRejection.UNAVAILABLE), "native death retires this real player's target authority")
            val next = players.create()
            val nextInventory = CuriosApi.getCuriosInventory(next).orElseThrow()
            val nextGroup = CurioStacksHandler(nextInventory, "fixture_type_0", 1, true, false, true, ICurio.DropRule.DEFAULT)
            nextInventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_type_0" to nextGroup))
            check(CuriosControls.setRendering(next, SetCuriosRendering("fixture_type_0", 0, first.revision, false)) ==
                CommandFinal.Rejected(CommandRejection.STALE_TARGET) && nextGroup.renders[0], "a new actual player does not inherit old target revision")
            next.connection.onDisconnect(DisconnectionDetails(Component.literal("Curios provider lifecycle test")))
            check(next.hasDisconnected() && CuriosControls.read(next) == CommandFinal.Rejected(CommandRejection.UNAVAILABLE),
                "the real native disconnect leaves no usable control readback")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun boundedRepliesRejectImpossiblePagesAndDuplicateNativeAddresses(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "fixture_band", 60, true, false, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            val actual = (CuriosControls.read(player, page = 1) as CommandFinal.Completed).reply
            val codec = CuriosCommands.READ.reply
            check(codec.decode(codec.encode(actual)) == actual, "real native page survives the actual bounded reply codec")
            fun rejects(action: () -> Unit): Boolean = try { action(); false } catch (_: IllegalArgumentException) { true }
            check(rejects { codec.encode(actual.copy(page = actual.pages)) }, "bounded control codec rejects a page outside its declared page count")
            val row = actual.groups.single().slots.first()
            check(rejects { codec.encode(actual.copy(groups = listOf(actual.groups.single().copy(slots = listOf(row, row))))) },
                "duplicate semantic identifier/index addresses cannot become ambiguous control rows")
            check(rejects { codec.encode(actual.copy(totalSlots = actual.groups.sumOf { it.slots.size } - 1)) } &&
                rejects { codec.encode(actual.copy(columns = 0)) } &&
                rejects { codec.encode(actual.copy(groups = listOf(actual.groups.single().copy(slots = listOf(row.copy(cosmetic = true)))), columns = 1)) },
                "native totals, nonempty geometry and cosmetic mode cannot contradict the rows")
            val first = (CuriosControls.read(player) as CommandFinal.Completed).reply
            val rows = first.groups.single().slots
            check(rows.size == 48 && rejects { codec.encode(first.copy(groups = listOf(first.groups.single().copy(slots = rows + rows.last().copy(index = 48))))) },
                "physical reply budget rejects 49 rows rather than truncating or readdressing them")
            val maximumId = "x".repeat(256)
            val maximal = first.copy(groups = listOf(first.groups.single().copy(identifier = maximumId)))
            val encoded = codec.encode(maximal)
            check(encoded.size <= 16 * 1024 && codec.decode(encoded) == maximal, "all 48 rows at the supported identifier byte bound fit the core budget")
            val request = SetCuriosRendering("界".repeat(85), 0, first.revision, true)
            val parameters = CuriosCommands.SET_RENDERING.parameters
            check(parameters.decode(parameters.encode(request)) == request &&
                rejects { parameters.encode(request.copy(identifier = "界".repeat(86))) } &&
                rejects { parameters.encode(request.copy(index = -1)) }, "parameter identifiers are UTF-8 byte bounded and native indices are nonnegative")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun failedNativeReadbackReportsPossibleRenderEffectsWithoutRetryingOrMovingItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            var failReadback = false
            var failures = 0
            // Fault injection only in readback: inventories and the render setter remain
            // the real CurioStacksHandler implementation and its real backing list.
            val group = object : CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT) {
                override fun getRenders(): NonNullList<Boolean> = super.getRenders().also {
                    if (failReadback && !it[0]) { failures++; throw IllegalStateException("fixture readback failed after native setter") }
                }
            }
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT, 2))
            val nativeRenders = group.renders
            val before = (CuriosControls.read(player) as CommandFinal.Completed).reply
            failReadback = true
            val result = CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 0, before.revision, false))
            failReadback = false
            check(result is CommandFinal.Rejected && result.mayHaveApplied && result.refreshRequired &&
                !nativeRenders[0] && failures == 1, "failed readback explicitly requires refresh after one real render mutation, never rollback or automatic retry")
            val refreshed = (CuriosControls.read(player) as CommandFinal.Completed).reply
            check(refreshed.revision > before.revision && !refreshed.groups.single().slots[0].rendering &&
                group.stacks.getStackInSlot(0).count == 4 && group.cosmeticStacks.getStackInSlot(0).count == 2 &&
                player.inventoryMenu.carried.isEmpty, "explicit refresh reports the actual applied state and unchanged native inventories")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun unobservedStructureEventsRetireRevisionEvenWhenTheSameRealTargetsReturn(helper: GameTestHelper) {
        CuriosIntegration.register()
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 4))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT, 2))
            val before = (CuriosControls.read(player) as CommandFinal.Completed).reply
            // Exercise the real Curios event bus with a real structural removal/restore.
            // No provider read occurs in between; even all final object identities match.
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>())
            NeoForge.EVENT_BUS.post(SlotModifiersUpdatedEvent(player, setOf("fixture_band")))
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            NeoForge.EVENT_BUS.post(SlotModifiersUpdatedEvent(player, setOf("fixture_band")))
            check(CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 0, before.revision, false)) ==
                CommandFinal.Rejected(CommandRejection.STALE_TARGET) && group.renders.all { it },
                "a real structure event must retire old revision even after identical targets and values return")
            val refreshed = (CuriosControls.read(player) as CommandFinal.Completed).reply
            check(refreshed.revision > before.revision && group.stacks.getStackInSlot(0).count == 4 &&
                group.cosmeticStacks.getStackInSlot(0).count == 2, "refresh obtains new authority without moving either inventory")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun cosmeticControlRepliesPreserveNativeFlagsViewAndPlayerRevisionWithoutMovingItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val foreign = players.create()
            fun install(owner: ServerPlayer): Pair<CurioStacksHandler, CurioStacksHandler> {
                val inventory = CuriosApi.getCuriosInventory(owner).orElseThrow()
                val band = CurioStacksHandler(inventory, "fixture_band", 60, true, true, true, ICurio.DropRule.DEFAULT)
                val fallback = CurioStacksHandler(inventory, "fixture_functional_only", 1, true, false, false, ICurio.DropRule.DEFAULT)
                inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to band, "fixture_functional_only" to fallback))
                band.stacks.setStackInSlot(55, ItemStack(Items.APPLE, 4))
                band.cosmeticStacks.setStackInSlot(55, ItemStack(Items.CARROT, 2))
                fallback.stacks.setStackInSlot(0, ItemStack(Items.BREAD, 3))
                band.renders[55] = false
                band.activeStates[55] = false
                fallback.renders[0] = false
                fallback.activeStates[0] = false
                return band to fallback
            }
            val (band, fallback) = install(player)
            val (foreignBand, foreignFallback) = install(foreign)
            val nativeStocks = listOf(band.stacks, band.cosmeticStacks, fallback.stacks, fallback.cosmeticStacks,
                foreignBand.stacks, foreignBand.cosmeticStacks, foreignFallback.stacks, foreignFallback.cosmeticStacks)
            val originalStocks = nativeStocks.map { stock -> List(stock.slots) { stock.getStackInSlot(it).copy() } }

            fun readReply(owner: ServerPlayer, request: ReadCuriosControls): CuriosControlsSnapshot {
                val decoded = CuriosCommands.READ.parameters.decode(CuriosCommands.READ.parameters.encode(request))
                val result = CuriosControls.read(owner, decoded.page, decoded.cosmetic)
                check(result is CommandFinal.Completed, "the real player's requested controls are available")
                val snapshot = (result as CommandFinal.Completed).reply
                return CuriosCommands.READ.reply.decode(CuriosCommands.READ.reply.encode(snapshot))
            }
            fun setReply(owner: ServerPlayer, request: SetCuriosRendering): CommandFinal<CuriosControlsSnapshot> {
                val decoded = CuriosCommands.SET_RENDERING.parameters.decode(CuriosCommands.SET_RENDERING.parameters.encode(request))
                return when (val result = CuriosControls.setRendering(owner, decoded)) {
                    is CommandFinal.Completed -> CommandFinal.Completed(
                        CuriosCommands.SET_RENDERING.reply.decode(CuriosCommands.SET_RENDERING.reply.encode(result.reply)))
                    is CommandFinal.Rejected -> result
                }
            }

            val before = readReply(player, ReadCuriosControls(page = 1, cosmetic = true))
            val control = before.groups.single { it.identifier == "fixture_band" }.slots.single { it.index == 55 }
            val functionalFallback = before.groups.single { it.identifier == "fixture_functional_only" }.slots.single()
            check(control.cosmetic && control.active == band.activeStates[55] && control.rendering == band.renders[55] &&
                control.toggleAllowed == band.canToggleRendering() && !functionalFallback.cosmetic &&
                functionalFallback.active == fallback.activeStates[0] && functionalFallback.rendering == fallback.renders[0] &&
                functionalFallback.toggleAllowed == fallback.canToggleRendering(),
                "bounded cosmetic control replies must preserve native active/render/toggle flags and functional fallback")
            val nativePage = requireNotNull(CuriosNativeDisplay.read(player, page = 1, cosmetic = true))
            check(before.page == 1 && before.cosmetic && before.hasCosmetics && before.pages == 2 && before.totalSlots == 61 &&
                before.columns == nativePage.columns && before.groups.sumOf { it.slots.size } == nativePage.rows.size,
                "bounded read reply retains requested page/mode and native page metadata without truncating total slots")
            val functional = readReply(player, ReadCuriosControls(page = 1, cosmetic = false))
            check(!functional.cosmetic && functional.page == 1 && functional.revision == before.revision && functional.hasCosmetics &&
                functional.groups.single { it.identifier == "fixture_band" }.slots.single { it.index == 55 }.let {
                    !it.cosmetic && !it.active && !it.rendering && it.toggleAllowed
                }, "view switching changes projection, not native flags or the real target revision")

            val other = readReply(foreign, ReadCuriosControls(page = 1, cosmetic = true))
            check(other.revision != before.revision && setReply(foreign,
                SetCuriosRendering("fixture_band", 55, before.revision, true, page = 1, cosmetic = true)) ==
                CommandFinal.Rejected(CommandRejection.STALE_TARGET) && !foreignBand.renders[55] && !band.renders[55],
                "another player's revision cannot operate an identically addressed real target")
            check(setReply(player, SetCuriosRendering("fixture_functional_only", 0, before.revision, true, page = 1, cosmetic = true)) ==
                CommandFinal.Rejected(CommandRejection.UNAUTHORIZED) && !fallback.renders[0],
                "native canToggleRendering denial is authoritative even in cosmetic mode's functional fallback")
            val changed = setReply(player, SetCuriosRendering("fixture_band", 55, before.revision, true, page = 1, cosmetic = true))
            check(changed is CommandFinal.Completed, "allowed explicit render setting returns an authoritative bounded reply")
            val after = (changed as CommandFinal.Completed).reply
            val changedControl = after.groups.single { it.identifier == "fixture_band" }.slots.single { it.index == 55 }
            check(after.page == 1 && after.cosmetic && after.hasCosmetics && after.totalSlots == 61 && after.pages == 2 &&
                after.columns == nativePage.columns && after.revision > before.revision && changedControl.cosmetic &&
                changedControl.rendering && !changedControl.active && changedControl.toggleAllowed && band.renders[55] &&
                !band.activeStates[55] && band.renders[7] && !fallback.renders[0] && !foreignBand.renders[55],
                "set reply preserves requested page/mode, actual group index and native control flags after changing only the desired render bit")
            check(nativeStocks.indices.all { groupIndex ->
                val stock = nativeStocks[groupIndex]
                val original = originalStocks[groupIndex]
                stock.slots == original.size && original.indices.all { ItemStack.matches(original[it], stock.getStackInSlot(it)) }
            }, "all functional and cosmetic items remain unchanged for both real players")
            check(player.containerMenu === player.inventoryMenu && foreign.containerMenu === foreign.inventoryMenu &&
                player.inventoryMenu.carried.isEmpty && foreign.inventoryMenu.carried.isEmpty,
                "control read/view switching/setting never replaces a native Menu or creates a cursor")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun nativeDisplayReadsFunctionalCosmeticAndControlStatesWithoutMutatingInventory(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val band = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            val second = CurioStacksHandler(inventory, "fixture_second", 1, true, false, false, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to band, "fixture_second" to second))
            band.stacks.setStackInSlot(0, ItemStack(Items.APPLE))
            band.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT))
            second.stacks.setStackInSlot(0, ItemStack(Items.BREAD))
            band.renders[0] = false
            band.activeStates[1] = false
            val functionalItem = band.stacks.getStackInSlot(0).copy()
            val cosmeticItem = band.cosmeticStacks.getStackInSlot(0).copy()

            val functional = CuriosNativeDisplay.read(player)
            check(functional != null, "the display adapter reads the real player's synchronized native Curios state")
            functional!!
            check(functional.totalSlots == 3 && functional.rows.map { it.identifier } == listOf("fixture_band", "fixture_band", "fixture_second"),
                "display order and quantity follow native visible groups")
            check(functional.rows[0].stack === band.stacks.getStackInSlot(0) && !functional.rows[0].rendering && !functional.rows[1].active,
                "display borrows functional stacks and real render/active flags")
            val cosmetic = requireNotNull(CuriosNativeDisplay.read(player, cosmetic = true))
            check(cosmetic.hasCosmetics && cosmetic.rows[0].cosmetic && cosmetic.rows[0].stack === band.cosmeticStacks.getStackInSlot(0),
                "cosmetic display reads the real cosmetic handler")
            check(!cosmetic.rows[2].cosmetic && cosmetic.rows[2].stack === second.stacks.getStackInSlot(0) && !cosmetic.rows[2].toggleAllowed,
                "groups without cosmetic handling keep their functional view and native toggle policy")
            check(ItemStack.matches(functionalItem, band.stacks.getStackInSlot(0)) && ItemStack.matches(cosmeticItem, band.cosmeticStacks.getStackInSlot(0)),
                "view switching leaves both native inventories unchanged")
            check(player.containerMenu === player.inventoryMenu && player.inventoryMenu.carried.isEmpty, "native menu and cursor are unchanged")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun nativePagesDoNotTruncateAPlayersTotalTypesOrAddressByPagePosition(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val band = CurioStacksHandler(inventory, "fixture_band", 60, true, true, true, ICurio.DropRule.DEFAULT)
            val second = CurioStacksHandler(inventory, "fixture_second", 10, true, false, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to band, "fixture_second" to second))

            val first = (CuriosControls.read(player, 0) as CommandFinal.Completed).reply
            check(first.totalSlots == 70 && first.pages == 2 && first.groups.sumOf { it.slots.size } == 48,
                "the first native page is bounded to 48 without truncating the player's 70 slots")
            val next = (CuriosControls.read(player, 1) as CommandFinal.Completed).reply
            check(next.page == 1 && next.totalSlots == 70 && next.groups.map { it.identifier } == listOf("fixture_band", "fixture_second"),
                "the second page follows real native group order")
            check(next.groups[0].slots.map { it.index } == (48..59).toList() && next.groups[1].slots.map { it.index } == (0..9).toList(),
                "native group indices survive page flattening")
            val changed = CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 55, next.revision, false))
            check(changed is CommandFinal.Completed && !band.renders[55] && band.renders[7] && second.renders.all { it },
                "render control addresses the real group index, never its temporary page position")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun identicalLookingReplacementRejectsThePreviousHandlersControlRevision(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val original = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to original))
            val before = (CuriosControls.read(player) as CommandFinal.Completed).reply
            val replacement = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to replacement))

            val result = CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 1, before.revision, false))
            check(result == CommandFinal.Rejected(CommandRejection.STALE_TARGET), "a same-sized replacement must reject the old target revision")
            check(original.renders.all { it } && replacement.renders.all { it }, "neither the retired nor replacement target is changed")
        }
        helper.succeed()
    }

    @JvmStatic
    @GameTest(template = "curios_control_empty")
    fun renderControlUsesRealCuriosStateWithoutMovingFunctionalOrCosmeticItems(helper: GameTestHelper) {
        CompatGameTestPlayers(helper).use { players ->
            val player = players.create()
            val inventory = CuriosApi.getCuriosInventory(player).orElseThrow()
            val group = CurioStacksHandler(inventory, "fixture_band", 2, true, true, true, ICurio.DropRule.DEFAULT)
            inventory.setCurios(linkedMapOf<String, ICurioStacksHandler>("fixture_band" to group))
            group.stacks.setStackInSlot(0, ItemStack(Items.APPLE, 1))
            group.cosmeticStacks.setStackInSlot(0, ItemStack(Items.CARROT, 1))
            val functional = group.stacks.getStackInSlot(0).copy()
            val cosmetic = group.cosmeticStacks.getStackInSlot(0).copy()

            val initial = CuriosControls.read(player)
            check(initial is CommandFinal.Completed, "the real player's controls are available")
            val before = (initial as CommandFinal.Completed).reply
            check(before.groups.size == 1 && before.groups[0].identifier == "fixture_band", "native group order is retained")
            check(before.groups[0].slots.size == 2, "slot count comes from the real handler")
            check(before.groups[0].slots[1].rendering, "initial render state comes from Curios")

            val changed = CuriosControls.setRendering(player, SetCuriosRendering("fixture_band", 1, before.revision, false))
            check(changed is CommandFinal.Completed, "an allowed render control returns a final result")
            val after = (changed as CommandFinal.Completed).reply
            check(after.revision > before.revision && !after.groups[0].slots[1].rendering, "reply contains the new authoritative state")
            check(group.renders[0] && !group.renders[1], "only the requested real render flag changes")
            check(ItemStack.matches(functional, group.stacks.getStackInSlot(0)), "functional inventory is unchanged")
            check(ItemStack.matches(cosmetic, group.cosmeticStacks.getStackInSlot(0)), "cosmetic inventory is unchanged")
            check(player.containerMenu === player.inventoryMenu && player.inventoryMenu.carried.isEmpty, "native menu and cursor are retained")
        }
        helper.succeed()
    }
}
