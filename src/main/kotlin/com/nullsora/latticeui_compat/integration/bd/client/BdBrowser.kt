package com.nullsora.latticeui_compat.integration.bd.client

import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.api.client.ModuleSlotSheet.Companion.PITCH
import com.nullsora.latticeui_compat.integration.bd.shared.BdEntry
import com.nullsora.latticeui_compat.integration.bd.shared.BdOperation
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import com.wintercogs.beyonddimensions.client.ui.kit.BdIcons
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/** No resource is projected as an inventory cell. Search and order are per display;
 * even a click predating a delta refers to its original server key, never its list index. */
internal class BdBrowser(private val send: (BdOperation, Int, Long) -> Unit) {
    enum class Filter { ALL, ITEMS, FLUIDS, FE }
    enum class Order(val descending: Boolean) { COUNT(true), NAME(false), MOD(false), RECENT(true) }
    data class Browsing(val query: String, val filter: Filter, val order: Order, val reverse: Boolean,
                        val amount: String, val top: Int)
    private enum class Field { SEARCH, AMOUNT }
    private val entries = linkedMapOf<Int, BdEntry>()
    private var ordered = emptyList<BdEntry>()
    private var dirty = false
    private var filter = Filter.ALL
    private var order = Order.COUNT
    private var reverse = false
    private var query = ""
    private var field: Field? = null
    private var amount = ""
    private var top = 0
    private var restoringTop = false
    private val amountLimit get() = amount.toLongOrNull() ?: Long.MAX_VALUE
    private var cachedLayout: BdBrowserLayout? = null
    private fun layout(state: ModuleClientSnapshot) =
        cachedLayout?.takeIf { it.width == state.width && it.height == state.height }
            ?: BdBrowserLayout(state.width, state.height).also { cachedLayout = it }

    fun browsing() = Browsing(query, filter, order, reverse, amount, top)

    fun reset(saved: Browsing? = null) {
        field = null
        top = saved?.top ?: 0
        restoringTop = top > 0
        if (saved != null) {
            query = saved.query
            filter = saved.filter
            order = saved.order
            reverse = saved.reverse
            amount = saved.amount
        }
        entries.clear()
        ordered = emptyList()
        dirty = false
    }

    fun update(changes: List<BdEntry>, more: Boolean) {
        for (entry in changes) {
            if (entry.amount <= 0) entries.remove(entry.handle) else entries[entry.handle] = entry
        }
        if (!more) restoringTop = false
        dirty = true
    }

    private fun refresh() {
        restoringTop = false
        top = 0
        dirty = true
    }

    fun tick(state: ModuleClientSnapshot) {
        if (dirty) {
            val comparator = when (order) {
                Order.COUNT -> compareByDescending<BdEntry> { it.amount }
                Order.NAME -> compareBy { it.key.render.getDisplayName(it.key).string }
                Order.MOD -> compareBy { it.key.modId }
                Order.RECENT -> compareByDescending { it.changed }
            }.thenBy { it.key.sourceId }.thenBy { it.handle }
            val words = query.trim().split(' ').filter { it.isNotBlank() }
            ordered = entries.values.filter { entry ->
                val key = entry.key
                val include = when (filter) {
                    Filter.ALL -> true
                    Filter.ITEMS -> key is ItemStackKey
                    Filter.FLUIDS -> key is FluidStackKey
                    Filter.FE -> key is EnergyStackKey
                }
                include && words.all {
                    if (it.startsWith('@')) key.modId.contains(it.drop(1), true)
                    else key.sourceId.toString().contains(it, true) || key.render.getDisplayName(key).string.contains(it, true)
                }
            }.sortedWith(if (reverse) comparator.reversed() else comparator)
            dirty = false
        }
        // firstIndex clamps the rows actually displayed during a partial initial rescan.
        if (!restoringTop) top = top.coerceIn(0, layout(state).lastRow(ordered.size))
    }

    private val buttons = listOf(BdOperation.PUT_MAIN, BdOperation.PUT_HOTBAR, BdOperation.PUT_SAME, BdOperation.DRAIN)

