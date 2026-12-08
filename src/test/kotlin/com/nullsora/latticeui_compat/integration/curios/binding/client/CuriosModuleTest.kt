package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.ModuleSettingsPort
import com.nullsora.latticeui.api.ModuleSettingsSnapshot
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.api.SettingsValidation
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocus
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.api.client.PageOpenResult
import com.nullsora.latticeui.api.client.commands.CommandRequestId
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.commands.HostCommandPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryAxis
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryHoverArea
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventorySlot
import com.nullsora.latticeui.api.client.inventory.ModuleInventorySnapshot
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotAppearance
import com.nullsora.latticeui.api.client.inventory.ModuleSlotControlTexture
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosStock
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosViewRequest
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosView
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.SharedConstants
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.Bootstrap
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.loading.LoadingModList
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.lwjgl.glfw.GLFW

class CuriosModuleTest {
    @Test
    fun `the collapsed strip has standard stock and activates the exact slot through the core callback`() {
        val f = Fixture(tracks = 1)
        f.publish(10, total = 1, hasCosmetics = false)
        f.tick()
        val slot = f.projected.slots.single()
        assertEquals(key(0), slot.key)
        assertEquals(1 to 1, slot.x to slot.y)
        assertEquals(ModuleSlotAppearance(standardBackground = true), slot.appearance,
            "a null native appearance still requests the standard background")
        assertNull(f.projected.hover)
        assertEquals(Triple(ModuleInventoryAxis.HORIZONTAL, 0, false), f.asked, "render dots do not request a toolbar")
        val dot = requireNotNull(slot.control)
        assertNull(dot.texture, "an unavailable Curios asset uses the core fallback indicator")
        assertTrue(dot.enabled)
        assertFalse(f.click(5, 5), "a stock hit belongs to native input")
        assertFalse(f.click(13, 3), "compat never interprets clicks over stock as a render gesture")
        assertFalse(f.module.input(ModuleInput.KeyPressed(GLFW.GLFW_KEY_1, 0, 0, ModulePointer(5.0, 5.0))).consumed)
        assertTrue(f.requests.isEmpty())
        assertTrue(f.activate(10, 0))
        assertEquals(CuriosCommands.SET_RENDERING.id to SetCuriosRendering(10, key(0), false), f.requests.single())
        f.activate(10, 0)
        assertEquals(1, f.requests.size, "a second action cannot queue while the first is pending")
        f.tick()
        val pending = requireNotNull(f.projected.slots.single().control)
        assertEquals(dot.copy(enabled = false), pending, "pending neither changes the render state nor permits another gesture")
        f.publish(10, total = 1, hasCosmetics = false) { CuriosCellFlags(true, false, true) }
        f.completion?.invoke(null)
        f.tick()
        val confirmed = requireNotNull(f.projected.slots.single().control)
        assertTrue(confirmed.enabled)
        assertNotEquals(dot.fallbackColor, confirmed.fallbackColor)
    }

