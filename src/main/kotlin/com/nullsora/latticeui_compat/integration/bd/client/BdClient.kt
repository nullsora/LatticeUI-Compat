package com.nullsora.latticeui_compat.integration.bd.client

import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.inventory.ModuleInventoryStatus
import com.nullsora.latticeui.api.client.inventory.ModuleSlotPlacement
import com.nullsora.latticeui.api.commands.*
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions.bdNetwork
import com.nullsora.latticeui_compat.integration.bd.shared.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.PacketDistributor
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

internal object BdClient {
    val modules = mutableSetOf<BdModule>()
    private var art: BdClientArt? = null

    fun resourcesReloaded() {
        art?.resourcesReloaded()
    }

    fun register() {
        val theme = BdTheme(loadBdClientArt(checkNotNull(BdVersion.installed())).also { art = it })
        BdStock.receive = { stock -> modules.toList().forEach { it.receive(stock) } }
        val factory = ClientModuleFactory { context ->
            val client = Minecraft.getInstance()
            BdModule(context, requireNotNull(client.screen), requireNotNull(client.player).uuid, theme).also { modules += it }
        }
        check(ClientModules.register(BD_STORAGE, factory, cursorOnly = true, frameTint = theme.frameTint,
            taskbarIcon = ResourceLocation.fromNamespaceAndPath(BD_MOD, "net_creater"))
            is ClientModuleRegistrationResult.Registered)
        check(ClientModules.register(BD_CRAFT, factory, inventory = true, frameTint = theme.frameTint,
            taskbarIcon = ResourceLocation.fromNamespaceAndPath(BD_MOD, "net_pathway"))
            is ClientModuleRegistrationResult.Registered)
    }
}

internal object BdViews {
    fun current(screen: Screen): Long? = BdClient.modules.singleOrNull { it.craft && it.screen === screen }?.currentCraft()
    // Even a storage-only select consumes the next sequence reserved by a preview.
    fun restoring(screen: Screen) = BdClient.modules.any { it.screen === screen && it.restoring }
}

/** Layout files already isolate worlds/servers, layouts and instances, but not accounts.
 * Keep most recent accounts first. Never send the local account list to the server. */
internal class BdPreferences(player: UUID) {
    private val prefix = "$player="

    fun read(local: String): String = local.lineSequence().firstOrNull { it.startsWith(prefix) }
        ?.removePrefix(prefix)?.takeIf { it.length <= 768 }.orEmpty()

    fun remember(local: String, preference: String): String = buildString {
        require(preference.length in 1..768 && preference.none { it == '\n' || it == '\r' })
        append(prefix).append(preference)
        for (line in local.lineSequence()) {
            if (line.isBlank() || line.startsWith(prefix)) continue
            if (length + line.length + 1 > bdNetwork.maxLength) break
            append('\n').append(line)
        }
    }
}

internal fun bdText(key: String, vararg args: Any) = Component.translatable("screen.latticeui_compat.bd.$key", *args)

