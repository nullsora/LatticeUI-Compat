package com.nullsora.latticeui_compat.integration.curios.binding.client
import com.nullsora.latticeui.client.extensions.settings.settingsPort
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment

import com.nullsora.latticeui_compat.integration.curios.shared.*
import com.nullsora.latticeui_compat.integration.curios.target.*

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.ModuleSettingsPort
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocus
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.PageOpenResult
import com.nullsora.latticeui.api.client.commands.HostCommandPort
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.commands.CommandRequestId
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.shared.layout.LayoutScope
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import java.nio.file.Path
import net.minecraft.world.item.ItemStack
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.neoforged.fml.loading.LoadingModList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CuriosModuleTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `native page buttons select only local display pages and clamp at native limits`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.curiosEquipment) }.freeze()
        val store = LayoutStore(directory.resolve("page-layouts"), registry = registry)
        val layout = store.open(LayoutEnvironment.singleplayer(directory.resolve("page-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find(CompatModuleDefinitions.curiosEquipment.id)))).instanceId
        layout.setMode(LayoutMode.USE)
        val context = DisplayHost(id, requireNotNull(store.settingsPort(layout, id)))
        val selected = mutableListOf<Int>()
        val module = CuriosModule.factory { page, _ ->
            selected += page
            CuriosDisplayPage(page.coerceIn(0, 1), 2, 61, 1, true, emptyList())
        }.create(context)
        try {
            module.tick(context.snapshot())
            module.input(ModuleInput.PointerPressed(150.0, 27.0, 0, 0))
            module.tick(context.snapshot())
            assertEquals(listOf(0, 1), selected, "next-page input selects the native display page without requesting another inventory")
            module.input(ModuleInput.PointerPressed(8.0, 8.0, 0, 0))
            module.tick(context.snapshot())
            assertEquals(listOf(0, 1, 1), selected, "functional/cosmetic switching preserves the current native page until the target reader clamps it")
            module.input(ModuleInput.PointerPressed(150.0, 27.0, 0, 0))
            module.tick(context.snapshot())
            module.input(ModuleInput.PointerPressed(12.0, 27.0, 0, 0))
            module.tick(context.snapshot())
            assertEquals(listOf(0, 1, 1, 1, 0), selected, "page selection clamps and remains local to this module")
            assertEquals(0L, context.settings.snapshot()!!.revision, "native page position is temporary, not persisted or shared")
        } finally {
            module.close()
            layout.close()
        }
    }

    @Test
    fun `render controls require a completed authoritative read and preserve semantic indices without optimistic replay`() {
        if (LoadingModList.get() == null) LoadingModList.of(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.curiosEquipment)
        }.freeze()
        val store = LayoutStore(directory.resolve("queued-layouts"), registry = registry)
        val layout = store.open(LayoutEnvironment.singleplayer(directory.resolve("queued-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find(CompatModuleDefinitions.curiosEquipment.id)))).instanceId
        layout.setMode(LayoutMode.USE)
        val commands = QueuedCommands()
        val context = DisplayHost(id, requireNotNull(store.settingsPort(layout, id)), commands)
        val module = CuriosModule.factory { _, _ ->
            CuriosDisplayPage(0, 1, 1, 1, true, listOf(CuriosDisplayRow("fixture_band", 55, false, true, true, true, ItemStack.EMPTY)))
        }.create(context)
        try {
            module.tick(context.snapshot())
            module.input(ModuleInput.PointerPressed(120.0, 8.0, 0, 0))
            module.input(ModuleInput.PointerPressed(17.0, 38.0, 0, 0))
            assertEquals(listOf(CuriosCommands.READ.id), commands.calls.map { it.id }, "Queued is not an authoritative render revision")
            val authoritative = CuriosControlsSnapshot(42,
                listOf(CuriosControlGroup("fixture_band", listOf(CuriosSlotControl(true, 55)))),
                totalSlots = 1, columns = 1, hasCosmetics = true)
            commands.calls[0].finish(CommandFinal.Completed(authoritative))
            module.input(ModuleInput.PointerPressed(17.0, 38.0, 0, 0))
            assertEquals(listOf(CuriosCommands.READ.id, CuriosCommands.SET_RENDERING.id), commands.calls.map { it.id },
                "a completed read permits an explicit render control through the public command port")
            assertEquals(SetCuriosRendering("fixture_band", 55, 42, false), CuriosCommands.SET_RENDERING.parameters.decode(commands.calls[1].parameters),
                "the semantic group index and server revision are retained, never the display row position")
            module.input(ModuleInput.PointerPressed(17.0, 38.0, 0, 0))
            assertEquals(2, commands.calls.size, "a pending render request must not be repeated or optimistically toggled")
            commands.calls[1].finish(CommandFinal.Rejected(CommandRejection.STALE_TARGET))
            module.tick(context.snapshot())
            module.input(ModuleInput.PointerPressed(17.0, 38.0, 0, 0))
            assertEquals(2, commands.calls.size, "a rejected target requires a new explicit refresh, never automatic replay")
        } finally {
            module.close()
            layout.close()
        }
    }

    @Test
    fun `control refresh uses the public command port and a local rejection is never retried by tick`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.curiosEquipment)
        }.freeze()
        val store = LayoutStore(directory.resolve("command-layouts"), registry = registry)
        val layout = store.open(LayoutEnvironment.singleplayer(directory.resolve("command-world")), LayoutKind.SHARED_OVERLAY)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val type = requireNotNull(registry.find(CompatModuleDefinitions.curiosEquipment.id))
        val id = requireNotNull(layout.addModule(type)).instanceId
        layout.setMode(LayoutMode.USE)
        val calls = mutableListOf<Pair<String, ByteArray>>()
        val commands = object : HostCommandPort {
            override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) = CommandAvailability.Available
            override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P, result: (CommandFinal<R>) -> Unit): CommandSubmission {
                calls += command.id to command.parameters.encode(parameters)
                return CommandSubmission.LocalRejected(CommandRejection.HOST_BUSY)
            }
        }
        val context = DisplayHost(id, requireNotNull(store.settingsPort(layout, id)), commands, LayoutKind.SHARED_OVERLAY)
        val module = CuriosModule.factory { _, _ -> CuriosDisplayPage(0, 1, 0, 1, true, emptyList()) }.create(context)
        try {
            module.tick(context.snapshot())
            assertEquals(0, calls.size, "reading native synchronized display must not send commands")
            module.input(ModuleInput.PointerPressed(120.0, 8.0, 0, 0))
            assertEquals(listOf(CuriosCommands.READ.id), calls.map { it.first }, "an explicit refresh uses the core-owned public command port")
            assertEquals(ReadCuriosControls(0, false), CuriosCommands.READ.parameters.decode(calls.single().second))
            module.tick(context.snapshot())
            module.tick(context.snapshot())
            module.input(ModuleInput.PointerPressed(8.0, 40.0, 0, 0))
            assertEquals(1, calls.size, "a rejection supplies no authoritative control revision and must not be retried or treated as success")
            module.input(ModuleInput.PointerPressed(120.0, 8.0, 0, 0))
            assertEquals(2, calls.size, "a new explicit refresh is a new input, not an automatic replay")
        } finally {
            module.close()
            layout.close()
        }
    }

    @Test
    fun `cosmetic display switch selects native synchronized view without issuing inventory commands`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.curiosEquipment)
        }.freeze()
        val store = LayoutStore(directory.resolve("layouts"), registry = registry)
        val layout = store.open(LayoutEnvironment.singleplayer(directory.resolve("world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val type = requireNotNull(registry.find(CompatModuleDefinitions.curiosEquipment.id))
        val id = requireNotNull(layout.addModule(type)).instanceId
        layout.setMode(LayoutMode.USE)
        val context = DisplayHost(id, requireNotNull(store.settingsPort(layout, id)))
        val selections = mutableListOf<Pair<Int, Boolean>>()
        val view = CuriosClientView { page, cosmetic ->
            selections += page to cosmetic
            CuriosDisplayPage(0, 1, 0, 1, true, emptyList())
        }
        val module = CuriosModule.factory(view).create(context)
        try {
            module.tick(context.snapshot())
            assertEquals(listOf(0 to false), selections, "initial display reads the real functional view through its read-only seam")
            module.input(ModuleInput.PointerPressed(8.0, 8.0, 0, 0))
            assertEquals(1, selections.size, "input does not read an inventory or render a frame")
            module.tick(context.snapshot())
            assertEquals(listOf(0 to false, 0 to true), selections, "the next tick selects cosmetic display without creating an inventory action")
            assertEquals(0L, context.settings.snapshot()!!.revision, "temporary view selection does not alter layout settings")
        } finally {
            module.close()
            layout.close()
        }
    }

    private class DisplayHost(
        override val instanceId: String,
        override val settings: ModuleSettingsPort,
        private val commandPort: HostCommandPort? = null,
        override val kind: LayoutKind = LayoutKind.BACKPACK,
    ) : ModuleClientContext {
        override val typeId = CompatModuleDefinitions.curiosEquipment.id
        override val generation = 1L
        override val commands: HostCommandPort = commandPort ?: object : HostCommandPort {
            override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) =
                CommandAvailability.Unavailable(CommandRejection.UNAVAILABLE)
            override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P, result: (CommandFinal<R>) -> Unit): CommandSubmission =
                error("A display switch must not submit game or inventory commands")
        }
        override fun snapshot() = ModuleClientSnapshot(162, 198, LayoutMode.USE, settings.snapshot()!!, 0L, ModuleFocus.NONE, 1L,
            CompatModuleDefinitions.curiosEquipment.defaultVariantId)
        override fun invalidateContent() = true
        override fun openNativePage(open: Runnable): PageOpenResult = error("The display switch must not open a native menu")
    }

    /** Valid public-port fixture: callbacks stay pending until the test supplies a real final.
     * Reply bytes traverse the production bounded codec; this is not a network/GameTest claim. */
    private class QueuedCommands : HostCommandPort {
        class Call(val id: String, val parameters: ByteArray, val finish: (CommandFinal<CuriosControlsSnapshot>) -> Unit)
        val calls = mutableListOf<Call>()
        override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) = CommandAvailability.Available
        override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P, result: (CommandFinal<R>) -> Unit): CommandSubmission {
            calls += Call(command.id, command.parameters.encode(parameters)) { final ->
                when (final) {
                    is CommandFinal.Completed -> result(CommandFinal.Completed(command.reply.decode(CuriosCommands.snapshot.encode(final.reply))))
                    is CommandFinal.Rejected -> result(final)
                }
            }
            return CommandSubmission.Queued(CommandRequestId())
        }
    }
}
