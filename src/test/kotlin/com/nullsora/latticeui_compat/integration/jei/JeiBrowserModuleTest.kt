package com.nullsora.latticeui_compat.integration.jei

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.ModuleSettingsPort
import com.nullsora.latticeui.api.ModuleSettingsSnapshot
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.api.SettingsError
import com.nullsora.latticeui.api.SettingsFailure
import com.nullsora.latticeui.api.client.ClientModule
import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleClientSnapshot
import com.nullsora.latticeui.api.client.ModuleFocus
import com.nullsora.latticeui.api.client.ModuleFocusChange
import com.nullsora.latticeui.api.client.ModuleFocusRequest
import com.nullsora.latticeui.api.client.ModuleInput
import com.nullsora.latticeui.api.client.ModulePointer
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.PageOpenResult
import com.nullsora.latticeui.api.commands.HostCommandPort
import com.nullsora.latticeui.layout.LayoutKind
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.layout.LayoutScope
import com.nullsora.latticeui.layout.LayoutStore
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import mezz.jei.api.ingredients.IIngredientType
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.common.ingredients.TypedIngredient
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Public provider input/tick + real layout settings seam, not a JEI engine/renderer test. */
class JeiBrowserModuleTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `two browser instances commit original queries on enter and ordinary focus loss`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.jeiBrowser)
        }.freeze()
        val store = LayoutStore(directory.resolve("layouts"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val type = requireNotNull(registry.find("latticeui_compat:jei_browser"))
        val firstId = requireNotNull(layout.addModule(type)).instanceId
        val secondId = requireNotNull(layout.addModule(type)).instanceId
        layout.setMode(LayoutMode.USE)
        val firstContext = ProviderHost(firstId, requireNotNull(store.settingsPort(layout, firstId)))
        val secondContext = ProviderHost(secondId, requireNotNull(store.settingsPort(layout, secondId)))
        val queries = EmptyDirectory()
        val factory = JeiBrowserModule.factory(queries)
        val first: ClientModule = factory.create(firstContext)
        val second: ClientModule = factory.create(secondContext)
        try {
            firstContext.tick(first, 10)
            secondContext.tick(second, 10)
            val requestsBeforeTyping = queries.requests.size
            val firstRaw = "  @Minecraft 苹果 | #forge:ingots  "
            val secondRaw = "#c:ingots -\"Raw Dust\" "

            firstContext.focus(first, ModuleFocus.TEXT)
            firstRaw.forEach { first.input(ModuleInput.CharacterTyped(it, 0)) }
            assertEquals(listOf("", ""), listOf(firstContext.committedQuery(), secondContext.committedQuery()), "Drafts must not be saved per character")
            assertEquals(requestsBeforeTyping, queries.requests.size, "Input must defer directory work to tick")

            firstContext.tick(first, 11)
            secondContext.tick(second, 11)
            first.input(ModuleInput.KeyPressed(257, 0, 0)) // GLFW Enter key code, no native GLFW call.
            assertEquals(firstRaw, firstContext.committedQuery(), "Enter must commit the first instance's original text")
            assertEquals("", secondContext.committedQuery(), "Enter in the first instance must not write another instance's settings")

            // Real hosts have one text owner: transfer it only after the first Enter commit.
            firstContext.focus(first, ModuleFocus.NONE)
            secondContext.focus(second, ModuleFocus.TEXT)
            val requestsBeforeSecondDraft = queries.requests.size
            secondRaw.forEach { second.input(ModuleInput.CharacterTyped(it, 0)) }
            assertEquals("", secondContext.committedQuery(), "The second draft must remain uncommitted until ordinary focus loss")
            assertEquals(requestsBeforeSecondDraft, queries.requests.size, "The second input owner also defers directory work to tick")
            firstContext.tick(first, 12)
            secondContext.tick(second, 12)

            secondContext.focus(second, ModuleFocus.NONE)
            assertEquals(listOf(firstRaw, secondRaw), listOf(firstContext.committedQuery(), secondContext.committedQuery()), "Ordinary focus loss commits only the losing instance")
            assertEquals(listOf(firstRaw, secondRaw), queries.requests.filter { it.tick == 12L }.map { it.rawText }, "Each instance's final draft is queried in the shared client tick")
        } finally {
            first.close()
            second.close()
            layout.close()
        }
    }

    @Test
    fun `native query keys use the current event pointer and host page scope but never text focus`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.jeiBrowser)
        }.freeze()
        val store = LayoutStore(directory.resolve("native-input-layouts"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("native-input-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val type = requireNotNull(registry.find("latticeui_compat:jei_browser"))
        val instanceId = requireNotNull(layout.addModule(type)).instanceId
        layout.setMode(LayoutMode.USE)
        var insidePageOpen = false
        var pageOpenRequests = 0
        val host = ProviderHost(instanceId, requireNotNull(store.settingsPort(layout, instanceId))) { open ->
            pageOpenRequests++
            insidePageOpen = true
            try {
                open.run()
            } finally {
                insidePageOpen = false
            }
            // No real Screen changes in this fixture. Keep the host valid for the next input;
            // an actual Opened transition would retire this context and require a new host.
            PageOpenResult.NotOpened
        }
        val queries = NativeInputDirectory { insidePageOpen }
        val module: ClientModule = JeiBrowserModule.factory(queries).create(host)
        try {
            host.tick(module, 21)
            // No render/hover call precedes either key. These are inside the first two fully
            // visible 16px ingredients in the catalogue row below the search strip.
            val key = ModuleInput.KeyPressed(75, 77, 5, ModulePointer(12.0, 32.0))
            val firstReply = module.input(key)
            host.tick(module, 22)
            val secondReply = module.input(key.copy(pointer = ModulePointer(30.0, 32.0)))
            assertEquals(
                listOf("first" to NativeQueryAction.USES, "second" to NativeQueryAction.USES),
                queries.opened,
                "The current key-event pointer must select the ingredient without a cached render hover",
            )
            assertEquals(2, pageOpenRequests, "Every native action must run inside the host's page-open capability")
            assertEquals(listOf(Triple(75, 77, 5), Triple(75, 77, 5)), queries.matchedInputs, "The dynamic matcher receives original key, scan code and modifiers")
            assertTrue(firstReply.consumed && secondReply.consumed)

            host.focus(module, ModuleFocus.TEXT)
            module.input(key.copy(pointer = ModulePointer(30.0, 32.0)))
            assertEquals(2, pageOpenRequests, "A search text owner must not open native pages for query keys")
            assertEquals(2, queries.matchedInputs.size, "Text input must not reach native action matching")
        } finally {
            module.close()
            layout.close()
        }
    }

    @Test
    fun `pages are instance local clamp on resize and restart when the raw query changes`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("pages"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("page-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val type = requireNotNull(registry.find("latticeui_compat:jei_browser"))
        val a = requireNotNull(layout.addModule(type)).instanceId
        val b = requireNotNull(layout.addModule(type)).instanceId
        layout.setMode(LayoutMode.USE)
        var opening = false
        val open: (Runnable) -> PageOpenResult = { action ->
            opening = true
            try { action.run() } finally { opening = false }
            PageOpenResult.NotOpened
        }
        val firstHost = ProviderHost(a, requireNotNull(store.settingsPort(layout, a)), open).apply { resize(72, 72) }
        val secondHost = ProviderHost(b, requireNotNull(store.settingsPort(layout, b)), open).apply { resize(72, 72) }
        val queries = NativeInputDirectory(count = 50) { opening }
        val first = JeiBrowserModule.factory(queries, TextFixture()).create(firstHost) as JeiBrowserModule
        val second = JeiBrowserModule.factory(queries, TextFixture()).create(secondHost)
        val key = ModuleInput.KeyPressed(75, 77, 5, ModulePointer(12.0, 32.0))
        fun nextPage() { first.input(ModuleInput.Scrolled(12.0, 32.0, 0.0, -1.0, 0)) }
        try {
            firstHost.tick(first, 30)
            secondHost.tick(second, 30)
            nextPage()
            first.input(key)
            second.input(key)
            assertEquals(listOf("entry6", "entry0"), queries.opened.map { it.first }, "Only the first instance changes page")
            repeat(7) { nextPage() }
            firstHost.resize(162, 144)
            firstHost.tick(first, 31)
            first.input(key)
            assertEquals("entry48", queries.opened.last().first, "Resize clamps page eight to the new final page")
            firstHost.focus(first, ModuleFocus.TEXT)
            first.input(ModuleInput.CharacterTyped('X', 0))
            firstHost.tick(first, 32)
            firstHost.focus(first, ModuleFocus.NONE)
            first.input(key)
            assertEquals("entry0", queries.opened.last().first, "A new raw query starts on page zero")
            firstHost.focus(first, ModuleFocus.TEXT)
            nextPage()
            assertEquals(1, first.view().page, "Catalogue scrolling remains usable while the search field owns text")
            assertTrue(first.view().textFocused)
            firstHost.focus(first, ModuleFocus.NONE)
            firstHost.resize(10, 30)
            firstHost.tick(first, 33)
            val before = queries.opened.size
            first.input(key)
            assertEquals(before, queries.opened.size, "Zero complete cells have no actionable ingredient")
        } finally {
            first.close()
            second.close()
            layout.close()
        }
    }

    @Test
    fun `search clicks focus editing replaces selections and failed save keeps the raw draft visible`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("editing"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("editing-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        val actual = requireNotNull(store.settingsPort(layout, id))
        var fail = true
        val settings = object : ModuleSettingsPort {
            override fun snapshot(): ModuleSettingsSnapshot? = actual.snapshot()
            override fun submit(expectedRevision: Long, schemaVersion: Int, values: Map<String, *>): SettingsCommitResult =
                if (fail) SettingsCommitResult.Rejected(SettingsError(SettingsFailure.SAVE_FAILED)) else actual.submit(expectedRevision, schemaVersion, values)
        }
        val host = ProviderHost(id, settings)
        val queries = EmptyDirectory()
        val text = object : JeiBrowserText {
            var copied = ""
            override fun width(text: String) = text.length * 6
            override fun clipboard() = copied
            override fun clipboard(text: String) { copied = text }
        }
        val module = JeiBrowserModule.factory(queries, text).create(host) as JeiBrowserModule
        try {
            host.tick(module, 40)
            assertEquals(ModuleFocusRequest.TEXT, module.input(ModuleInput.PointerPressed(8.0, 10.0, 0, 0)).focus)
            host.focus(module, ModuleFocus.TEXT)
            "  Ab苹果  ".forEach { module.input(ModuleInput.CharacterTyped(it, 0)) }
            module.input(ModuleInput.KeyPressed(65, 0, 2)) // Ctrl+A
            module.input(ModuleInput.CharacterTyped('X', 0))
            module.input(ModuleInput.KeyPressed(268, 0, 1)) // Shift+Home
            module.input(ModuleInput.CharacterTyped('Z', 0))
            module.input(ModuleInput.KeyPressed(67, 0, 2)) // Copy selected/empty selection must be harmless.
            module.input(ModuleInput.CharacterTyped(' ', 0))
            host.tick(module, 41)
            assertEquals("Z ", queries.requests.last().rawText)
            module.input(ModuleInput.KeyPressed(257, 0, 0))
            assertEquals("", host.committedQuery())
            assertEquals("Z ", module.view().query)
            assertTrue(module.view().saveError?.contains("SAVE_FAILED") == true, "Failed persistence must be visible, not silently declared saved")
            fail = false
            module.input(ModuleInput.KeyPressed(257, 0, 0))
            assertEquals("Z ", host.committedQuery())
            assertEquals(null, module.view().saveError)
            fail = true
            module.input(ModuleInput.CharacterTyped('Y', 0))
            module.input(ModuleInput.KeyPressed(257, 0, 0))
            module.input(ModuleInput.KeyPressed(256, 0, 0)) // Explicitly cancel the rejected draft.
            assertEquals("Z ", module.view().query)
            assertEquals(null, module.view().saveError, "Reverting to the saved value must not leave a permanent failed-save state")
        } finally { module.close(); layout.close() }
    }

    @Test
    fun `typed drawing and delayed tooltip share geometry without querying and invalidation revokes the callback`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("drawing"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("drawing-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        val host = ProviderHost(id, requireNotNull(store.settingsPort(layout, id)))
        val queries = NativeInputDirectory { false }
        val module = JeiBrowserModule.factory(queries).create(host) as JeiBrowserModule
        val painted = mutableListOf<JeiBrowserCell>()
        val tooltips = mutableListOf<Triple<Int, Int, Int>>()
        val delayed = mutableListOf<(JeiBrowserTooltipSurface) -> Unit>()
        val surface = object : JeiBrowserSurface {
            override val state get() = host.snapshot()
            override val pointer = ModulePointer(30.0, 32.0)
            override val screenMouseX = 530
            override val screenMouseY = 732
            override fun chrome(view: JeiBrowserView) = Unit
            override fun ingredient(result: QueryResult.Ready, cell: JeiBrowserCell): EntryCallResult<Unit> {
                painted += cell
                return EntryCallResult.Completed(Unit)
            }
            override fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit): Boolean { delayed += draw; return true }
        }
        val tooltipSurface = JeiBrowserTooltipSurface { _, index, x, y -> tooltips += Triple(index, x, y); EntryCallResult.Completed(Unit) }
        try {
            host.tick(module, 50)
            val queriesBefore = queries.queryCount
            module.draw(surface)
            assertEquals(listOf(0, 1), painted.map { it.index }, "The typed entries must actually be drawn at native size")
            assertTrue(painted.all { it.width == 16 && it.height == 16 })
            assertEquals(queriesBefore, queries.queryCount, "Drawing must not query the engine")
            delayed.removeAt(0)(tooltipSurface)
            assertEquals(listOf(Triple(1, 530, 732)), tooltips, "Tooltip uses the same second icon and screen coordinates, not translated local coordinates")
            module.draw(surface)
            host.tick(module, 51)
            delayed.removeAt(0)(tooltipSurface)
            assertEquals(1, tooltips.size, "A query refresh still revokes the preceding frame's typed tooltip without invalidating the search control")
            module.draw(surface)
            module.invalidated(ModuleInvalidation.INPUT_CANCELLED)
            delayed.removeAt(0)(tooltipSurface)
            assertEquals(1, tooltips.size, "Invalidation must revoke a delayed old typed target")
        } finally { module.close(); layout.close() }
    }

    @Test
    fun `mouse rebindings use current typed targets inside page scope while text edit and stale data block actions`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("mouse"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("mouse-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        var opening = false
        lateinit var module: ClientModule
        val host = ProviderHost(id, requireNotNull(store.settingsPort(layout, id))) { action ->
            module.invalidated(ModuleInvalidation.INPUT_CANCELLED) // Real host cancels old capture before the synchronous callback.
            opening = true
            try { action.run() } finally { opening = false }
            PageOpenResult.NotOpened
        }
        val queries = NativeInputDirectory { opening }
        module = JeiBrowserModule.factory(queries).create(host)
        val click = ModuleInput.PointerPressed(30.0, 32.0, 4, 2) // Controlled binding: Ctrl + mouse 5, not hard-coded left/right.
        try {
            host.tick(module, 60)
            module.input(click)
            assertEquals(listOf("second" to NativeQueryAction.RECIPES), queries.opened, "A currently rebound mouse query must use the same typed icon")
            host.focus(module, ModuleFocus.TEXT)
            module.input(click)
            assertEquals(1, queries.mouseInputs.size, "Text focus must not reach mouse query matching")
            host.focus(module, ModuleFocus.NONE)
            queries.valid = false
            module.input(click)
            assertEquals(1, queries.opened.size, "An expired stamp must not call the native page helper")
            queries.valid = true
            module.input(ModuleInput.KeyPressed(75, 77, 5, null))
            assertEquals(1, queries.opened.size, "No current pointer means no keyboard ingredient target")
            host.mode = LayoutMode.EDIT
            module.input(click)
            assertEquals(1, queries.opened.size)
            host.mode = LayoutMode.USE
            module.invalidated(ModuleInvalidation.CONTENT_CHANGED)
            module.input(click)
            assertEquals(1, queries.opened.size, "Changed content cannot reuse the previous typed target before tick")
        } finally { module.close(); layout.close() }
    }

    @Test
    fun `legal native sized ingredients draw unscaled and share paging hit geometry with a clear no fit hint`() {
        // UI behaviour fixture only: the values are typed, but this is not a registered non-item
        // type, an actual JEI renderer/filter/key binding, or evidence about native GL behaviour.
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("native-size"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("native-size-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        var opening = false
        val host = ProviderHost(id, requireNotNull(store.settingsPort(layout, id))) { action ->
            opening = true
            try { action.run() } finally { opening = false }
            PageOpenResult.NotOpened
        }.apply { resize(90, 90) }
        val queries = NativeInputDirectory(count = 20) { opening }.apply {
            nativeWidth = 32
            nativeHeight = 24
        }
        val module = JeiBrowserModule.factory(queries, TextFixture()).create(host) as JeiBrowserModule
        val painted = mutableListOf<JeiBrowserCell>()
        val surface = object : JeiBrowserSurface {
            override val state get() = host.snapshot()
            override val pointer: ModulePointer? = null
            override val screenMouseX = 0
            override val screenMouseY = 0
            override fun chrome(view: JeiBrowserView) = Unit
            override fun ingredient(result: QueryResult.Ready, cell: JeiBrowserCell): EntryCallResult<Unit> {
                painted += cell
                return EntryCallResult.Completed(Unit)
            }
            override fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit) = false
        }
        try {
            host.tick(module, 120)
            val queriesAfterTick = queries.queryCount
            module.draw(surface)
            assertEquals(
                List(4) { 32 to 24 }, painted.map { it.width to it.height },
                "A legal 32x24 native renderer must draw unscaled in four complete cells, not be disabled at 16x16",
            )
            assertTrue(painted.all { it.x >= 0 && it.y >= 24 && it.x + it.width <= 90 && it.y + it.height <= 90 })
            assertEquals(1, queries.dimensionCalls, "All entries have one fixed native type; measure its dimensions once, not per ingredient/frame")
            val second = painted[1]
            val pointer = ModulePointer(second.x + second.width / 2.0, second.y + second.height / 2.0)
            val key = ModuleInput.KeyPressed(75, 77, 5, pointer)
            module.input(key)
            assertEquals(listOf("entry1" to NativeQueryAction.USES), queries.opened, "The hit target must be the same second native-sized icon that was drawn")
            painted.clear()
            module.draw(surface)
            assertEquals(1, queries.dimensionCalls, "A second frame and input must reuse the native-type dimensions")

            module.input(ModuleInput.Scrolled(pointer.x, pointer.y, 0.0, -1.0, 0))
            painted.clear()
            module.draw(surface)
            assertEquals(listOf(4, 5, 6, 7), painted.map { it.index }, "Paging capacity must use native-sized cells rather than the previous 18px grid")
            val nextSecond = painted[1]
            module.input(key.copy(pointer = ModulePointer(nextSecond.x + nextSecond.width / 2.0, nextSecond.y + nextSecond.height / 2.0)))
            assertEquals("entry5", queries.opened.last().first)
            assertEquals(queriesAfterTick, queries.queryCount, "Drawing, hit testing and paging must not query the engine")
            assertEquals(1, queries.dimensionCalls)

            host.resize(36, 72) // Effective viewport cannot fit even one full native-width icon.
            module.invalidated(ModuleInvalidation.GEOMETRY_CHANGED)
            painted.clear()
            module.draw(surface) // Reflow the cached native plan before any new query tick.
            assertTrue(painted.isEmpty())
            assertTrue(module.view().notice?.contains("32x24") == true)
            assertEquals(queriesAfterTick, queries.queryCount, "A resize must not requery the index")
            assertEquals(1, queries.dimensionCalls, "A resize must not remeasure native types")
            host.tick(module, 121)
            painted.clear()
            module.draw(surface)
            assertTrue(painted.isEmpty())
            val hint = module.view().notice.orEmpty()
            assertTrue(hint.contains("32") && hint.contains("24"), "The size hint must explain the native 32x24 requirement")
            val matchesBefore = queries.matchedInputs.size
            module.input(key.copy(pointer = ModulePointer(12.0, 32.0)))
            assertEquals(2, queries.opened.size, "A partial or absent cell must not leave an old native-sized target actionable")
            assertEquals(matchesBefore, queries.matchedInputs.size)

            queries.nativeWidth = Int.MAX_VALUE
            queries.nativeHeight = Int.MAX_VALUE
            host.tick(module, 122)
            val huge = module.view()
            assertTrue(huge.cells.isEmpty())
            assertTrue(huge.notice?.startsWith("${Int.MAX_VALUE}x${Int.MAX_VALUE} native") == true, "Oversized positive metadata is zero capacity, not overflow or a renderer fault")
        } finally { module.close(); layout.close() }
    }

    @Test
    fun `invalid native dimensions and drawing faults report reasons and revoke host content without stretching`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("renderer-errors"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("renderer-error-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        val host = ProviderHost(id, requireNotNull(store.settingsPort(layout, id)))
        val queries = NativeInputDirectory { false }.apply { nativeWidth = 0 }
        val module = JeiBrowserModule.factory(queries, object : JeiBrowserText {
            override fun width(text: String) = text.length * 6
            override fun clipboard() = ""
            override fun clipboard(text: String) = Unit
        }).create(host) as JeiBrowserModule
        try {
            val before = host.snapshot().contentRevision
            host.tick(module, 70)
            val invalid = module.view()
            assertTrue(invalid.notice?.contains("0x16") == true)
            assertTrue(invalid.cells.isEmpty(), "Invalid dimensions cannot produce drawable or hittable cells")
            assertTrue(host.snapshot().contentRevision > before, "A disabled renderer must revoke host-owned old content/capture")
            module.input(ModuleInput.KeyPressed(75, 77, 5, ModulePointer(12.0, 32.0)))
            assertTrue(queries.opened.isEmpty())
            queries.nativeWidth = 16
            host.focus(module, ModuleFocus.TEXT)
            module.input(ModuleInput.CharacterTyped('X', 0))
            host.tick(module, 71)
            host.focus(module, ModuleFocus.NONE)
            assertEquals(2, module.view().cells.size, "An explicit new query can recover this instance, without retrying a failed bridge")
            val priorFault = host.snapshot().contentRevision
            module.draw(object : JeiBrowserSurface {
                override val state get() = host.snapshot()
                override val pointer: ModulePointer? = null
                override val screenMouseX = 0
                override val screenMouseY = 0
                override fun chrome(view: JeiBrowserView) = Unit
                override fun ingredient(result: QueryResult.Ready, cell: JeiBrowserCell): EntryCallResult<Unit> = EntryCallResult.Failed("controlled renderer fault")
                override fun tooltip(draw: (JeiBrowserTooltipSurface) -> Unit) = false
            })
            assertTrue(module.view().notice?.contains("controlled renderer fault") == true)
            assertTrue(host.snapshot().contentRevision > priorFault)
            assertTrue(module.view().cells.isEmpty())
        } finally { module.close(); layout.close() }
    }

    @Test
    fun `search drag survives ordinary query ticks but release and lifecycle invalidation revoke it`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(directory.resolve("drag"), registry = registry)
        val layout = store.open(LayoutScope.singleplayer(directory.resolve("drag-world")), LayoutKind.BACKPACK)
        layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
        val id = requireNotNull(layout.addModule(requireNotNull(registry.find("latticeui_compat:jei_browser")))).instanceId
        layout.setMode(LayoutMode.USE)
        var opening = false
        val host = ProviderHost(id, requireNotNull(store.settingsPort(layout, id))) { action ->
            opening = true
            try { action.run() } finally { opening = false }
            PageOpenResult.NotOpened
        }
        val queries = NativeInputDirectory(count = 100) { opening }
        val module = JeiBrowserModule.factory(queries, TextFixture()).create(host) as JeiBrowserModule
        var captured = false
        var notifications = 0
        host.onContentInvalidated = {
            notifications++
            captured = false // Host-owned capture is retired before the provider notification.
            module.invalidated(ModuleInvalidation.CONTENT_CHANGED)
        }
        fun press() {
            val reply = module.input(ModuleInput.PointerPressed(6.0, 10.0, 0, 0))
            assertTrue(reply.capturePointer)
            captured = true
        }
        fun drag(x: Double) = module.input(ModuleInput.PointerDragged(x, 10.0, 0, x - 6.0, 0.0, 0))
        fun release(x: Double) {
            assertTrue(module.input(ModuleInput.PointerReleased(x, 10.0, 0, 0)).consumed)
            captured = false
        }
        try {
            host.tick(module, 80)
            host.focus(module, ModuleFocus.TEXT)
            "abcdef".forEach { module.input(ModuleInput.CharacterTyped(it, 0)) }
            host.tick(module, 81)
            assertTrue(notifications > 0, "This host fixture must actually deliver invalidateContent callbacks")
            press()
            val priorRefresh = notifications
            host.tick(module, 82)
            assertTrue(captured, "An ordinary query tick must not retire the search field's active drag capture")
            assertEquals(priorRefresh, notifications, "Refreshing the query stamp alone must not invalidate unrelated search controls")
            assertTrue(drag(24.0).consumed)
            assertEquals(0, module.view().anchor)
            assertEquals(3, module.view().caret)
            release(24.0)
            assertTrue(!drag(36.0).consumed, "Release ends the drag even while text focus remains")
            assertEquals(3, module.view().caret)

            // A mouse press that requests initial text focus must also survive that focus gain.
            host.focus(module, ModuleFocus.NONE)
            press()
            host.focus(module, ModuleFocus.TEXT)
            host.tick(module, 83)
            assertTrue(captured)
            assertTrue(drag(36.0).consumed)
            assertEquals(5, module.view().caret)
            release(36.0)

            press()
            module.input(ModuleInput.Scrolled(12.0, 32.0, 0.0, -1.0, 0))
            assertTrue(!captured, "A real page change still retires the old content/capture")
            assertTrue(!drag(24.0).consumed)
            assertEquals(1, module.view().page)
            host.focus(module, ModuleFocus.NONE)
            module.input(ModuleInput.KeyPressed(75, 77, 5, ModulePointer(12.0, 32.0)))
            assertEquals(listOf("entry48" to NativeQueryAction.USES), queries.opened, "Page changes must target the new page, not the old typed index")

            host.focus(module, ModuleFocus.TEXT)
            press()
            host.invalidateContent() // External content changes still invalidate the old target.
            assertTrue(!captured)
            assertTrue(!drag(24.0).consumed)
            host.focus(module, ModuleFocus.NONE)
            module.input(ModuleInput.KeyPressed(75, 77, 5, ModulePointer(12.0, 32.0)))
            assertEquals(1, queries.opened.size, "External content invalidation must not leave the previous typed result actionable")

            host.focus(module, ModuleFocus.TEXT)
            host.tick(module, 84)
            press()
            queries.generation = 2 // Lifecycle fixture only, not a real JEI runtime replacement.
            host.tick(module, 85)
            assertTrue(!captured, "An actual runtime-generation change must still cancel old capture")
            assertTrue(!drag(24.0).consumed)

            host.tick(module, 86)
            press()
            queries.available = false
            host.tick(module, 87)
            assertTrue(!captured, "Losing the runtime must still retire old capture")
            assertTrue(!drag(24.0).consumed)
            queries.available = true
            queries.generation = 3

            var token = 88L
            for (reason in listOf(ModuleInvalidation.GEOMETRY_CHANGED, ModuleInvalidation.MODE_CHANGED, ModuleInvalidation.INPUT_CANCELLED, ModuleInvalidation.RETIRED)) {
                host.focus(module, ModuleFocus.TEXT)
                host.tick(module, token++)
                press()
                if (reason == ModuleInvalidation.MODE_CHANGED) host.mode = LayoutMode.EDIT
                captured = false
                module.invalidated(reason)
                host.mode = LayoutMode.USE
                assertTrue(!drag(24.0).consumed, "$reason must still end selection; a later drag is not a new press")
            }
        } finally {
            host.onContentInvalidated = null
            module.close()
            layout.close()
        }
    }

    /** External host fixture uses real settings ports; no core private API or graphics context. */
    private class TextFixture : JeiBrowserText {
        private var copied = ""
        override fun width(text: String) = text.length * 6
        override fun clipboard() = copied
        override fun clipboard(text: String) { copied = text }
    }

    private class ProviderHost(
        override val instanceId: String,
        override val settings: ModuleSettingsPort,
        private val nativeOpen: (Runnable) -> PageOpenResult = { error("Search editing must not open a native page") },
    ) : ModuleClientContext {
        override val typeId = "latticeui_compat:jei_browser"
        override val kind = LayoutKind.BACKPACK
        override val generation = 1L
        override val commands: HostCommandPort get() = error("Search editing must not use inventory commands")
        private var currentFocus = ModuleFocus.NONE
        private var clientTick = 0L
        private var contentRevision = 0L
        private var width = 162
        private var height = 144
        var mode = LayoutMode.USE
        var onContentInvalidated: (() -> Unit)? = null

        fun resize(width: Int, height: Int) { this.width = width; this.height = height }

        override fun snapshot(): ModuleClientSnapshot = ModuleClientSnapshot(
            width = width,
            height = height,
            mode = mode,
            settings = requireNotNull(settings.snapshot()),
            contentRevision = contentRevision,
            focus = currentFocus,
            clientTick = clientTick,
        )

        override fun invalidateContent(): Boolean {
            contentRevision++
            onContentInvalidated?.invoke()
            return true
        }

        override fun openNativePage(open: Runnable): PageOpenResult = nativeOpen(open)

        fun tick(module: ClientModule, token: Long) {
            clientTick = token
            module.tick(snapshot())
        }

        fun focus(module: ClientModule, next: ModuleFocus) {
            currentFocus = next
            module.input(ModuleInput.FocusChanged(next, ModuleFocusChange.ORDINARY))
        }

        fun committedQuery(): String = requireNotNull(settings.snapshot()).settings[CompatModuleDefinitions.jeiQuery]
    }

    /**
     * Scheduling fixture only: always an empty materialized typed directory, no invented parser,
     * native-probe report, ingredient/renderer implementation, or Minecraft singleton access.
     * It provides no evidence about the actual JEI engine or registered non-item ingredients.
     */
    private class EmptyDirectory : JeiBrowserQueries {
        data class Request(val tick: Long, val rawText: String)
        val requests = mutableListOf<Request>()
        private var tick = 0L

        override fun advanceTick(clientTick: Long) {
            tick = clientTick
        }

        override fun query(rawText: String): QueryResult {
            requests += Request(tick, rawText)
            return QueryResult.Ready(QueryStamp(1, tick))
        }

        override fun isCurrent(result: QueryResult.Ready): Boolean = result.stamp == QueryStamp(1, tick)
    }

    /**
     * UI-routing fixture only. Uses the fixed JEI typed value implementation with an unregistered
     * string type, not a native ingredient manager/filter/renderer or an actual key binding.
     * Its dimensions, matching and page scope are controlled observations, not JEI evidence.
     */
    private class NativeInputDirectory(count: Int = 2, private val insidePageOpen: () -> Boolean) : JeiBrowserQueries {
        private val type = IIngredientType<String> { String::class.java }
        private val entries: List<ITypedIngredient<*>> = if (count == 2) listOf(
            TypedIngredient.createUnvalidated(type, "first"), TypedIngredient.createUnvalidated(type, "second"),
        ) else List(count) { TypedIngredient.createUnvalidated(type, "entry$it") }
        val opened = mutableListOf<Pair<String, NativeQueryAction>>()
        val matchedInputs = mutableListOf<Triple<Int, Int, Int>>()
        val mouseInputs = mutableListOf<Pair<Int, Int>>()
        private var tick = 0L
        var queryCount = 0
        var valid = true
        var nativeWidth = 16
        var nativeHeight = 16
        var dimensionCalls = 0
        var generation = 1L
        var available = true

        override fun advanceTick(clientTick: Long) {
            tick = clientTick
        }

        override fun query(rawText: String): QueryResult {
            queryCount++
            if (!available) return QueryResult.Unavailable(QueryBridgeState.NoRuntime)
            return QueryResult.Ready.fromMaterialized(QueryStamp(generation, tick), entries)
        }

        override fun isCurrent(result: QueryResult.Ready): Boolean = available && valid && result.stamp == QueryStamp(generation, tick)

        override fun dimensions(result: QueryResult.Ready, index: Int): EntryCallResult<IngredientDimensions> {
            dimensionCalls++
            return if (isCurrent(result) && index in result.entries.indices) EntryCallResult.Completed(IngredientDimensions(nativeWidth, nativeHeight)) else EntryCallResult.Stale
        }

        override fun actionForInput(input: ModuleInput.KeyPressed): EntryCallResult<NativeQueryAction?> {
            val original = Triple(input.keyCode, input.scanCode, input.modifiers)
            matchedInputs += original
            return EntryCallResult.Completed(if (original == Triple(75, 77, 5)) NativeQueryAction.USES else null)
        }

        override fun actionForMouse(input: ModuleInput.PointerPressed): EntryCallResult<NativeQueryAction?> {
            mouseInputs += input.button to input.modifiers
            return EntryCallResult.Completed(if (input.button == 4 && input.modifiers == 2) NativeQueryAction.RECIPES else null)
        }

        override fun open(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> {
            assertTrue(insidePageOpen(), "The native helper must be called inside context.openNativePage")
            if (!isCurrent(result) || index !in result.entries.indices) return EntryCallResult.Stale
            opened += result.entries[index].ingredient.toString() to action
            return EntryCallResult.Completed(Unit)
        }
    }
}
