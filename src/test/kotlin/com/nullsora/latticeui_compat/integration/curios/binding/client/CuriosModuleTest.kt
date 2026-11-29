package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.ModuleSettingsPort
import com.nullsora.latticeui.api.ModuleSettingsSnapshot
import com.nullsora.latticeui.api.SettingsCommitResult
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
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventorySlot
import com.nullsora.latticeui.api.client.inventory.ModuleInventorySnapshot
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPageRequest
import com.nullsora.latticeui_compat.integration.curios.shared.SelectCuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.SetCuriosRendering
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.minecraft.world.item.ItemStack
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.lwjgl.glfw.GLFW

class CuriosModuleTest {
    @Test
    fun `only controls consume provider input and cells are projected through the inventory port`() {
        val fixture = Fixture()
        val module = CuriosModule(fixture) { _, _, _ -> null }
        fixture.publish(10)
        module.tick(fixture.snapshot())
        val key = CuriosAddress("fixture_band", 0, false).key
        assertEquals(10L to listOf(ModuleSlotPlacement(key, 3, 29)), fixture.placements.single())
        assertFalse(module.input(click(6.0, 30.0)).consumed, "the item target belongs to core's native input")
        assertTrue(module.input(click(21.0, 30.0)).consumed)
        assertEquals(CuriosCommands.SET_RENDERING.id to SetCuriosRendering(10, key, false), fixture.requests.single())
        assertTrue(module.input(click(21.0, 30.0)).consumed)
        assertEquals(1, fixture.requests.size, "controls cannot queue another action while a command is pending")
    }

    @Test
    fun `page control is server generation scoped and won't submit from stale stock or edit`() {
        val fixture = Fixture()
        val module = CuriosModule(fixture) { _, _, _ -> null }
        fixture.publish(10)
        module.tick(fixture.snapshot())
        assertTrue(module.input(key(GLFW.GLFW_KEY_PAGE_DOWN)).consumed)
        assertEquals(CuriosCommands.SELECT_PAGE.id to SelectCuriosPage(10, CuriosPageRequest(1, false)), fixture.requests.single())
        fixture.publish(11, page = 1)
        fixture.completion?.invoke()
        assertFalse(module.input(click(21.0, 30.0)).consumed)
        fixture.mode = LayoutMode.EDIT
        module.invalidated(ModuleInvalidation.MODE_CHANGED)
        module.tick(fixture.snapshot())
        assertFalse(module.input(key(GLFW.GLFW_KEY_PAGE_UP)).consumed)
        fixture.mode = LayoutMode.USE
        module.tick(fixture.snapshot())
        assertTrue(module.input(key(GLFW.GLFW_KEY_PAGE_UP)).consumed)
        assertEquals(CuriosCommands.SELECT_PAGE.id to SelectCuriosPage(11, CuriosPageRequest(0, false)), fixture.requests.last())
        module.close()
        fixture.completion?.invoke()
        assertFalse(module.input(click(26.0, 4.0)).consumed)
    }

    @Test
    fun `malformed metadata clears slot placements and never reaches controls`() {
        val fixture = Fixture()
        val module = CuriosModule(fixture) { _, _, _ -> null }
        fixture.publish(11)
        module.tick(fixture.snapshot())
        fixture.stock = fixture.stock!!.copy(metadata = byteArrayOf())
        module.tick(fixture.snapshot())
        assertEquals(11L to emptyList<ModuleSlotPlacement>(), fixture.placements.last())
        assertFalse(module.input(click(21.0, 30.0)).consumed)
        assertTrue(fixture.requests.isEmpty())
    }

    @Test
    fun `hiding render controls changes no placement and cosmetic switches require server stock`() {
        val fixture = Fixture()
        val module = CuriosModule(fixture) { _, _, _ -> null }
        fixture.publish(11)
        module.tick(fixture.snapshot())
        val projected = fixture.placements.last()
        fixture.showRenderControls = false
        module.tick(fixture.snapshot())
        assertEquals(projected, fixture.placements.last())
        assertFalse(module.input(click(21.0, 30.0)).consumed)
        assertTrue(module.input(click(28.0, 4.0)).consumed)
        assertEquals(CuriosCommands.SELECT_PAGE.id to
            SelectCuriosPage(11, CuriosPageRequest(cosmetic = true)), fixture.requests.single())
        assertEquals(projected, fixture.placements.last(), "client mode input never provisions its own inventory")
    }