    fun render(ui: BdSurface, enabled: Boolean) = with(ui.frame) {
        val view = layout(state)
        val count = view.columns
        val first = view.firstIndex(top, ordered.size)
        val font = Minecraft.getInstance().font
        ui.chrome {
            slots(view.grid.x, view.grid.y, count, view.rows)
            field(view.search, BdIcons.Search, query, bdText("search"), this@BdBrowser.field == Field.SEARCH,
                if (query.isEmpty()) bdText("search_hint") else Component.literal(query))
            button(view.filter, bdText(filter.name.lowercase()), BdIcons.Funnel, bdText("filter_hint"),
                enabled, selected = filter != Filter.ALL)
            button(view.order, bdText(order.name.lowercase()), if (order.descending != reverse) BdIcons.ArrowDown else BdIcons.ArrowUp,
                bdText("sort_hint"), enabled)
            for (i in buttons.indices) {
                val action = buttons[i].name.lowercase()
                button(view.actions[i], bdText(action), if (buttons[i] == BdOperation.DRAIN) BdIcons.ArrowDown else BdIcons.ToStorage,
                    bdText("${action}_hint"), enabled)
            }
            field(view.amount, BdIcons.Pencil, amount, Component.literal("∞"), this@BdBrowser.field == Field.AMOUNT,
                bdText("amount_hint", amount.ifEmpty { "∞" }))
        }
        val over = if (hovered) view.cellAt(mouseX, mouseY) else null
        repeat(view.rows * count) { i ->
            val x = view.grid.x + i % count * PITCH + 1
            val y = view.grid.y + i / count * PITCH + 1
            val entry = ordered.getOrNull(first + i) ?: return@repeat
            val renderer = entry.key.render
            renderer.render(gui, entry.key, x, y)
            ui.amount(renderer.getCountText(entry.amount), x, y)
            if (over == i) tooltip { graphics ->
                renderer.renderTooltip(graphics, font, entry.key, entry.amount, screenMouseX.toInt(), screenMouseY.toInt())
            }
        }
        if (over != null) ui.highlight(view.grid.x + over % count * PITCH, view.grid.y + over / count * PITCH, PITCH)
    }

    private fun edit(value: String) {
        when (field) {
            Field.SEARCH -> { query = value.take(96); refresh() }
            Field.AMOUNT -> if (value.isEmpty() || value.toLongOrNull()?.let { it > 0 } == true) amount = value
            null -> Unit
        }
    }

    fun input(event: ModuleInput, state: ModuleClientSnapshot): ModuleInputReply {
        val value = if (field == Field.AMOUNT) amount else query
        when (event) {
            is ModuleInput.FocusChanged -> if (event.focus != ModuleFocus.TEXT) field = null
            is ModuleInput.CharacterTyped -> if (event.character >= ' ') edit(value + event.character)
            is ModuleInput.KeyPressed -> when (event.keyCode) {
                GLFW.GLFW_KEY_BACKSPACE -> edit(value.dropLast(1))
                GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> field = null
            }
            is ModuleInput.Scrolled -> {
                restoringTop = false
                val direction = if (event.scrollY > 0) -1 else 1
                val last = layout(state).lastRow(ordered.size)
                top = (top.coerceAtMost(last) + direction).coerceIn(0, last)
            }
            is ModuleInput.PointerPressed -> {
                field = null
                val left = event.button == GLFW.GLFW_MOUSE_BUTTON_LEFT
                val right = event.button == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                val shift = event.modifiers and GLFW.GLFW_MOD_SHIFT != 0
                val view = layout(state)
                val button = view.actions.indexOfFirst { event in it }
                val cell = view.cellAt(event.x, event.y)
                when {
                    (left || right) && event in view.search -> { field = Field.SEARCH; if (right) edit("") }
                    left && event in view.filter -> { filter = Filter.entries[(filter.ordinal + 1) % Filter.entries.size]; refresh() }
                    (left || right) && event in view.order -> {
                        if (right) reverse = !reverse else order = Order.entries[(order.ordinal + 1) % Order.entries.size]
                        refresh()
                    }
                    (left || right) && event in view.amount -> { field = Field.AMOUNT; if (right) edit("") }
                    left && button >= 0 -> {
                        val action = if (buttons[button] == BdOperation.DRAIN && shift) BdOperation.DRAIN_ALL else buttons[button]
                        send(action, 0, amountLimit)
                    }
                    cell != null && event.button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> field = Field.AMOUNT
                    cell != null && (left || right) -> {
                        val entry = ordered.getOrNull(view.firstIndex(top, ordered.size) + cell)
                        val cursor = Minecraft.getInstance().player?.containerMenu?.carried
                        val action = when {
                            cursor != null && !cursor.isEmpty -> when {
                                right && entry != null -> if (shift) BdOperation.FILL_ALL else BdOperation.FILL
                                right -> if (shift) BdOperation.DRAIN_ALL else BdOperation.DRAIN
                                else -> BdOperation.PUT
                            }
                            entry == null -> null
                            shift && right -> BdOperation.TAKE_ALL
                            shift || entry.key is FluidStackKey -> BdOperation.QUICK_MOVE
                            right -> BdOperation.TAKE_HALF
                            else -> BdOperation.TAKE
                        }
                        if (action != null) {
                            val deposit = action == BdOperation.PUT || action == BdOperation.DRAIN || action == BdOperation.DRAIN_ALL
                            send(action, if (deposit) 0 else requireNotNull(entry).handle, amountLimit)
                        }
                    }
                }
            }
            else -> Unit
        }
        return ModuleInputReply(true, if (field == null) ModuleFocusRequest.CLEAR else ModuleFocusRequest.TEXT)
    }
}
