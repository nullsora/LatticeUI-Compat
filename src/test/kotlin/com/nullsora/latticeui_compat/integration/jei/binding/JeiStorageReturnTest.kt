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
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.bd.client.*
import com.nullsora.latticeui_compat.integration.bd.shared.*
import dev.compixel.ui.theme.Schemes
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class JeiStorageReturnTest {
    @Test fun `storage selection after catalog warmup cannot consume the inventory preview ticket`() {
        val player = UUID.randomUUID()
        val screen = object : Screen(Component.empty()) {}
        val local = BdPreferences(player).remember("", "42")
        val settings = CompatModuleDefinitions.bdStorage.settings.validate(1, mapOf("network" to local)) as SettingsValidation.Valid
        val state = ModuleClientSnapshot(198, 180, LayoutMode.USE, ModuleSettingsSnapshot(settings.settings, 0),
            0, ModuleFocus.NONE, 1, "default")
        val actions = mutableListOf<String>()
        var warm = false
        lateinit var reply: () -> Unit
        val context = object : ModuleClientContext {
            override val instanceId = "storage"
            override val typeId = BD_STORAGE
            override val kind = LayoutKind.BACKPACK
            override val generation = 1L
            override val settings: ModuleSettingsPort get() = error("restore must not rewrite preferences")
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
                    assertEquals("42", (parameters as BdSelection).preference)
                    actions += command.id
                    val bytes = BdCommands.select(BD_STORAGE).reply.encode(BdBinding(9, "test"))
                    reply = { result(CommandFinal.Completed(command.reply.decode(bytes))) }
                    return CommandSubmission.Queued(CommandRequestId())
                }
            }
        }
        val storage = BdModule(context, screen, player, BdTheme { Schemes.Empty })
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
        } finally {
            BdClient.modules.remove(storage)
        }
    }
}