internal class BdModule(private val context: ModuleClientContext, val screen: Screen, player: UUID,
                        private val theme: BdTheme,
                        private val unsubscribe: (Long) -> Unit = { view ->
                            if (Minecraft.getInstance().connection != null) PacketDistributor.sendToServer(BdUnsubscribe(view))
                        }) : ClientModule {
    companion object {
        private val views = AtomicLong()
    }
    private val preferences = BdPreferences(player)
    val craft = context.typeId == BD_CRAFT
    private val view = views.incrementAndGet()
    private val select = BdCommands.select(context.typeId)
    private val choices = BdCommands.choices(context.typeId)
    private var binding: BdBinding? = null
    private data class Browsing(val preference: String?, override val taskbarLabel: String?,
                                val storage: BdBrowser.Browsing?, val pendingPreference: Boolean) : ModuleMinimizedState
    private var selected: String? = null
    private var resumed: Browsing? = null
    private var picker: List<BdChoice>? = null
    private var offset = 0
    private var receiptTicks = 0
    private var message: Component? = null
        set(value) { field = value; receiptTicks = if (value == null) 0 else 100 }
    private var busy = false
    private var tried = false
    private var closed = false
    private var save: String? = null
    private var timeout = 0
    private val storage = if (craft) null else BdBrowser(::transfer)
    private fun preference(local: String) = resumed?.preference ?: preferences.read(local)
    val restoring get() = !closed && (!tried || busy) && context.inventory?.status != ModuleInventoryStatus.UNAVAILABLE &&
        context.snapshot()?.let { preference(it.settings.settings[bdNetwork]).isNotEmpty() } == true

    override fun saveMinimizedState(): ModuleMinimizedState =
        resumed?.let { if (tried && !busy) it.copy(taskbarLabel = null) else it }
            ?: Browsing(selected, binding?.name, storage?.browsing(), save != null && save == selected)

    override fun restoreMinimizedState(state: ModuleMinimizedState) {
        // Never inherit a view id, generation, cursor endpoint or resource handle.
        resumed = state as? Browsing
    }

    fun currentCraft(): Long? = if (busy || picker != null) null else boundCraft()

    private fun boundCraft(): Long? {
        val id = binding?.generation ?: return null
        if (!craft || context.snapshot()?.mode != LayoutMode.USE ||
            context.inventory?.status != ModuleInventoryStatus.READY || Minecraft.getInstance().screen !== screen) return null
        val metadata = context.inventory?.snapshot()?.metadata ?: return null
        return id.takeIf { metadata.size == 8 && ByteBuffer.wrap(metadata).long == id }
    }

    override fun tick(state: ModuleClientSnapshot) {
        theme.refresh()
        if (state.mode != LayoutMode.USE) return
        val inventory = context.inventory ?: return
        if (inventory.status != ModuleInventoryStatus.READY) return
        if (receiptTicks > 0 && --receiptTicks == 0) message = null
        if (busy && ++timeout > 200) {
            request++
            busy = false
            message = bdText("uncertain")
        }
        val local = state.settings.settings[bdNetwork]
        if (!tried && !busy) {
            val preference = preference(local)
            if (preference.isEmpty()) tried = true
            else if (context.commands.availability(select) == CommandAvailability.Available) bind(preference, false)
        }
        save?.let { value ->
            val result = context.settings.submit(state.settings.revision, 1, mapOf(bdNetwork.id to preferences.remember(local, value)))
            if (result !is SettingsCommitResult.Rejected) save = null
            else if (result.error.reason != com.nullsora.latticeui.api.SettingsFailure.READ_ONLY) {
                save = null
                message = bdText("unsaved")
            }
        }
        if (craft) {
            val stock = inventory.snapshot() ?: return
            if (binding != null && !busy && boundCraft() == null) revoke()
            val placements = if (picker != null || binding == null) emptyList() else stock.slots.map { slot ->
                val cell = BdLayout.craftCells.getValue(slot.key)
                ModuleSlotPlacement(slot.key, cell.x + 1, cell.y + 1)
            }
            inventory.place(stock.generation, placements)
        } else storage?.tick(state)
    }

    private var request = 0L
    private fun <P : Any, R : Any> submit(command: CommandDefinition<P, R>, value: P, success: (R) -> Unit) {
        val token = ++request
        busy = true
        message = null
        timeout = 0
        val submitted = context.commands.submit(command, value) { result ->
            if (request != token) return@submit
            busy = false
            when (result) {
                is CommandFinal.Completed -> success(result.reply)
                is CommandFinal.Rejected -> message = bdText(if (result.mayHaveApplied) "uncertain" else "denied")
            }
        }
        if (submitted is CommandSubmission.LocalRejected) {
            busy = false
            message = bdText("denied")
        }
    }

    private fun bind(preference: String, remember: Boolean) {
        tried = true
        submit(select, BdSelection(view, preference)) { next ->
            val restored = resumed?.takeIf { !remember && it.preference == preference }
            storage?.reset(restored?.storage)
            resumed = null
            selected = preference
            binding = next
            picker = null
            if (remember || restored?.pendingPreference == true) save = preference
        }
    }

    private fun browse(start: Int) {
        tried = true
        submit(choices, start) {
            if (craft) context.inventory?.let { inventory ->
                inventory.snapshot()?.let { stock -> inventory.place(stock.generation, emptyList()) }
            }
            picker = it
            offset = start
        }
    }

    private fun transfer(action: BdOperation, handle: Int, amount: Long) {
        val target = binding ?: return
        submit(BdCommands.transfer, BdTransfer(target.generation, handle, action, amount)) { moved ->
            message = if (moved > 0) bdText("moved", moved) else bdText("refused")
            if (moved > 0) receiptTicks = 50
        }
    }

    private fun revoke() {
        selected = null
        binding = null
        message = bdText("revoked")
        storage?.reset()
    }

    fun receive(stock: BdStock) {
        if (!craft && stock.generation == binding?.generation && context.snapshot() != null) {
            if (stock.revoked) revoke() else storage?.update(stock.entries, stock.more)
        }
    }

    override fun render(frame: ModuleRenderFrame) {
        val layout = BdLayout(frame.state.width, frame.state.height)
        val ui = BdSurface(frame, theme)
        val status = context.inventory?.status
        val enabled = !busy && status == ModuleInventoryStatus.READY
        val options = picker
        val network = binding
        val hoveredCell = if (craft && network != null && options == null)
            context.inventory?.hoveredSlotKey()?.let { BdLayout.craftCells[it] } else null
        val title = when {
            status == ModuleInventoryStatus.UNAVAILABLE -> bdText("unavailable")
            status != ModuleInventoryStatus.READY -> bdText("waiting")
            options != null -> bdText("cancel")
            network != null -> Component.literal(network.name)
            else -> Component.translatable("screen.latticeui_compat.module.${context.typeId.substringAfter(':')}")
        }
        ui.chrome {
            header(layout.header, title, craft, network != null, options != null, !enabled,
                message.takeIf { status == ModuleInventoryStatus.READY })
            panel(layout.header.bottom, frame.state.height)
            if (options != null) {
                if (options.isEmpty()) status(layout.option(0), bdText("empty"))
                options.take(layout.rows).forEachIndexed { i, option ->
                    val source = option.preference.split('|')
                    val member = source.size == 1
                    val proof = if (member) bdText("member") else bdText("terminal",
                        source[1].substringAfter(':'), source[2], source[3])
                    button(layout.option(i), Component.literal("${option.name} · ").append(proof),
                        if (member) BdIcon.Main else BdIcon.Switch, enabled = enabled, left = true)
                }
                button(layout.prev, bdText("prev"), BdIcon.ChevronLeft, enabled = enabled && offset > 0)
                button(layout.next, bdText("next"), BdIcon.ChevronRight, enabled = enabled && options.size > layout.rows)
            } else if (network != null && craft) {
                crafting(hoveredCell)
                button(BdLayout.clear, bdText("clear"), BdIcon.Close, enabled = enabled)
            }
        }
        if (options != null) return
        when {
            network == null -> ui.standby(layout, bdText(if (busy) "waiting" else "select"), enabled)
            !craft -> storage?.render(ui, enabled)
        }
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        val consumed = ModuleInputReply(true, ModuleFocusRequest.CLEAR)
        val state = context.snapshot() ?: return consumed
        if (event is ModuleInput.KeyPressed && state.focus != ModuleFocus.TEXT) return ModuleInputReply()
        if (event is ModuleInput.FocusChanged) storage?.input(event, state)
        if (busy) return consumed
        if (event is ModuleInput.PointerPressed) {
            if (context.inventory?.status != ModuleInventoryStatus.READY) return consumed
            val layout = BdLayout(state.width, state.height)
            val options = picker
            if (event in layout.header || (options == null && binding == null && event in layout.select)) {
                if (event.button != 0) return consumed
                if (options != null) picker = null else browse(0)
                return consumed
            }
            if (options != null) {
                if (event.button != 0) return consumed
                val n = layout.rows
                when {
                    event in layout.prev && offset > 0 -> browse((offset - n).coerceAtLeast(0))
                    event in layout.next && options.size > n -> browse(offset + n)
                    else -> (0 until minOf(n, options.size)).firstOrNull { event in layout.option(it) }
                        ?.let { bind(options[it].preference, true) }
                }
                return consumed
            }
            message = null
            if (craft && event in BdLayout.clear && event.button == 0) {
                currentCraft()?.let { submit(BdCommands.clear, it) { message = bdText("cleared") } }
            }
        }
        return if (picker == null && binding != null) storage?.input(event, state) ?: consumed else consumed
    }

    override fun close() {
        if (closed) return
        closed = true
        request++
        binding = null
        BdClient.modules.remove(this)
        if (!craft && tried) unsubscribe(view)
    }
}
