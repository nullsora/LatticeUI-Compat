package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.integration.jei.target.*
import com.mojang.blaze3d.platform.InputConstants
import java.util.IdentityHashMap
import net.minecraft.network.chat.Component

class JeiBookmarksModule private constructor(
    private val context: ModuleClientContext,
    private val bookmarks: JeiBookmarks,
) : ClientModule {
    private var snapshot: BookmarkSnapshot? = null
    private val sizes = IdentityHashMap<BookmarkEntry, IngredientDimensions>()
    private var nativeWidth = 16
    private var nativeHeight = 16
    private var closed = false
    private var page = 0
    private var openingPage = false
    private var frameSerial = 0L
    private var notice: Component? = Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting")
    private var failedStamp: BookmarkStamp? = null
    private data class Press(val snapshot: BookmarkSnapshot, val source: BookmarkEntry, val state: ModuleClientSnapshot,
                             val x: Double, val y: Double, val action: BookmarkAction?, var dragging: Boolean = false)
    private var press: Press? = null
    private data class Navigation(val snapshot: BookmarkSnapshot, val state: ModuleClientSnapshot, val direction: Int)
    private var navigation: Navigation? = null

    override fun tick(state: ModuleClientSnapshot) {
        val live = context.snapshot() ?: return
        if (closed || live.mode != LayoutMode.USE) { discard(); return }
        val read = bookmarks.read()
        if (closed || context.snapshot()?.mode != LayoutMode.USE) { discard(); return }
        val next = (read as? BookmarkRead.Ready)?.snapshot
        if (read is BookmarkRead.Unavailable) notice = when (val state = read.state) {
            is BookmarkState.Unavailable -> Component.translatable("screen.latticeui_compat.jei_bookmarks.unavailable", state.detail)
            is BookmarkState.Waiting -> Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting_detail", state.detail)
            else -> Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting")
        }
        if (next === snapshot) { clampPage(live); return }
        if (next != null && next.stamp == failedStamp) return
        discard()
        // Actual content replacement retires the host's old capture. Unchanged ticks and local
        // wheel paging deliberately do not invalidate content, so a held drag can span pages.
        context.invalidateContent()
        if (next == null) return
        val measurementState = context.snapshot() ?: return
        if (closed || measurementState.mode != LayoutMode.USE) return
        notice = null
        snapshot = next
        val serial = frameSerial
        fun currentMeasurement() = bookmarks.isCurrent(next) && !closed && serial == frameSerial &&
            snapshot === next && context.snapshot() == measurementState
        for (entry in next.entries.filter { it.visible }) {
            val size = when (val call = bookmarks.dimensions(next, entry)) {
                is EntryCallResult.Completed -> call.value
                is EntryCallResult.Failed -> { block(next, call.detail); return }
                EntryCallResult.Stale -> { discard(); return }
            }
            if (size.width <= 0 || size.height <= 0) { block(next, "Invalid native dimensions ${size.width}x${size.height}"); return }
            if (!currentMeasurement()) { discard(); return }
            sizes[entry] = size
        }
        nativeWidth = sizes.values.maxOfOrNull { it.width } ?: 16
        nativeHeight = sizes.values.maxOfOrNull { it.height } ?: 16
        clampPage(live)
    }

    private fun layout(state: ModuleClientSnapshot) = JeiBookmarksLayout.calculate(state.variantId, state.width, state.height, nativeWidth, nativeHeight)

    private fun cells(state: ModuleClientSnapshot): List<JeiBookmarkCell> {
        val current = snapshot ?: return emptyList()
        if (!bookmarks.isCurrent(current)) return emptyList()
        val plan = layout(state) ?: return emptyList()
        if (plan.capacity == 0) return emptyList()
        clampPage(state)
        return current.entries.filter { it.visible }.drop(page * plan.capacity).take(plan.capacity).mapIndexed { index, entry ->
            val size = sizes[entry] ?: return emptyList()
            JeiBookmarkCell(entry, (plan.catalogue.x + index % plan.columns * plan.cellWidth + 1).toInt(),
                (plan.catalogue.y + index / plan.columns * plan.cellHeight + 1).toInt(), size.width, size.height)
        }
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        val state = context.snapshot() ?: return ModuleInputReply()
        if (closed || state.mode != LayoutMode.USE || state.focus == ModuleFocus.TEXT) return ModuleInputReply()
        val serial = frameSerial
        if (event is ModuleInput.FocusChanged) {
            if (event.focus == ModuleFocus.NONE || event.reason == ModuleFocusChange.CANCELLED) pointerCaptureCancelled()
            return ModuleInputReply()
        }
        if (event !is ModuleInput.KeyPressed && event !is ModuleInput.PointerPressed && event !is ModuleInput.PointerReleased &&
            event !is ModuleInput.PointerDragged && event !is ModuleInput.Scrolled) return ModuleInputReply()
        val observed = snapshot ?: return ModuleInputReply()
        if (!stillObserved(observed)) {
            discard()
            context.invalidateContent()
            return ModuleInputReply(consumed = true)
        }
        if (closed || serial != frameSerial || context.snapshot() != state) return ModuleInputReply(consumed = true)
        if (event is ModuleInput.PointerPressed) {
            press = null
            navigation = null
            val current = snapshot ?: return ModuleInputReply()
            if (event.button == 0 && bookmarks.isCurrent(current)) {
                val plan = layout(state) ?: return ModuleInputReply()
                val pointer = ModulePointer(event.x, event.y)
                val direction = when { plan.previous.contains(pointer) -> -1; plan.next.contains(pointer) -> 1; else -> 0 }
                if (direction != 0) {
                    if (serial != frameSerial || context.snapshot() != state || snapshot !== current) return ModuleInputReply(consumed = true)
                    val enabled = if (direction < 0) page > 0 else page < pages(state) - 1
                    if (enabled) navigation = Navigation(current, state, direction)
                    return ModuleInputReply(consumed = true, capturePointer = enabled)
                }
            }
            val cell = cells(state).firstOrNull { it.contains(event.x, event.y) } ?: return ModuleInputReply()
            if (serial != frameSerial || context.snapshot() != state || snapshot !== current) return ModuleInputReply(consumed = true)
            if (event.button == 0) {
                // Only the actual press may authorize a click. Release may finish it, but may
                // not introduce a new shortcut after a modifier or key binding changes.
                val action = matchAction(current, InputConstants.Type.MOUSE.getOrCreate(event.button))
                if (!actionContextCurrent(current, state, serial)) return ModuleInputReply(consumed = true)
                press = Press(current, cell.entry, state, event.x, event.y, action)
                return ModuleInputReply(consumed = true, capturePointer = true)
            }
            return nativeAction(ModulePointer(event.x, event.y), state, InputConstants.Type.MOUSE.getOrCreate(event.button))
        }
        if (event is ModuleInput.PointerDragged) {
            if (navigation != null && event.button == 0) return ModuleInputReply(consumed = true)
            val held = press ?: return ModuleInputReply()
            if (event.button != 0) return ModuleInputReply()
            if (!validPress(held, state)) { press = null; return ModuleInputReply(consumed = true) }
            if (event.x.isFinite() && event.y.isFinite() &&
                (event.x - held.x) * (event.x - held.x) + (event.y - held.y) * (event.y - held.y) >= 16.0) held.dragging = true
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.Scrolled) {
            val plan = layout(state) ?: return ModuleInputReply()
            val current = snapshot ?: return ModuleInputReply()
            if (!bookmarks.isCurrent(current) || !event.scrollY.isFinite() || !plan.catalogue.contains(ModulePointer(event.x, event.y))) return ModuleInputReply()
            page = (page.toLong() + if (event.scrollY < 0) 1 else if (event.scrollY > 0) -1 else 0)
                .coerceIn(0, (pages(state) - 1).toLong()).toInt()
            frameSerial++
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerReleased) {
            val nav = navigation
            if (nav != null && event.button == 0) {
                navigation = null
                val plan = layout(state)
                val button = if (nav.direction < 0) plan?.previous else plan?.next
                if (bookmarks.isCurrent(nav.snapshot) && serial == frameSerial && samePresentation(nav.state, state) && snapshot === nav.snapshot &&
                    button?.contains(ModulePointer(event.x, event.y)) == true) {
                    page = (page + nav.direction).coerceIn(0, pages(state) - 1)
                    frameSerial++
                }
                return ModuleInputReply(consumed = true)
            }
            val held = press ?: return ModuleInputReply()
            if (event.button != 0) return ModuleInputReply()
            press = null
            if (held.dragging && validPress(held, state)) {
                val anchor = cells(state).firstOrNull { it.contains(event.x, event.y) }
                if (anchor != null && serial == frameSerial && context.snapshot() == state && snapshot === held.snapshot) {
                    when (val call = bookmarks.move(held.snapshot, held.source, anchor.entry,
                        if (event.x < anchor.x + anchor.width / 2.0) BookmarkMovePosition.BEFORE else BookmarkMovePosition.AFTER)) {
                        is EntryCallResult.Failed -> block(held.snapshot, call.detail)
                        else -> discard()
                    }
                }
            } else if (validPress(held, state) && cells(state).any { it.entry === held.source && it.contains(event.x, event.y) } &&
                serial == frameSerial && context.snapshot() == state) {
                performAction(held.snapshot, held.source, held.action)
            }
            return ModuleInputReply(consumed = true)
        }
        if (event !is ModuleInput.KeyPressed) return ModuleInputReply()
        val pointer = event.pointer ?: return ModuleInputReply()
        return nativeAction(pointer, state, InputConstants.getKey(event.keyCode, event.scanCode))
    }

    private fun nativeAction(pointer: ModulePointer, state: ModuleClientSnapshot, key: InputConstants.Key): ModuleInputReply {
        val serial = frameSerial
        val current = snapshot ?: return ModuleInputReply()
        val cell = cells(state).firstOrNull { it.contains(pointer.x, pointer.y) } ?: return ModuleInputReply()
        val action = matchAction(current, key)
        if (!actionContextCurrent(current, state, serial)) return ModuleInputReply(consumed = true)
        return performAction(current, cell.entry, action)
    }

    private fun matchAction(current: BookmarkSnapshot, key: InputConstants.Key): BookmarkAction? =
        when (val call = bookmarks.actionForKey(key)) {
            is EntryCallResult.Completed -> call.value
            is EntryCallResult.Failed -> { block(current, call.detail); null }
            EntryCallResult.Stale -> { discard(); null }
        }

    private fun actionContextCurrent(current: BookmarkSnapshot, state: ModuleClientSnapshot, serial: Long) =
        bookmarks.isCurrent(current) && !closed && serial == frameSerial && context.snapshot() == state && snapshot === current

    private fun performAction(current: BookmarkSnapshot, entry: BookmarkEntry, action: BookmarkAction?): ModuleInputReply {
        if (action == BookmarkAction.BOOKMARK) {
            when (val call = bookmarks.remove(current, entry)) {
                is EntryCallResult.Failed -> block(current, call.detail)
                else -> discard()
            }
            return ModuleInputReply(consumed = true)
        }
        if (action == BookmarkAction.RECIPES || action == BookmarkAction.USES) {
            openingPage = true
            try {
                context.openNativePage(Runnable {
                    // The authorized host transition intentionally revokes snapshot(). Keep only
                    // this synchronous opaque argument; do not try to reacquire host authority.
                    val callbackSerial = frameSerial
                    if (bookmarks.isCurrent(current) && !closed && callbackSerial == frameSerial && snapshot === current) {
                        when (val call = bookmarks.open(current, entry, if (action == BookmarkAction.RECIPES) NativeQueryAction.RECIPES else NativeQueryAction.USES)) {
                            is EntryCallResult.Failed -> block(current, call.detail)
                            else -> Unit
                        }
                    }
                })
            } finally { openingPage = false }
            discard()
            return ModuleInputReply(consumed = true)
        }
        return ModuleInputReply()
    }

    override fun render(frame: ModuleRenderFrame) = draw(NativeJeiBookmarksSurface(frame, bookmarks))

    private fun stillObserved(expected: BookmarkSnapshot) =
        (bookmarks.read() as? BookmarkRead.Ready)?.snapshot === expected && snapshot === expected

    fun view(): JeiBookmarksView {
        val live = context.snapshot()
        val plan = live?.let(::layout)
        val current = snapshot
        val observed = !closed && live?.mode == LayoutMode.USE && current != null && stillObserved(current) && context.snapshot() == live
        val cells = if (observed) cells(live) else emptyList()
        val message = notice ?: when {
            live?.mode != LayoutMode.USE -> null
            !observed -> Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting")
            plan?.capacity == 0 -> Component.translatable("screen.latticeui_compat.jei_bookmarks.no_fit", nativeWidth, nativeHeight)
            current.entries.none { it.visible } -> Component.translatable("screen.latticeui_compat.jei_bookmarks.empty")
            else -> null
        }
        val pageCount = live?.let(::pages) ?: 1
        return JeiBookmarksView(page.coerceIn(0, pageCount - 1), pageCount, cells, plan, message)
    }

    fun draw(surface: JeiBookmarksSurface) {
        if (closed) return
        val state = context.snapshot() ?: return
        if (state != surface.state) return
        val serial = ++frameSerial
        if (state.mode == LayoutMode.EDIT) {
            (surface as? JeiEditPlaceholderSurface)?.editPlaceholder(Component.translatable("screen.latticeui_compat.module.jei_bookmarks"))
            return
        }
        val view = view()
        if (context.snapshot()?.mode != LayoutMode.USE) return
        surface.chrome(view)
        val current = snapshot ?: return
        fun currentDrawing() = bookmarks.isCurrent(current) && !closed && serial == frameSerial && context.snapshot() == state &&
            state.mode == LayoutMode.USE && snapshot === current
        for (cell in view.cells) {
            if (!currentDrawing()) return
            when (val call = surface.entry(current, cell)) {
                is EntryCallResult.Completed -> Unit
                is EntryCallResult.Failed -> { block(current, call.detail); return }
                EntryCallResult.Stale -> { discard(); return }
            }
        }
        if (press?.dragging == true || !currentDrawing()) return
        val pointer = surface.pointer ?: return
        val cell = view.cells.firstOrNull { it.contains(pointer.x, pointer.y) } ?: return
        surface.highlight(cell)
        val x = surface.screenMouseX
        val y = surface.screenMouseY
        var used = false
        surface.tooltip { tooltip ->
            if (!used && currentDrawing()) {
                used = true
                when (val call = tooltip.entry(current, cell.entry, x, y)) {
                    is EntryCallResult.Failed -> block(current, call.detail)
                    EntryCallResult.Stale -> discard()
                    else -> Unit
                }
            }
        }
    }

    private fun validPress(held: Press, state: ModuleClientSnapshot): Boolean = bookmarks.isCurrent(held.snapshot) && !closed && snapshot === held.snapshot && samePresentation(held.state, state)
    private fun samePresentation(previous: ModuleClientSnapshot, state: ModuleClientSnapshot): Boolean =
        previous.width == state.width && previous.height == state.height && previous.variantId == state.variantId &&
        previous.contentRevision == state.contentRevision && previous.settings.revision == state.settings.revision

    private fun pages(state: ModuleClientSnapshot): Int {
        val capacity = layout(state)?.capacity ?: 0
        val count = snapshot?.entries?.count { it.visible } ?: 0
        return if (capacity == 0) 1 else ((count.toLong() + capacity - 1) / capacity).coerceAtLeast(1).toInt()
    }
    private fun clampPage(state: ModuleClientSnapshot) { page = page.coerceIn(0, pages(state) - 1) }
    private fun block(current: BookmarkSnapshot, detail: String) {
        failedStamp = current.stamp
        notice = Component.translatable("screen.latticeui_compat.jei_bookmarks.unavailable", detail.take(500))
        discard()
    }
    private fun discard() { frameSerial++; snapshot = null; sizes.clear(); nativeWidth = 16; nativeHeight = 16; press = null; navigation = null }
    override fun pointerCaptureCancelled() {
        frameSerial++
        press = null
        navigation = null
    }
    override fun invalidated(reason: ModuleInvalidation) {
        pointerCaptureCancelled()
        if (reason != ModuleInvalidation.GEOMETRY_CHANGED && !(openingPage && reason == ModuleInvalidation.INPUT_CANCELLED)) discard()
        if (reason == ModuleInvalidation.RETIRED) close()
    }
    override fun close() { closed = true; discard() }

    companion object {
        @JvmStatic
        fun factory(bookmarks: JeiBookmarks = RuntimeJeiBookmarks): ClientModuleFactory =
            ClientModuleFactory { JeiBookmarksModule(it, bookmarks) }
    }
}
