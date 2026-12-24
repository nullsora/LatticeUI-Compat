package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.*
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.api.client.commands.CommandRequestId
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.commands.HostCommandPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryPort
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.*
import com.nullsora.latticeui.api.commands.recipe.*
import com.nullsora.latticeui.client.extensions.settings.settingsPort
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.bd.client.*
import com.nullsora.latticeui_compat.integration.bd.shared.*
import dev.compixel.ui.theme.Schemes
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.UUID

class JeiStorageReturnTest {
    private class Storage {
        val player = UUID.randomUUID()
        val screen = object : Screen(Component.empty()) {}
        val local = BdPreferences(player).remember("", "42")
        val settings = CompatModuleDefinitions.bdStorage.settings.validate(1, mapOf("network" to local)) as SettingsValidation.Valid
        var state = ModuleClientSnapshot(198, 180, LayoutMode.USE, ModuleSettingsSnapshot(settings.settings, 0),
            0, ModuleFocus.NONE, 1, "default")
        val actions = mutableListOf<String>()
        val views = mutableListOf<Long>()
        val unsubscribed = mutableListOf<Long>()
        var warm = false
        var writer: ModuleSettingsPort? = null
        val selections = mutableListOf<String>()
        lateinit var reply: () -> Unit
        val context = object : ModuleClientContext {
            override val instanceId = "storage"
            override val typeId = BD_STORAGE
            override val kind = LayoutKind.BACKPACK
            override val generation = 1L
            override val settings: ModuleSettingsPort get() = writer ?: error("restore must not rewrite preferences")
            override fun snapshot() = state
            override fun invalidateContent() = false
            override fun openNativePage(open: Runnable) = error("already returned")
            override val inventory = object : ModuleInventoryPort {
                override val status = ModuleInventoryStatus.READY
                override fun snapshot() = null
                override fun place(generation: Long, slots: List<ModuleSlotPlacement>) = error("no real storage cells")
            }
            override val commands = object : HostCommandPort {
                override fun <P : Any, R : Any> availability(command: CommandDefinition<P, R>) =
                    if (warm) CommandAvailability.Available else CommandAvailability.Unavailable(CommandRejection.UNAVAILABLE)

                override fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, parameters: P,
                    result: (CommandFinal<R>) -> Unit): CommandSubmission {
                    if (command.id == "$BD_STORAGE/options") {
                        val bytes = BdCommands.choices(BD_STORAGE).reply.encode(listOf(BdChoice("77", "new")))
                        reply = { result(CommandFinal.Completed(command.reply.decode(bytes))) }
                        return CommandSubmission.Queued(CommandRequestId())
                    }
                    selections += (parameters as BdSelection).preference
                    views += parameters.view
                    actions += command.id
                    val generation = 8L + views.size
                    val bytes = BdCommands.select(BD_STORAGE).reply.encode(BdBinding(generation, "test$generation"))
                    reply = { result(CommandFinal.Completed(command.reply.decode(bytes))) }
                    return CommandSubmission.Queued(CommandRequestId())
                }
            }
        }
        fun module(client: ModuleClientContext = context) =
            BdModule(client, screen, player, BdTheme { Schemes.Empty }) { unsubscribed += it }
    }

    @Test fun `covering BD keeps the view but temporarily hiding it retires the subscription and revalidates on return`(
        @TempDir directory: Path,
    ) {
        val definitions = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.bdStorage)
            register(CompatModuleDefinitions.jeiBrowser)
        }.freeze()
        for (kind in LayoutKind.entries) with(Storage()) {
            val store = LayoutStore(directory.resolve(kind.fileId), registry = definitions)
            val layout = store.open(LayoutEnvironment.singleplayer(directory), kind)
            try {
                layout.resize(1400, 900)
                fun add(type: String) = requireNotNull(layout.addModule(requireNotNull(definitions.find(type)))).instanceId
                val storage = add(BD_STORAGE)
                val front = add(CompatModuleDefinitions.jeiBrowser.id)
                assertTrue(layout.restoreModuleAt(storage, 180.0, 180.0))
                assertTrue(layout.restoreModuleAt(front, 162.0, 162.0))
                layout.setMode(LayoutMode.EDIT)
                assertTrue(layout.resizeModule(front, 252, 216))
                layout.setMode(LayoutMode.USE)
                assertTrue(layout.restoreModuleAt(front, 162.0, 162.0))
                assertTrue(store.saveEdit(layout))
                assertTrue(requireNotNull(store.settingsPort(layout, storage)).submit(0, 1, mapOf("network" to local))
                    is SettingsCommitResult.Applied)
                val clients = ClientModuleRegistry.Builder(definitions).apply {
                    register(CompatModuleDefinitions.jeiBrowser.id, ClientModuleFactory {
                        object : ClientModule { override fun render(frame: ModuleRenderFrame) = Unit }
                    })
                    register(BD_STORAGE, ClientModuleFactory { supplied ->
                        // Only network I/O is substituted; retirement and recreation belong to the real host.
                        module(object : ModuleClientContext by supplied {
                            override val commands = context.commands
                            override val inventory = context.inventory
                        })
                    }, cursorOnly = true)
                }.freeze()
                warm = true
                RealClientHost(layout, kind, definitions, clients, store).use { host ->
                    host.tick(1)
                    reply()
                    assertTrue(layout.activateWindow(storage))
                    assertTrue(layout.setWindowPinned(front, true))
                    host.tick(2)
                    assertEquals(listOf("42"), selections)
                    assertTrue(unsubscribed.isEmpty())
                    layout.toggleWindowsHidden()
                    host.tick(3)
                    assertEquals(views, unsubscribed)
                    assertTrue(layout.activateWindow(storage))
                    host.tick(4)
                    assertEquals(listOf("42", "42"), selections)
                    assertEquals(2, views.distinct().size)
                    reply()
                }
                assertEquals(views, unsubscribed)
            } finally { layout.close() }
        }
    }

    @Test fun `held cursor defers a new network preference through minimization until reauthorized and writable`() = with(Storage()) {
        warm = true
        var held = true
        var attempts = 0
        writer = object : ModuleSettingsPort {
            override fun snapshot() = state.settings
            override fun submit(expectedRevision: Long, schemaVersion: Int, values: Map<String, *>): SettingsCommitResult {
                attempts++
                if (held) return SettingsCommitResult.Rejected(SettingsError(SettingsFailure.READ_ONLY))
                val updated = CompatModuleDefinitions.bdStorage.settings.validate(schemaVersion, values) as SettingsValidation.Valid
                state = state.copy(settings = ModuleSettingsSnapshot(updated.settings, expectedRevision + 1))
                return SettingsCommitResult.Applied(state.settings)
            }
        }
        val saved = module().use { first ->
            first.tick(state)
            reply()
            first.input(ModuleInput.PointerPressed(3.0, 3.0, 0, 0))
            reply()
            first.input(ModuleInput.PointerPressed(3.0, 21.0, 0, 0))
            reply()
            first.tick(state)
            assertEquals(1, attempts)
            first.saveMinimizedState()
        }
        module().use { restored ->
            restored.restoreMinimizedState(saved)
            restored.tick(state)
            assertEquals(1, attempts, "no write before the new view is authorized")
            reply()
            restored.tick(state)
            assertEquals(2, attempts)
            held = false
            restored.tick(state)
            restored.tick(state)
            assertEquals(3, attempts)
        }
        writer = null
        module().use { reopened ->
            reopened.tick(state)
            reply()
            reopened.tick(state)
            assertEquals(listOf("42", "77", "77", "77"), selections)
        }
    }

    @Test fun `storage selection after catalog warmup cannot consume the inventory preview ticket`() = with(Storage()) {
        val storage = module()
        val fill = JeiFillSession()
        val report = RecipeFillReport(RecipeFillStatus.COMPLETE, 1, 1, 1)
        val inventory = FillCandidate("inventory", { true }, {
            actions += "preview"
            it(CommandFinal.Completed(RecipeFillPreview(report, UUID.randomUUID())))
            CommandSubmission.Queued(CommandRequestId())
        }, { _, done ->
            actions += "fill"
            done(CommandFinal.Completed(report))
            CommandSubmission.Queued(CommandRequestId())
        })
        fun tick() {
            storage.tick(state)
            fill.tick(!BdViews.restoring(screen)) { listOf(inventory) }
        }
        BdClient.modules += storage
        try {
            tick()
            assertEquals(FillStage.Returning, fill.stage)
            warm = true
            tick()
            assertEquals(FillStage.Returning, fill.stage)
            reply()
            repeat(3) { tick() }
            assertEquals(listOf("$BD_STORAGE/select", "preview", "fill"), actions)
            assertEquals(FillStage.Done(report), fill.stage)

            val saved = storage.saveMinimizedState()
            assertEquals("test9", saved.taskbarLabel)
            val late = reply
            storage.close()
            assertEquals(views, unsubscribed)
            assertEquals(false, BdViews.restoring(screen))
            val reopened = module()
            BdClient.modules += reopened
            try {
                reopened.restoreMinimizedState(saved)
                reopened.tick(state)
                assertEquals(2, views.distinct().size)
                assertEquals(true, BdViews.restoring(screen))
                late()
                assertEquals(true, BdViews.restoring(screen))
                reply()
                assertEquals(false, BdViews.restoring(screen))
                reopened.receive(BdStock(9, true, emptyList()))
                assertEquals("test10", reopened.saveMinimizedState().taskbarLabel)
                reopened.receive(BdStock(10, true, emptyList()))
                assertEquals(null, reopened.saveMinimizedState().taskbarLabel)
            } finally { reopened.close() }
            assertEquals(views, unsubscribed)
            assertEquals(listOf("42", "42"), selections)
        } finally {
            BdClient.modules.remove(storage)
        }
    }
}
