package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.*

import com.nullsora.latticeui.api.ModuleSettingsSnapshot
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.api.client.ClientModule
import com.nullsora.latticeui.api.client.ClientModuleFactory
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocus
import com.nullsora.latticeui.api.client.ModuleFocusChange
import com.nullsora.latticeui.api.client.ModuleFocusRequest
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModuleInputReply
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.api.client.ModuleRenderFrame
import com.nullsora.latticeui.api.client.PageOpenResult
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import mezz.jei.api.ingredients.IIngredientType
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.util.IdentityHashMap

/**
 * Draft, selection, page and drawing state belong to this instance; the query port shares the
 * real engine. Rendering never queries or saves, and construction does not initialize Minecraft.
 */
class JeiBrowserModule private constructor(
    private val context: ModuleClientContext,
    private val queries: JeiBrowserQueries,
    private val text: JeiBrowserText,
    private val clearBindings: JeiClearBindingReader,
    private val onOsx: () -> Boolean,
) : ClientModule {
    private var committed: ModuleSettingsSnapshot? = null
    private var draft = ""
    private var textFocused = false
    private var lastQueryTick: Long? = null
    private var result: QueryResult? = null
    private var closed = false
    private var page = 0
    private var caret = 0
    private var anchor = 0
    private var selecting = false
    private var saveError: String? = null
    private var contentError: String? = null
    private var failedGeneration: Long? = null
    private var frameSerial = 0L
    private var ownInvalidation = false
    private var textStart = 0
    private var openingPage = false
    private var lastRuntimeGeneration: Long? = null
    // Metadata belongs to one materialized query snapshot. Keep sizes, never renderer handles.
    private var dimensionsFor: QueryResult.Ready? = null
    private val nativeSizes = IdentityHashMap<IIngredientType<*>, IngredientDimensions>()
    private var nativeWidth = DEFAULT_ICON_SIZE
    private var nativeHeight = DEFAULT_ICON_SIZE
    // Navigation belongs to the stable query/UI, never a one-tick typed ingredient snapshot.
    private data class NavigationPress(val direction: Int, val state: ModuleClientSnapshot, val query: String, val runtimeGeneration: Long)
    private var navigationPress: NavigationPress? = null
    private data class ClearPress(val button: Int, val state: ModuleClientSnapshot)
    private var clearPress: ClearPress? = null
    private var invalidateOnTextFocus = false

    override fun tick(state: ModuleClientSnapshot) {
        if (closed) return
        val live = context.snapshot() ?: return
        if (state.mode != LayoutMode.USE || live.mode != LayoutMode.USE) {
            textFocused = false
            selecting = false
            discardResult()
            return
        }
        readSettings(live.settings)
        textFocused = live.focus == ModuleFocus.TEXT
        queries.advanceTick(state.clientTick)
        if (lastQueryTick == state.clientTick) return
        lastQueryTick = state.clientTick
        val previous = result
        discardResult()
        result = queries.query(draft)
        val ready = result as? QueryResult.Ready
        val runtimeChanged = ready != null && lastRuntimeGeneration != null && lastRuntimeGeneration != ready.runtimeGeneration
        val runtimeLost = result is QueryResult.Unavailable && previous !is QueryResult.Unavailable
        if (ready != null) lastRuntimeGeneration = ready.runtimeGeneration
        if (ready != null && failedGeneration != ready.runtimeGeneration) contentError = null
        if (ready != null && contentError == null) measureNativeTypes(ready)
        clampPage(live)
        if (runtimeChanged || runtimeLost) {
            changed()
        } else {
            // A fresh materialized query/stamp replaces every old typed target and revokes its
            // delayed tooltip locally. It does not replace the search control: invalidating the
            // whole host content here would also retire that control's mouse drag capture.
            frameSerial++
        }
    }

    override fun render(frame: ModuleRenderFrame) = draw(NativeJeiBrowserSurface(frame, queries))

    /** Also usable by a headless drawing adapter; never queries, saves, or progresses a probe. */
    fun draw(surface: JeiBrowserSurface) {
        if (closed) return
        val serial = ++frameSerial
        val state = context.snapshot() ?: return
        val frameState = surface.state
        if (frameState.width != state.width || frameState.height != state.height || frameState.variantId != state.variantId ||
            frameState.contentRevision != state.contentRevision || frameState.settings.revision != state.settings.revision ||
            frameState.mode != state.mode) return
        if (state.mode == LayoutMode.EDIT) {
            (surface as? JeiEditPlaceholderSurface)?.editPlaceholder(Component.translatable("screen.latticeui_compat.module.jei_browser"))
            return
        }
        val presentation = view()
        if (context.snapshot()?.mode != LayoutMode.USE) return
        surface.chrome(presentation)
        val ready = result as? QueryResult.Ready ?: return
        if (surface.state.mode != LayoutMode.USE || contentError != null ||
            lastQueryTick != state.clientTick || surface.state.clientTick != state.clientTick ||
              surface.state.width != state.width || surface.state.height != state.height || surface.state.variantId != state.variantId || !queries.isCurrent(ready)) return
        fun currentDrawing(): Boolean {
            val live = context.snapshot() ?: return false
            return !closed && serial == frameSerial && result === ready && live.mode == LayoutMode.USE &&
                live.width == state.width && live.height == state.height && live.variantId == state.variantId &&
                live.contentRevision == state.contentRevision && live.settings.revision == state.settings.revision &&
                live.clientTick == state.clientTick && queries.isCurrent(ready)
        }
        for (cell in presentation.cells) {
            if (!currentDrawing()) return
            when (val call = surface.ingredient(ready, cell)) {
                is EntryCallResult.Completed -> Unit
                is EntryCallResult.Failed -> {
                    block(ready, "Renderer failed: ${call.detail}")
                    if (context.snapshot()?.mode == LayoutMode.USE) {
                        val errorView = view()
                        if (context.snapshot()?.mode == LayoutMode.USE) surface.chrome(errorView)
                    }
                    return
                }
                EntryCallResult.Stale -> { discardResult(); return }
            }
        }
        val pointer = surface.pointer ?: return
        val hovered = presentation.cells.firstOrNull { contains(it, pointer) } ?: return
        if (!currentDrawing()) return
        surface.highlight(hovered)
        val screenX = surface.screenMouseX
        val screenY = surface.screenMouseY
        var used = false
        surface.tooltip { tooltip ->
            if (!used) {
                used = true
                if (currentDrawing()) {
                    when (val call = tooltip.ingredient(ready, hovered.index, screenX, screenY)) {
                        is EntryCallResult.Failed -> block(ready, "Tooltip failed: ${call.detail}")
                        EntryCallResult.Stale -> discardResult()
                        else -> Unit
                    }
                }
            }
        }
    }

    fun view(): JeiBrowserView {
        val state = context.snapshot()
        if (state != null) clampPage(state)
        val ready = result as? QueryResult.Ready
        val cells = if (!closed && state != null && state.mode == LayoutMode.USE && ready != null && contentError == null &&
            lastQueryTick == state.clientTick && queries.isCurrent(ready)) cells(ready, state) else emptyList()
        val layout = state?.let(::layout)
        val available = ((layout?.search?.width ?: 0) - 5).coerceAtLeast(0)
        if (textStart > caret) textStart = caret
        while (textStart < caret && text.width(draft.substring(textStart, caret)) > available) textStart = Character.offsetByCodePoints(draft, textStart, 1)
        val notice = if (state != null && layout == null) "Unknown JEI browser variant: ${state.variantId}" else contentError ?: when (val current = result) {
            is QueryResult.Unavailable -> when (val bridge = current.state) {
                is QueryBridgeState.Disabled -> "JEI queries disabled: ${bridge.failure.detail} ${bridge.failure.recovery}"
                else -> "Waiting for JEI runtime"
            }
            is QueryResult.Rejected -> current.detail
            is QueryResult.Ready -> if (!queries.isCurrent(current)) "Waiting for current JEI query tick" else if (state != null && capacity(state) == 0) "${nativeWidth}x${nativeHeight} native (+${ICON_SPACING}px spacing): resize for a complete ingredient cell" else if (current.entries.isEmpty()) "No results" else null
            null -> "Waiting for current query tick"
        }
        return JeiBrowserView(draft, caret, anchor, textFocused, saveError, notice, page, state?.let(::pageCount) ?: 1, cells, textStart,
            draft != committed?.settings?.get(CompatModuleDefinitions.jeiQuery) || saveError != null, layout, navigationPress?.direction)
    }

    override fun input(event: ModuleInput): ModuleInputReply {
        if (closed) return ModuleInputReply()
        val live = context.snapshot() ?: return ModuleInputReply()
        if (live.mode != LayoutMode.USE) {
            textFocused = false
            selecting = false
            discardResult()
            return ModuleInputReply()
        }
        readSettings(live.settings)
        val clearBinding = clearBindings.read()
        if (event is ModuleInput.FocusChanged) {
            val notifyClear = invalidateOnTextFocus && event.focus == ModuleFocus.TEXT && event.reason == ModuleFocusChange.ORDINARY
            invalidateOnTextFocus = false
            val wasTextFocused = textFocused
            textFocused = event.focus == ModuleFocus.TEXT && event.reason != ModuleFocusChange.CANCELLED
            // A press starts selection before the host confirms requested text focus. Ordinary
            // focus gain must not cancel that same press; loss/cancellation still ends it.
            if (!textFocused) selecting = false
            if (wasTextFocused && !textFocused && event.reason == ModuleFocusChange.ORDINARY) commitDraft()
            // The host has already installed TEXT before this notification. Invalidating here
            // cannot revoke the input window before it accepts the clear action's focus reply.
            if (notifyClear) changed()
            return ModuleInputReply()
        }
        if (event is ModuleInput.PointerPressed) {
            // A higher surface may have retired an unfocused capture and consumed its release
            // without notifying this provider. A newly dispatched press starts a new gesture;
            // none of its later releases may complete an intent left by the previous one.
            clearPress = null
            navigationPress = null
            selecting = false
            invalidateOnTextFocus = false
        }
        val plan = layout(live) ?: return ModuleInputReply()
        if (event is ModuleInput.PointerReleased && clearPress?.button == event.button) {
            val pressed = requireNotNull(clearPress)
            clearPress = null
            if (pressed.state.width == live.width && pressed.state.height == live.height && pressed.state.variantId == live.variantId &&
                plan.search.contains(ModulePointer(event.x, event.y))) return clearSearch()
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerDragged && clearPress?.button == event.button) return ModuleInputReply(consumed = true)
        // Focused Esc/Enter precede the hovered clear action in pinned SearchInputLayer.
        if (event is ModuleInput.KeyPressed && textFocused && live.focus == ModuleFocus.TEXT &&
            event.keyCode in listOf(GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER)) return editKey(event)
        val clearPointer = when (event) {
            is ModuleInput.KeyPressed -> event.pointer
            is ModuleInput.PointerPressed -> ModulePointer(event.x, event.y)
            else -> null
        }
        if (clearPointer != null && plan.search.contains(clearPointer) && clearBinding?.matches(event, onOsx()) == true) {
            if (event is ModuleInput.PointerPressed) {
                selecting = false
                navigationPress = null
                clearPress = ClearPress(event.button, live)
                return ModuleInputReply(consumed = true, capturePointer = true)
            }
            return clearSearch()
        }
        if (event is ModuleInput.PointerReleased && event.button == 0 && navigationPress != null) {
            val pressed = requireNotNull(navigationPress)
            navigationPress = null
            val button = if (pressed.direction < 0) plan.previous else plan.next
            val current = result as? QueryResult.Ready
            if (pressed.state.width == live.width && pressed.state.height == live.height && pressed.state.variantId == live.variantId &&
                pressed.state.settings.revision == live.settings.revision && pressed.query == draft && current != null &&
                current.runtimeGeneration == pressed.runtimeGeneration && lastQueryTick == live.clientTick && queries.isCurrent(current) &&
                button?.contains(ModulePointer(event.x, event.y)) == true) {
                turnPage(pressed.direction, live)
            }
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerPressed) {
            val pointer = ModulePointer(event.x, event.y)
            if (event.button == 0) {
                val direction = when {
                    plan.previous?.contains(pointer) == true -> -1
                    plan.next?.contains(pointer) == true -> 1
                    else -> 0
                }
                if (direction != 0) {
                    val ready = result as? QueryResult.Ready
                    val enabled = ready != null && lastQueryTick == live.clientTick && queries.isCurrent(ready) &&
                        if (direction < 0) page > 0 else page < pageCount(live) - 1
                    navigationPress = if (enabled) NavigationPress(direction, live, draft, requireNotNull(ready).runtimeGeneration) else null
                    return ModuleInputReply(consumed = true, capturePointer = enabled)
                }
            }
            if (plan.search.contains(pointer)) {
                if (event.button == 0) {
                    caret = caretAt(event.x)
                    if (event.modifiers and GLFW.GLFW_MOD_SHIFT == 0) anchor = caret
                    selecting = true
                    return ModuleInputReply(consumed = true, focus = ModuleFocusRequest.TEXT, capturePointer = true)
                }
                return ModuleInputReply(consumed = true)
            }
            if (textFocused || live.focus == ModuleFocus.TEXT) return ModuleInputReply(consumed = true, focus = ModuleFocusRequest.CLEAR)
            return nativeAction(ModulePointer(event.x, event.y), live, { queries.actionForMouse(event) }, { queries.bookmarkForMouse(event) })
        }
        if (event is ModuleInput.PointerDragged && event.button == 0 && selecting && textFocused) {
            caret = caretAt(event.x)
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.PointerReleased && event.button == 0 && selecting) {
            selecting = false
            return ModuleInputReply(consumed = true)
        }
        if (event is ModuleInput.Scrolled) {
            val ready = result as? QueryResult.Ready ?: return ModuleInputReply()
            if (!queries.isCurrent(ready) || !plan.catalogue.contains(ModulePointer(event.x, event.y)) || !event.scrollY.isFinite()) return ModuleInputReply()
            turnPage(if (event.scrollY < 0) 1 else if (event.scrollY > 0) -1 else 0, live)
            return ModuleInputReply(consumed = true)
        }
        if (!textFocused && live.focus != ModuleFocus.TEXT && event is ModuleInput.KeyPressed) {
            return nativeKey(event, live)
        }
        if (!textFocused || live.focus != ModuleFocus.TEXT) return ModuleInputReply()
        return when (event) {
            is ModuleInput.CharacterTyped -> {
                if (!event.character.isISOControl()) replaceSelection(event.character.toString())
                ModuleInputReply(consumed = true)
            }
            is ModuleInput.KeyPressed -> editKey(event)
            is ModuleInput.KeyReleased -> ModuleInputReply(consumed = true)
            else -> ModuleInputReply()
        }
    }

    private fun editKey(input: ModuleInput.KeyPressed): ModuleInputReply {
        val control = input.modifiers and (GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_SUPER) != 0
        val shift = input.modifiers and GLFW.GLFW_MOD_SHIFT != 0
        fun move(position: Int) { caret = position; if (!shift) anchor = caret }
        when {
            input.keyCode == GLFW.GLFW_KEY_ENTER || input.keyCode == GLFW.GLFW_KEY_KP_ENTER -> {
                selecting = false
                // Ask the host to relinquish ownership first. Its ordinary focus-loss callback
                // commits exactly once; submitting/invalidating here would retire inputWindow
                // and cause the real dispatcher to reject this CLEAR reply.
                return ModuleInputReply(consumed = true, focus = ModuleFocusRequest.CLEAR)
            }
            input.keyCode == GLFW.GLFW_KEY_ESCAPE -> {
                selecting = false
                // JEI withdraws focus without undoing text/caret/selection. Ordinary host blur
                // still owns this module's raw-query persistence policy.
                return ModuleInputReply(consumed = true, focus = ModuleFocusRequest.CLEAR)
            }
            control && input.keyCode == GLFW.GLFW_KEY_A -> { anchor = 0; caret = draft.length }
            control && input.keyCode == GLFW.GLFW_KEY_C -> if (caret != anchor) text.clipboard(draft.substring(minOf(caret, anchor), maxOf(caret, anchor)))
            control && input.keyCode == GLFW.GLFW_KEY_X -> if (caret != anchor) {
                text.clipboard(draft.substring(minOf(caret, anchor), maxOf(caret, anchor)))
                replaceSelection("")
            }
            control && input.keyCode == GLFW.GLFW_KEY_V -> replaceSelection(text.clipboard())
            input.keyCode == GLFW.GLFW_KEY_HOME -> move(0)
            input.keyCode == GLFW.GLFW_KEY_END -> move(draft.length)
            input.keyCode == GLFW.GLFW_KEY_LEFT -> move(if (!shift && caret != anchor) minOf(caret, anchor) else previous(caret, control))
            input.keyCode == GLFW.GLFW_KEY_RIGHT -> move(if (!shift && caret != anchor) maxOf(caret, anchor) else next(caret, control))
            input.keyCode == GLFW.GLFW_KEY_BACKSPACE -> {
                if (caret == anchor) anchor = previous(caret, control)
                replaceSelection("")
            }
            input.keyCode == GLFW.GLFW_KEY_DELETE -> {
                if (caret == anchor) anchor = next(caret, control)
                replaceSelection("")
            }
        }
        // Text ownership prevents query bindings and inventory shortcuts from leaking through.
        return ModuleInputReply(consumed = true)
    }

    private fun previous(from: Int, word: Boolean): Int {
        var p = from
        if (!word) return if (p > 0) Character.offsetByCodePoints(draft, p, -1) else 0
        while (p > 0 && draft[p - 1].isWhitespace()) p = Character.offsetByCodePoints(draft, p, -1)
        while (p > 0 && !draft[p - 1].isWhitespace()) p = Character.offsetByCodePoints(draft, p, -1)
        return p
    }

    private fun next(from: Int, word: Boolean): Int {
        var p = from
        if (!word) return if (p < draft.length) Character.offsetByCodePoints(draft, p, 1) else draft.length
        while (p < draft.length && !draft[p].isWhitespace()) p = Character.offsetByCodePoints(draft, p, 1)
        while (p < draft.length && draft[p].isWhitespace()) p = Character.offsetByCodePoints(draft, p, 1)
        return p
    }

    private fun replaceSelection(insert: String, notifyHost: Boolean = true) {
        if (insert.any { it.isISOControl() }) { rejectDraft("Query contains control characters"); return }
        val start = minOf(caret, anchor)
        val end = maxOf(caret, anchor)
        val replacement = draft.substring(0, start) + insert + draft.substring(end)
        if (replacement.length > CompatModuleDefinitions.jeiQuery.maxLength) {
            rejectDraft("Query exceeds ${CompatModuleDefinitions.jeiQuery.maxLength} UTF-16 units (input rejected, not truncated)")
            return
        }
        if (replacement != draft) {
            draft = replacement; discardResult(); page = 0; contentError = null
            if (notifyHost) changed() else frameSerial++
        }
        caret = start + insert.length
        anchor = caret
    }

    private fun rejectDraft(message: String) { saveError = message; changed() }

    private fun clearSearch(): ModuleInputReply {
        val focused = context.snapshot()?.focus == ModuleFocus.TEXT
        val changedText = draft.isNotEmpty()
        caret = 0
        anchor = draft.length
        // Typed data and delayed tooltips are revoked locally immediately. When focus is new,
        // defer only the host notification until FocusChanged confirms its accepted TEXT reply.
        replaceSelection("", notifyHost = focused)
        invalidateOnTextFocus = !focused && changedText
        textStart = 0
        selecting = false
        navigationPress = null
        textFocused = focused
        return ModuleInputReply(consumed = true, focus = ModuleFocusRequest.TEXT)
    }

    private fun caretAt(x: Double): Int {
        val left = context.snapshot()?.let(::layout)?.search?.x ?: return caret
        var p = 0
        while (p < draft.length) {
            val end = Character.offsetByCodePoints(draft, p, 1)
            if (p < textStart) { p = end; continue }
            if (x - left - 2 < (text.width(draft.substring(textStart, p)) + text.width(draft.substring(textStart, end))) / 2.0) return p
            p = end
        }
        return draft.length
    }

    private fun layout(state: ModuleClientSnapshot): JeiBrowserLayout? =
        JeiBrowserLayout.calculate(state.variantId, state.width, state.height, nativeWidth, nativeHeight)

    private fun turnPage(direction: Int, state: ModuleClientSnapshot) {
        val previous = page
        page = (page.toLong() + direction).coerceIn(0, (pageCount(state) - 1).toLong()).toInt()
        if (page != previous) changed()
    }

    private fun nativeKey(input: ModuleInput.KeyPressed, state: ModuleClientSnapshot): ModuleInputReply {
        val pointer = input.pointer ?: return ModuleInputReply()
        return nativeAction(pointer, state, { queries.actionForInput(input) }, { queries.bookmarkForInput(input) })
    }

    private fun nativeAction(pointer: ModulePointer, state: ModuleClientSnapshot, match: () -> EntryCallResult<NativeQueryAction?>,
                             bookmarkMatch: () -> EntryCallResult<Boolean>): ModuleInputReply {
        val serial = frameSerial
        if (contentError != null) return ModuleInputReply()
        val ready = result as? QueryResult.Ready ?: return ModuleInputReply()
        if (lastQueryTick != state.clientTick || !queries.isCurrent(ready)) return ModuleInputReply()
        val index = ingredientAt(ready, state, pointer) ?: return ModuleInputReply()
        if (result !== ready || !queries.isCurrent(ready)) return ModuleInputReply()
        val matched = match() as? EntryCallResult.Completed<NativeQueryAction?> ?: return ModuleInputReply()
        val action = matched.value
        val bookmark = action == null && (bookmarkMatch() as? EntryCallResult.Completed)?.value == true
        if (action == null && !bookmark) return ModuleInputReply()

        // A helper may synchronously invalidate content or the host. Never open using geometry,
        // settings or query data that changed while the current event was being resolved.
        val live = context.snapshot() ?: return ModuleInputReply(consumed = true)
        if (!queries.isCurrent(ready) || closed || serial != frameSerial || textFocused || live.focus == ModuleFocus.TEXT || live.mode != LayoutMode.USE ||
            live.width != state.width || live.height != state.height || live.variantId != state.variantId || live.clientTick != state.clientTick ||
            live.contentRevision != state.contentRevision || live.settings.revision != state.settings.revision ||
            result !== ready) return ModuleInputReply(consumed = true)

        if (bookmark) {
            when (val call = queries.toggleBookmark(ready, index)) {
                is EntryCallResult.Completed -> changed()
                // The target reports helper faults. A failed bookmark mutation does not invalidate
                // independent query/navigation capability; consume this input without blocking it.
                is EntryCallResult.Failed -> changed()
                EntryCallResult.Stale -> discardResult()
            }
            return ModuleInputReply(consumed = true)
        }
        val pageAction = action ?: return ModuleInputReply()
        openingPage = true
        val page = try { context.openNativePage(Runnable {
            // The host owns input authorization/transition. This callback is synchronous, and
            // the query helper independently validates the current typed snapshot before show.
            if (!closed && result === ready && queries.isCurrent(ready)) {
                when (queries.open(ready, index, pageAction)) {
                    is EntryCallResult.Completed -> Unit
                    else -> if (result === ready) discardResult()
                }
            }
        }) } finally { openingPage = false }
        if ((page == PageOpenResult.Opened || page == PageOpenResult.Failed) && result === ready) discardResult()
        return ModuleInputReply(consumed = true)
    }

    /** Local current-event geometry only; no render hover or partially clipped cells. */
    private fun ingredientAt(ready: QueryResult.Ready, state: ModuleClientSnapshot, pointer: ModulePointer): Int? {
        return cells(ready, state).firstOrNull { contains(it, pointer) }?.index
    }

    /** Tick-only metadata pass: one helper call per native type in this query snapshot. */
    private fun measureNativeTypes(ready: QueryResult.Ready) {
        var width = 0
        var height = 0
        for ((index, ingredient) in ready.entries.withIndex()) {
            val type = ingredient.type
            if (nativeSizes.containsKey(type)) continue
            if (closed || result !== ready || !queries.isCurrent(ready)) { discardResult(); return }
            val size = when (val call = queries.dimensions(ready, index)) {
                is EntryCallResult.Completed -> call.value
                is EntryCallResult.Failed -> { block(ready, "Renderer dimensions failed: ${call.detail}"); return }
                EntryCallResult.Stale -> { discardResult(); return }
            }
            if (closed || result !== ready || !queries.isCurrent(ready)) { discardResult(); return }
            if (size.width <= 0 || size.height <= 0) {
                block(ready, "Invalid native renderer dimensions ${size.width}x${size.height}; change query or rebind runtime.")
                return
            }
            nativeSizes[type] = size
            width = maxOf(width, size.width)
            height = maxOf(height, size.height)
        }
        if (closed || result !== ready || !queries.isCurrent(ready)) { discardResult(); return }
        nativeWidth = if (width == 0) DEFAULT_ICON_SIZE else width
        nativeHeight = if (height == 0) DEFAULT_ICON_SIZE else height
        dimensionsFor = ready
    }

    /** Layout only: rendering, paging and input all read the same tick-measured native sizes. */
    private fun cells(ready: QueryResult.Ready, state: ModuleClientSnapshot): List<JeiBrowserCell> {
        val capacity = capacity(state)
        if (dimensionsFor !== ready || capacity == 0 || contentError != null || saveError != null) return emptyList()
        clampPage(state)
        val plan = layout(state) ?: return emptyList()
        val columns = plan.columns
        val start = page.toLong() * capacity
        val end = minOf(ready.entries.size.toLong(), start + capacity)
        val cells = ArrayList<JeiBrowserCell>()
        for (value in start until end) {
            val index = value.toInt()
            val size = nativeSizes[ready.entries[index].type] ?: return emptyList()
            val offset = value - start
            val x = plan.catalogue.x.toLong() + offset % columns * plan.cellWidth + 1
            val y = plan.catalogue.y.toLong() + offset / columns * plan.cellHeight + 1
            if (x + size.width > plan.catalogue.right.toLong() || y + size.height > plan.catalogue.bottom.toLong()) return emptyList()
            cells += JeiBrowserCell(index, x.toInt(), y.toInt(), size.width, size.height)
        }
        return cells.toList()
    }

    private fun contains(cell: JeiBrowserCell, pointer: ModulePointer): Boolean = pointer.x.isFinite() && pointer.y.isFinite() &&
        pointer.x >= cell.x && pointer.x < cell.x + cell.width && pointer.y >= cell.y && pointer.y < cell.y + cell.height

    private fun block(ready: QueryResult.Ready, message: String) {
        contentError = message.take(800)
        failedGeneration = ready.runtimeGeneration
        discardResult()
        changed()
    }

    private fun discardResult() {
        result = null
        dimensionsFor = null
        nativeSizes.clear()
        nativeWidth = DEFAULT_ICON_SIZE
        nativeHeight = DEFAULT_ICON_SIZE
    }

    private fun changed() {
        frameSerial++
        ownInvalidation = true
        try { context.invalidateContent() } finally { ownInvalidation = false }
    }

    override fun invalidated(reason: ModuleInvalidation) {
        frameSerial++
        selecting = false
        navigationPress = null
        clearPress = null
        invalidateOnTextFocus = false
        if (reason == ModuleInvalidation.RETIRED) { close(); return }
        // The host cancels capture/focus before executing an authorized page callback. Revoke
        // delayed tooltips, but keep this one synchronous stamped argument until the callback.
        // A resize reflows cached native geometry; the old hover/capture is still revoked above.
        if (!ownInvalidation && reason != ModuleInvalidation.GEOMETRY_CHANGED &&
            !(openingPage && reason == ModuleInvalidation.INPUT_CANCELLED)) discardResult()
        if (reason == ModuleInvalidation.INPUT_CANCELLED || reason == ModuleInvalidation.MODE_CHANGED) textFocused = false
    }

    private fun capacity(state: ModuleClientSnapshot): Int {
        if (dimensionsFor == null || dimensionsFor !== result) return 0
        // A positive Int.MAX_VALUE native size is legal metadata, not an overflow or a 16px
        // substitute. Long spacing/area arithmetic naturally yields zero capacity if it cannot fit.
        return layout(state)?.capacity ?: 0
    }

    private fun clampPage(state: ModuleClientSnapshot) {
        page = page.coerceIn(0, pageCount(state) - 1)
    }

    private fun pageCount(state: ModuleClientSnapshot): Int {
        val count = (result as? QueryResult.Ready)?.entries?.size ?: 0
        val capacity = capacity(state)
        return if (capacity == 0) 1 else ((count.toLong() + capacity - 1) / capacity).coerceAtLeast(1).toInt()
    }

    private fun readSettings(snapshot: ModuleSettingsSnapshot) {
        if (committed?.revision == snapshot.revision) return
        // A replaced/imported settings revision is authoritative, not an invitation for a stale
        // draft to overwrite it. Own successful commits update this revision synchronously.
        committed = snapshot
        draft = snapshot.settings[CompatModuleDefinitions.jeiQuery]
        page = 0
        caret = draft.length
        anchor = caret
        textStart = 0
        saveError = null
        contentError = null
        discardResult()
    }

    private fun commitDraft() {
        val previous = committed ?: return
        if (draft == previous.settings[CompatModuleDefinitions.jeiQuery]) {
            if (saveError != null) { saveError = null; changed() }
            return
        }
        when (val submitted = context.settings.submit(
            previous.revision,
            CompatModuleDefinitions.jeiBrowser.settings.version,
            mapOf(CompatModuleDefinitions.jeiQuery.id to draft),
        )) {
            is SettingsCommitResult.Applied -> { committed = submitted.snapshot; saveError = null }
            is SettingsCommitResult.Unchanged -> { committed = submitted.snapshot; saveError = null }
            // The real schema/query port enforce the bound; never truncate a rejected draft
            // or pretend that an unsuccessful settings save published a committed value.
            is SettingsCommitResult.Rejected -> saveError = submitted.error.reason.name
        }
        changed()
    }

    override fun close() {
        closed = true
        frameSerial++
        selecting = false
        navigationPress = null
        clearPress = null
        invalidateOnTextFocus = false
        lastRuntimeGeneration = null
        discardResult()
        committed = null
        draft = ""
        textFocused = false
        lastQueryTick = null
    }

    companion object {
        private const val ICON_SPACING = 2
        private const val DEFAULT_ICON_SIZE = 16

        /**
         * Preparation only: the client entry owns registration and separate dynamic availability.
         * Creating this factory/module does not query or progress a native runtime probe.
         */
        @JvmStatic
        @JvmOverloads
        fun factory(
            queries: JeiBrowserQueries = RuntimeJeiBrowserQueries,
            text: JeiBrowserText = NativeJeiBrowserText,
            clearBindings: JeiClearBindingReader = PublicJeiClearBindingReader(),
            onOsx: () -> Boolean = { net.minecraft.client.Minecraft.ON_OSX },
        ): ClientModuleFactory = ClientModuleFactory { context -> JeiBrowserModule(context, queries, text, clearBindings, onOsx) }
    }
}