    @Test
    fun `vertical wheel is consumed locally at boundaries and only submits a current scoped page`() {
        val fixture = Fixture()
        val module = CuriosModule(fixture) { _, _, _ -> null }
        fixture.publish(17)
        module.tick(fixture.snapshot())
        fun wheel(y: Double) = module.input(ModuleInput.Scrolled(5.0, 33.0, 0.0, y, 0))
        assertTrue(wheel(1.0).consumed)
        assertTrue(fixture.requests.isEmpty(), "first-page wheel must not leak to the original hotbar")
        assertTrue(wheel(-1.0).consumed)
        assertEquals(CuriosCommands.SELECT_PAGE.id to SelectCuriosPage(17, CuriosPageRequest(1)), fixture.requests.single())
        fixture.publish(18, page = 1)
        assertTrue(wheel(1.0).consumed)
        assertEquals(1, fixture.requests.size, "new stock retires the prior navigation until current placement")
        fixture.mode = LayoutMode.EDIT
        assertFalse(wheel(-1.0).consumed, "the edit host owns edit-mode wheel input")
    }

    @Test
    fun `metadata and keys retain real order and never encode physical indices as page rows`() {
        val id = "long_identifier_${"x".repeat(180)}"
        val functional = CuriosAddress(id, 77, false)
        val cosmetic = functional.copy(cosmetic = true)
        assertNotEquals(functional.key, cosmetic.key)
        assertTrue(functional.key.length <= 128)
        assertEquals(functional, CuriosAddress.fromKey(functional.key) { listOf("other_type", id) })
        assertNull(CuriosAddress.fromKey(functional.key) { listOf("other_type") })
        val actual = CuriosPage(CuriosPageRequest(1, true), 2, 1, true, listOf(CuriosCellFlags(false, true, false)))
        assertEquals(actual, CuriosPage.decode(actual.encode(), 1))
        assertNull(CuriosPage.decode(actual.encode(), 0))
        assertNull(CuriosPage.decode(actual.encode().apply { this[lastIndex] = 8 }, 1))
    }

    private class Fixture : ModuleClientContext {
        override val instanceId = "fixture-instance"
        override val typeId = ACCESSORIES_ID
        override val kind = LayoutKind.BACKPACK
        override val generation = 1L
        var mode = LayoutMode.USE
        var showRenderControls = true
        var stock: ModuleInventorySnapshot? = null
        val placements = mutableListOf<Pair<Long, List<ModuleSlotPlacement>>>()
        val requests = mutableListOf<Pair<String, Any>>()
        var completion: (() -> Unit)? = null
        override val settings = object : ModuleSettingsPort {
            override fun snapshot(): ModuleSettingsSnapshot {
                val schema = CompatModuleDefinitions.curiosAccessories.settings
                val result = schema.validate(schema.version, mapOf(CompatModuleDefinitions.curiosRenderControls.id to showRenderControls))
                return ModuleSettingsSnapshot((result as com.nullsora.latticeui.api.SettingsValidation.Valid).settings, 0)
            }
            override fun submit(expectedRevision: Long, schemaVersion: Int, values: Map<String, *>): SettingsCommitResult =
                error("inventory module never persists a runtime setting")
        }
        override val commands = object : HostCommandPort {
            override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) = CommandAvailability.Available
            override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P,
                result: (CommandFinal<R>) -> Unit): CommandSubmission {
                requests += command.id to parameters
                completion = { result(CommandFinal.Completed(command.reply.decode(byteArrayOf(1)))) }
                return CommandSubmission.Queued(CommandRequestId())
            }
        }
        override val inventory = object : ModuleInventoryPort {
            override val status = ModuleInventoryStatus.READY
            override fun snapshot() = stock
            override fun place(generation: Long, slots: List<ModuleSlotPlacement>): Boolean {
                placements += generation to slots
                return generation == stock?.generation
            }
        }
        override fun snapshot() = ModuleClientSnapshot(198, 198, mode, requireNotNull(settings.snapshot()), 0, ModuleFocus.NONE, 1, "default")
        override fun invalidateContent() = true
        override fun openNativePage(open: Runnable) = PageOpenResult.NotOpened

        fun publish(generation: Long, page: Int = 0) {
            val key = CuriosAddress("fixture_band", page * 48, false).key
            stock = ModuleInventorySnapshot(generation, listOf(ModuleInventorySlot(key, ItemStack.EMPTY, 64, true, true)),
                CuriosPage(CuriosPageRequest(page), 2, 1, true, listOf(CuriosCellFlags(true, true, true))).encode())
        }
    }

    companion object {
        @BeforeAll @JvmStatic fun bootstrap() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
        private fun click(x: Double, y: Double) = ModuleInput.PointerPressed(x, y, 0, 0)
        private fun key(code: Int) = ModuleInput.KeyPressed(code, 0, 0, ModulePointer(5.0, 5.0))
    }
}