    @Test
    fun `render controls are optional and the small strip mode switch waits for authoritative slots`() {
        val f = Fixture(tracks = 1)
        f.publish(11, total = 1)
        f.tick()
        val base = f.projected.slots
        f.showRenderControls = false
        f.tick()
        assertEquals(base.map { it.copy(control = null) }, f.projected.slots)
        assertFalse(f.activate(11, 0))
        assertEquals(0, f.projected.hover?.lines)
        assertTrue(f.click(4, 27))
        val cosmetic = CuriosViewRequest(cosmetic = true)
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(11, cosmetic), f.requests.single())
        f.completion?.invoke(null)
        f.tick()
        assertEquals(base.map { it.copy(control = null) }, f.projected.slots, "command completion alone cannot change the stock")
        assertTrue(f.click(13, 27))
        assertEquals(1, f.requests.size)
        f.publish(12, total = 1, selected = cosmetic)
        assertFalse(f.click(4, 27), "published controls cannot submit with a newer generation before tick")
        f.tick()
        assertEquals(key(0, cosmetic = true), f.projected.slots.single().key)
        f.showRenderControls = true
        f.tick()
        assertFalse(f.activate(12, 0), "the prior functional key is no longer published")
        assertEquals(1, f.requests.size, "the old functional key is no longer a live render target")
    }

    @Test
    fun `upstream render dots use both 8 pixel crops and respect per-slot policy without probing per cell`() {
        val f = Fixture()
        val texture = ResourceLocation.fromNamespaceAndPath("curios", "textures/gui/curios/inventory.png")
        val cosmeticOff = ResourceLocation.fromNamespaceAndPath("curios", "textures/gui/curios/cosmetic_off.png")
        val cosmeticOn = ResourceLocation.fromNamespaceAndPath("curios", "textures/gui/curios/cosmetic_on.png")
        f.textures = setOf(texture, cosmeticOff, cosmeticOn)
        val details = ModuleSlotAppearance(emptyTooltip = listOf(Component.literal("custom slot")))
        f.slotAppearance = details
        f.publish(10, total = 6) { CuriosCellFlags(true, it != 1, it != 2) }
        f.tick()
        assertEquals(listOf(texture, cosmeticOff), f.textureLookups)
        assertTrue(f.projected.slots.all { it.appearance == details.copy(standardBackground = true) })
        val shown = requireNotNull(f.projected.slots[0].control)
        val hidden = requireNotNull(f.projected.slots[1].control)
        assertEquals(ModuleSlotControlTexture(texture, 75, 0, 256, 256), shown.texture)
        assertEquals(ModuleSlotControlTexture(texture, 83, 0, 256, 256), hidden.texture)
        assertNotEquals(shown.tooltip, hidden.tooltip)
        assertNull(f.projected.slots[2].control)
        assertFalse(f.activate(10, 2))
        assertTrue(f.activate(10, 1))
        assertEquals(CuriosCommands.SET_RENDERING.id to SetCuriosRendering(10, key(1), true), f.requests.single())
        f.completion?.invoke(null)
        f.textures = emptySet()
        f.textureLookups.clear()
        f.publish(11, total = 6, selected = CuriosViewRequest(cosmetic = true))
        f.tick()
        assertEquals(listOf(texture, cosmeticOn), f.textureLookups)
        assertNull(requireNotNull(f.projected.slots.first().control).texture)
    }

    @Test
    fun `joined overflow follows the host fit in horizontal rows and reverse vertical columns`() {
        val f = Fixture()
        f.publish(11, total = 11)
        f.fitLines = 1
        f.fitControls = false
        f.tick()
        assertEquals(Triple(ModuleInventoryAxis.HORIZONTAL, 2, true), f.asked)
        assertEquals((0..7).map(::key), f.projected.keys)
        assertEquals(listOf(1 to 1, 19 to 1, 37 to 1, 55 to 1, 1 to 19, 19 to 19, 37 to 19, 55 to 19),
            f.projected.positions)
        assertFalse(f.click(4, 27), "host omitted the toolbar and the overflow slot stays native")

        f.fitLines = 2
        f.fitControls = true
        f.vertical = true
        f.forward = false
        f.tick()
        assertEquals(Triple(ModuleInventoryAxis.VERTICAL, 2, true), f.asked)
        assertEquals((0..10).map(::key), f.projected.keys)
        assertEquals(listOf(1 to 1, 1 to 19, 1 to 37, 1 to 55, -17 to 1, -17 to 19, -17 to 37, -17 to 55,
            -35 to 1, -35 to 19, -35 to 37), f.projected.positions)
        assertFalse(f.click(-30, 27), "an overflow cell must never run a toolbar command")
        assertTrue(f.projected.slots.all { it.appearance?.standardBackground == true })
        assertTrue(f.activate(11, 9), "an overflow slot's own control works in the reverse direction")
        assertEquals(CuriosCommands.SET_RENDERING.id to SetCuriosRendering(11, key(9), false), f.requests.single())
    }

    @Test
    fun `wheel shifts one complete strip-width line locally while the first four keys stay pinned`() {
        val f = Fixture()
        f.fitLines = 2
        f.publish(17, total = 19)
        f.tick()
        assertEquals((0..11).map(::key), f.projected.keys)
        assertTrue(f.wheel(1))
        assertEquals((0..11).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (8..15)).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (12..18)).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (12..18)).map(::key), f.projected.keys)
        f.expanded = false
        f.tick()
        assertEquals((0..3).map(::key), f.projected.keys)
        assertNull(f.projected.hover)
        f.expanded = true
        f.tick()
        assertEquals(((0..3) + (12..18)).map(::key), f.projected.keys)
        assertTrue(f.requests.isEmpty(), "the binding window is not a UI page")
        assertFalse(f.module.input(ModuleInput.KeyPressed(GLFW.GLFW_KEY_PAGE_UP, 0, 0, ModulePointer(5.0, 5.0))).consumed)
    }

    @Test
    fun `frozen projection does not apply a local scroll until the host accepts it`() {
        val f = Fixture()
        f.fitLines = 1
        f.publish(14, total = 16)
        f.tick()
        f.frozen = true
        assertTrue(f.wheel(-1))
        assertEquals((0..7).map(::key), f.projected.keys)
        f.frozen = false
        f.tick()
        assertEquals((0..7).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (8..11)).map(::key), f.projected.keys)
    }

    @Test
    fun `a slot that scrolled out of the current projection cannot activate`() {
        val f = Fixture()
        f.fitLines = 1
        f.publish(15, total = 16)
        f.tick()
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (8..11)).map(::key), f.projected.keys)
        assertFalse(f.activate(15, 4))
        assertTrue(f.requests.isEmpty(), "the previous key is still synced but no longer visible")
    }

    @Test
    fun `a stale slot gesture cannot reach a new generation with the same key`() {
        val f = Fixture(tracks = 1)
        f.publish(15, total = 1)
        f.tick()
        f.publish(16, total = 1)
        assertFalse(f.activate(15, 0))
        assertFalse(f.activate(16, 0))
        f.tick()
        assertFalse(f.activate(15, 0))
        assertTrue(f.requests.isEmpty(), "a matching key cannot adopt the replacement backing")
        assertTrue(f.activate(16, 0))
        assertEquals(CuriosCommands.SET_RENDERING.id to SetCuriosRendering(16, key(0), false), f.requests.single())
    }

    @Test
    fun `shift wheel opens the narrow mode toolbar without repurposing its stock as render controls`() {
        val f = Fixture(tracks = 1)
        f.fitLines = 1
        f.fitControls = false
        f.publish(15, total = 4)
        f.tick()
        assertEquals(listOf(key(0), key(1)), f.projected.keys)
        assertFalse(f.click(4, 27), "the overflow cell stays native until the control track is requested")
        assertTrue(f.wheel(1))
        assertFalse(f.projected.hover?.controls == true, "plain wheel at the first row does not open the mode toolbar")
        assertTrue(f.wheel(-1))
        assertEquals(listOf(key(0), key(2)), f.projected.keys)
        assertTrue(f.wheel(1, GLFW.GLFW_MOD_SHIFT))
        assertEquals(listOf(key(0)), f.projected.keys)
        assertTrue(f.projected.hover?.controls == true)
        assertFalse(f.activate(15, 2), "removing the overflow slot removes its own render control")
        assertTrue(f.click(4, 27))
        val cosmetic = CuriosViewRequest(cosmetic = true)
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(15, cosmetic), f.requests.single())
        f.publish(16, total = 4, selected = cosmetic)
        f.completion?.invoke(null)
        f.tick()
        assertTrue(f.wheel(-1))
        assertEquals(listOf(key(0, true), key(2, true)), f.projected.keys)
        assertTrue(f.projected.hover?.controls == false)
    }

    @Test
    fun `retiring hover geometry makes the old toolbar inert before the next projection`() {
        val f = Fixture(tracks = 1)
        f.publish(15, total = 1)
        f.tick()
        assertTrue(f.projected.hover?.controls == true)

        f.module.invalidated(ModuleInvalidation.GEOMETRY_CHANGED)
        assertFalse(f.click(4, 27), "the toolbar must not remain hittable after the host retires hover")
        assertTrue(f.requests.isEmpty())

        f.tick()
        assertTrue(f.click(4, 27))
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(15, CuriosViewRequest(cosmetic = true)),
            f.requests.single())
    }

    @Test
    fun `crossing a stock window sends one generation scoped wheel request and waits for matching stock`() {
        val f = Fixture()
        f.fitLines = 2
        f.publish(17, total = 250)
        f.tick()
        repeat(29) { assertTrue(f.wheel(-1)) }
        val last = f.projected
        assertEquals(((0..3) + (120..127)).map(::key), last.keys)
        assertTrue(f.requests.isEmpty())
        assertTrue(f.wheel(-1))
        val forward = CuriosViewRequest(tailStart = 124)
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(17, forward), f.requests.single())
        f.completion?.invoke(null)
        f.tick()
        assertEquals(last.keys, f.projected.keys)
        assertEquals(last.positions, f.projected.positions)
        assertEquals(last.hover, f.projected.hover)
        assertTrue(f.projected.slots.all { it.control?.enabled == false })
        assertTrue(f.wheel(-1))
        assertEquals(1, f.requests.size, "pending stock is not a second user action")

        f.publish(18, total = 250, selected = forward)
        assertTrue(f.wheel(-1))
        assertEquals(1, f.requests.size, "new stock is not navigable through old placement state")
        f.tick()
        assertEquals(last.positions, f.projected.positions)
        assertEquals(((0..3) + (124..131)).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        assertEquals(((0..3) + (128..135)).map(::key), f.projected.keys)
        assertTrue(f.wheel(1))
        assertTrue(f.wheel(1))
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(18, CuriosViewRequest()), f.requests.last())
        assertEquals(2, f.requests.size, "crossing backward requests the earlier window from that wheel event")
        f.publish(19, total = 250)
        f.completion?.invoke(null)
        f.tick()
        assertEquals(((0..3) + (120..127)).map(::key), f.projected.keys)
    }

    @Test
    fun `resizing near a stock-window boundary keeps whole rows rather than leaving holes`() {
        val f = Fixture()
        f.fitLines = 2
        f.publish(17, total = 250)
        f.tick()
        repeat(30) { f.wheel(-1) }
        val selected = CuriosViewRequest(tailStart = 124)
        f.publish(18, total = 250, selected = selected)
        f.completion?.invoke(null)
        f.tick()
        assertEquals(((0..3) + (124..131)).map(::key), f.projected.keys)

        f.tracks = 5
        f.tick()
        assertEquals(((0..4) + (125..134)).map(::key), f.projected.keys)
        assertEquals(1, f.requests.size, "resize does not impersonate a wheel action")
        assertTrue(f.wheel(-1))
        assertEquals(((0..4) + (130..139)).map(::key), f.projected.keys)
    }

    @Test
    fun `matching stock and command completion only advance the window once its placement is accepted`() {
        val f = awaitingEarlierWindow()
        val last = f.projected
        f.frozen = true
        f.publish(19, total = 250)
        f.module.invalidated(ModuleInvalidation.CONTENT_CHANGED)
        f.completion?.invoke(null)
        f.tick()
        assertEquals(last, f.projected)
        assertFalse(f.activate(19, 0), "matching stock alone does not publish controls")
        assertTrue(f.wheel(1))
        assertEquals(2, f.requests.size, "a blocked receipt neither replays the wheel nor accepts another one")

        f.frozen = false
        f.fitLines = 1
        f.tick()
        assertEquals(((0..3) + (120..123)).map(::key), f.projected.keys)
        assertTrue(f.activate(19, 120), "the matched row and its controls become usable together")
    }

    @Test
    fun `a replacement generation cannot inherit a matching receipt blocked from placement`() {
        val f = awaitingEarlierWindow()
        f.completion?.invoke(null)
        f.frozen = true
        val last = f.projected
        f.publish(19, total = 250)
        f.tick()
        assertEquals(last, f.projected)

        f.publish(20, total = 250)
        f.frozen = false
        f.fitLines = 1
        f.tick()
        assertEquals(20L, f.projected.generation)
        assertEquals(((0..3) + (124..127)).map(::key), f.projected.keys,
            "the replacement uses the last accepted anchor, not the move scoped to generation 19")
        assertTrue(f.wheel(1))
        assertEquals(((0..3) + (120..123)).map(::key), f.projected.keys)
        assertEquals(2, f.requests.size, "the next actual wheel can move locally after the retired receipt")
    }

    private fun awaitingEarlierWindow() = Fixture().apply {
        fitLines = 2
        publish(17, total = 250)
        tick()
        repeat(30) { wheel(-1) }
        publish(18, total = 250, selected = CuriosViewRequest(tailStart = 124))
        completion?.invoke(null)
        tick()
        assertEquals(((0..3) + (124..131)).map(::key), projected.keys)
        assertTrue(wheel(1))
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(18, CuriosViewRequest()), requests.last())
        assertEquals(2, requests.size)
    }

    @Test
    fun `rejection never replays a wheel and invalidation retires pending callbacks`() {
        val f = Fixture()
        f.fitLines = 2
        f.publish(17, total = 250)
        f.tick()
        repeat(30) { f.wheel(-1) }
        val last = f.projected
        f.completion?.invoke(CommandRejection.STALE_TARGET)
        f.tick()
        assertEquals(last, f.projected)
        assertEquals(1, f.requests.size)
        f.wheel(-1)
        assertEquals(2, f.requests.size, "an actual wheel can retry")
        f.mode = LayoutMode.EDIT
        f.module.invalidated(ModuleInvalidation.MODE_CHANGED)
        assertFalse(f.wheel(1))
        f.completion?.invoke(CommandRejection.UNAVAILABLE)
        f.mode = LayoutMode.USE
        f.tick()
        assertEquals((0..11).map(::key), f.projected.keys)
        f.module.close()
        assertFalse(f.wheel(-1))
    }

    @Test
    fun `title edit refreshes the content strip but cannot open a new overflow window`() {
        val f = Fixture().apply { expanded = false }
        f.publish(17, total = 12)
        f.tick()
        assertNull(f.projected.hover)
        val basePositions = f.projected.positions
        val before = requireNotNull(f.projected.slots.first().control)

        f.beginTitleEdit()
        f.expanded = true // The strip could now raise a pane in USE, but no pane was pinned.
        f.publish(17, total = 12) { CuriosCellFlags(true, false, true) }
        f.tick()
        assertNull(f.projected.hover)
        assertEquals(basePositions, f.projected.positions)
        assertEquals((0..3).map(::key), f.projected.keys)
        assertNotEquals(before.fallbackColor, requireNotNull(f.projected.slots.first().control).fallbackColor)
        assertFalse(f.activate(17, 0))
        assertFalse(f.wheel(-1))
        assertTrue(f.requests.isEmpty())
    }

    @Test
    fun `title edit can retain the pinned overflow without accepting its stock or toolbar input`() {
        val f = Fixture()
        f.fitLines = 1
        f.publish(17, total = 12)
        f.tick()
        assertEquals((0..7).map(::key), f.projected.keys)
        assertTrue(f.wheel(-1))
        val pinned = f.projected
        assertEquals(((0..3) + (8..11)).map(::key), pinned.keys)

        f.beginTitleEdit()
        f.expanded = false // The pointer is on the pinned title, not on the strip.
        f.fitLines = 2
        f.publish(17, total = 12) { CuriosCellFlags(true, it != 8, true) }
        f.tick()
        assertEquals(pinned.hover, requireNotNull(f.projected.hover), "a pinned pane is offered as-is, not fitted again")
        assertEquals(pinned.keys, f.projected.keys)
        assertEquals(pinned.positions, f.projected.positions)
        assertNotEquals(requireNotNull(pinned.slots[4].control).fallbackColor,
            requireNotNull(f.projected.slots[4].control).fallbackColor, "the held pane still refreshes its presentation")
        assertFalse(f.click(28, 45))
        assertFalse(f.activate(17, 8))
        assertFalse(f.wheel(1))
        assertTrue(f.requests.isEmpty())
    }

    @Test
    fun `replacement stock that does not match the selected window cannot apply its scroll`() {
        val f = Fixture()
        f.fitLines = 2
        f.publish(17, total = 250)
        f.tick()
        repeat(30) { f.wheel(-1) }
        val last = f.projected
        f.completion?.invoke(null)
        f.publish(18, total = 200)
        f.tick()
        assertEquals(last.slots, f.projected.slots)
        assertEquals(18L, f.projected.generation)
        assertEquals(1, f.requests.size)
        assertTrue(f.wheel(-1))
        assertEquals(CuriosCommands.SELECT_VIEW.id to SelectCuriosView(18, CuriosViewRequest(tailStart = 104)), f.requests.last())
    }

    @Test
    fun `empty or malformed metadata cannot project controls or stock`() {
        val f = Fixture()
        f.publish(11, total = 0)
        f.tick()
        assertEquals(Published(11, emptyList(), null), f.projected)
        f.publish(12, total = 4)
        f.tick()
        f.stock = f.stock!!.copy(metadata = byteArrayOf())
        f.tick()
        assertEquals(Published(12, emptyList(), null), f.projected)
        assertFalse(f.click(13, 27))
        assertTrue(f.requests.isEmpty())
    }

    @Test
    fun `semantic keys remain independent of display indices and long identifiers`() {
        val id = "long_identifier_${"x".repeat(180)}"
        val functional = CuriosAddress(id, 77, false)
        val cosmetic = functional.copy(cosmetic = true)
        assertNotEquals(functional.key, cosmetic.key)
        assertTrue(functional.key.length <= 128)
        assertEquals(functional, CuriosAddress.fromKey(functional.key) { listOf("other_type", id) })
        assertNull(CuriosAddress.fromKey(functional.key) { listOf("other_type") })
    }

    private data class Published(val generation: Long, val slots: List<ModuleSlotPlacement>, val hover: ModuleInventoryHoverArea?) {
        val keys get() = slots.map { it.key }
        val positions get() = slots.map { it.x to it.y }
    }

    private class Fixture(var tracks: Int = 4) : ModuleClientContext {
        override val instanceId = "fixture-instance"
        override val typeId = ACCESSORIES_ID
        override val kind = LayoutKind.BACKPACK
        override val generation = 1L
        var slotAppearance: ModuleSlotAppearance? = null
        var textures = emptySet<ResourceLocation>()
        val textureLookups = mutableListOf<ResourceLocation>()
        val module = CuriosModule(this, appearance = { _, _, _ -> slotAppearance },
            hasTexture = { textureLookups += it; it in textures })
        var mode = LayoutMode.USE
        var keepContentInEdit = false
        private var titlePinned = false
        var showRenderControls = true
        var stock: ModuleInventorySnapshot? = null
        var vertical = false
        var forward = true
        var fitLines = Int.MAX_VALUE
        var fitControls = true
        var expanded = true
        var frozen = false
        var asked: Triple<ModuleInventoryAxis, Int, Boolean>? = null
        private var offered: ModuleInventoryHoverArea? = null
        lateinit var projected: Published
        val requests = mutableListOf<Pair<String, Any>>()
        var completion: ((CommandRejection?) -> Unit)? = null
        override val settings = object : ModuleSettingsPort {
            override fun snapshot(): ModuleSettingsSnapshot {
                val schema = CompatModuleDefinitions.curiosAccessories.settings
                val result = schema.validate(schema.version, mapOf(CompatModuleDefinitions.curiosRenderControls.id to showRenderControls))
                return ModuleSettingsSnapshot((result as SettingsValidation.Valid).settings, 0)
            }
            override fun submit(expectedRevision: Long, schemaVersion: Int, values: Map<String, *>): SettingsCommitResult =
                error("inventory module never persists a runtime setting")
        }
        override val commands = object : HostCommandPort {
            override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) = CommandAvailability.Available
            override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P,
                result: (CommandFinal<R>) -> Unit): CommandSubmission {
                requests += command.id to parameters
                completion = { rejection ->
                    result(if (rejection == null) CommandFinal.Completed(command.reply.decode(byteArrayOf(1)))
                        else CommandFinal.Rejected(rejection))
                }
                return CommandSubmission.Queued(CommandRequestId())
            }
        }
        override val inventory = object : ModuleInventoryPort {
            override val status get() = if (stock == null) ModuleInventoryStatus.WAITING else ModuleInventoryStatus.READY
            override fun snapshot() = stock
            override fun hoverArea(axis: ModuleInventoryAxis, lines: Int, controls: Boolean): ModuleInventoryHoverArea? {
                asked = Triple(axis, lines, controls)
                offered = fitHover(axis, lines, controls)
                return offered
            }
            private fun fitHover(axis: ModuleInventoryAxis, lines: Int, controls: Boolean): ModuleInventoryHoverArea? {
                if (mode == LayoutMode.EDIT) {
                    // Core can reuse the previously accepted pane for the pinned title, but cannot fit a new pane in EDIT.
                    return pinnedHover(axis)
                }
                if (!expanded) return null
                val fitted = minOf(lines, fitLines)
                val toolbar = controls && (fitControls || lines == 0)
                val depth = (fitted + if (toolbar) 1 else 0) * 18
                if (depth == 0) return null
                val offset = if (forward) 18 else -depth
                return if (axis == ModuleInventoryAxis.HORIZONTAL)
                    ModuleInventoryHoverArea(axis, 0, offset, tracks * 18, depth, fitted, forward, toolbar)
                else ModuleInventoryHoverArea(axis, offset, 0, depth, tracks * 18, fitted, forward, toolbar)
            }
            override fun place(generation: Long, slots: List<ModuleSlotPlacement>): Boolean = place(generation, slots, null)
            override fun place(generation: Long, slots: List<ModuleSlotPlacement>, hover: ModuleInventoryHoverArea?): Boolean {
                if (hover != null && hover != offered) return false
                offered = null
                val next = Published(generation, slots, hover)
                if (generation != stock?.generation || frozen && next != projected) return false
                projected = next
                return true
            }
        }
        override fun snapshot() = ModuleClientSnapshot(if (vertical) 18 else tracks * 18, if (vertical) tracks * 18 else 18,
            mode, requireNotNull(settings.snapshot()), 0, ModuleFocus.NONE, 1, if (vertical) "vertical" else "horizontal",
            contentVisible = mode == LayoutMode.USE || keepContentInEdit)
        override fun invalidateContent() = true
        override fun openNativePage(open: Runnable) = PageOpenResult.NotOpened

        private fun pinnedHover(axis: ModuleInventoryAxis): ModuleInventoryHoverArea? =
            if (titlePinned && ::projected.isInitialized) projected.hover?.takeIf { it.axis == axis } else null

        fun publish(generation: Long, total: Int, selected: CuriosViewRequest = CuriosViewRequest(), hasCosmetics: Boolean = total > 0,
                    flags: (Int) -> CuriosCellFlags = { CuriosCellFlags(true, true, true) }) {
            val indices = (0 until minOf(32, total)) + (selected.tailStart until minOf(selected.tailStart + 96, total))
            stock = ModuleInventorySnapshot(generation, indices.map {
                ModuleInventorySlot(key(it, selected.cosmetic), ItemStack.EMPTY, 64, true, true)
            }, CuriosStock(selected, total, hasCosmetics, indices.map(flags)).encode())
        }
        fun tick() = module.tick(snapshot())
        fun beginTitleEdit() {
            mode = LayoutMode.EDIT
            keepContentInEdit = true
            titlePinned = true
            offered = null
            module.invalidated(ModuleInvalidation.MODE_CHANGED)
        }
        fun click(x: Int, y: Int) =
            module.input(ModuleInput.PointerPressed(x.toDouble(), y.toDouble(), 0, 0)).consumed
        fun activate(generation: Long, index: Int) =
            module.input(ModuleInput.SlotControlActivated(generation, key(index))).consumed
        fun wheel(delta: Int, modifiers: Int = 0) =
            module.input(ModuleInput.Scrolled(5.0, 5.0, 0.0, delta.toDouble(), modifiers)).consumed
    }

    companion object {
        @BeforeAll @JvmStatic fun bootstrap() {
            if (LoadingModList.get() == null) LoadingModList.of(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
        private fun key(index: Int, cosmetic: Boolean = false) = CuriosAddress("fixture_band", index, cosmetic).key
    }
}
