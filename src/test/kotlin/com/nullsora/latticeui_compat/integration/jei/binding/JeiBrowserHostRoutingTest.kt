package com.nullsora.latticeui_compat.integration.jei.binding
import com.nullsora.latticeui.client.extensions.settings.settingsPort
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui.client.storage.layout.LayoutStore

import com.nullsora.latticeui_compat.integration.jei.target.*

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.*
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.layout.*
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import mezz.jei.api.ingredients.IIngredientType
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.common.ingredients.TypedIngredient
import net.neoforged.neoforge.client.settings.KeyModifier
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/** Both LayoutKinds traverse the shared production HostContent -> Runtime -> dispatch/reply chain.
 * No native Screen, actual JEI engine, GLFW or graphics are run by these tests.
 */
class JeiBrowserHostRoutingTest {
    @TempDir lateinit var directory: Path

    @TestFactory
    fun `a pinned window blocks only the covered part of a JEI button and its catalogue`() = LayoutKind.entries.map { kind ->
        DynamicTest.dynamicTest(kind.name) {
            Harness(directory.resolve("overlap-${kind.fileId}"), kind, variant = "roomy_top", count = 100).use { h ->
                val layout = h.session
                val front = requireNotNull(layout.addModule(h.definitions.types.single())).instanceId
                assertTrue(layout.restoreModuleAt(h.id, 180.0, 180.0))
                val back = requireNotNull(layout.visibleModuleView(h.id)?.contentBounds)
                assertTrue(layout.restoreModuleAt(front, back.right - 9, back.top))
                assertTrue(layout.setWindowPinned(front, true))
                assertTrue(layout.activateWindow(h.id))
                h.tick()
                val plan = requireNotNull(h.browser.view().layout)
                val next = requireNotNull(plan.next)
                val exposed = next.x + 2.0
                val covered = next.right - 2.0
                val y = next.center().y
                for (focused in listOf(false, true)) {
                    if (focused) {
                        val search = plan.search.center()
                        assertTrue(h.press(search.x, search.y, 0))
                        assertTrue(h.release(search.x, search.y, 0))
                        assertEquals(ModuleFocus.TEXT, h.snapshot().focus)
                    }
                    assertTrue(h.press(exposed, y, 0))
                    assertEquals(1, h.browser.view().navigationPressed)
                    assertTrue(h.release(covered, y, 0))
                    assertNull(h.browser.view().navigationPressed, "A cancelled capture must release the pressed artwork")
                    assertEquals(0, h.browser.view().page)
                    assertTrue(h.browser.view().cells.isNotEmpty(), "Cancellation must not discard the current query")
                }
                assertTrue(h.press(exposed, y, 0))
                assertTrue(h.release(exposed, y, 0))
                assertEquals(1, h.browser.view().page)

                val old = h.context
                val previous = h.queries.latest
                assertTrue(layout.restoreModuleAt(front, back.left, back.top))
                assertTrue(layout.activateWindow(h.id))
                h.tick()
                assertSame(old, h.context)
                assertNotSame(previous, h.queries.latest, "Full occlusion does not stop per-tick JEI queries")
                val cell = h.browser.view().cells.first()
                val x = cell.x + 4.0
                val row = cell.y + 4.0
                val events = h.events.size
                assertTrue(h.host.scroll(back.left + x, back.top + row, 1.0))
                assertTrue(h.key(75, 5, x, row))
                assertEquals(events, h.events.size)
                assertEquals(1, h.browser.view().page)
                assertTrue(h.queries.opened.isEmpty())
                assertEquals(h.id, layout.activeWindowId)
                assertTrue(layout.minimizeModule(front))
                h.tick()
                assertTrue(h.key(75, 5, x, row))
                assertEquals(listOf(requireNotNull(h.queries.latest).stamp), h.queries.opened)
            }
        }
    }

    @TestFactory
    fun `minimize preserves draft and page without retaining focus or materialized query`() = LayoutKind.entries.map { kind ->
        DynamicTest.dynamicTest(kind.name) {
            Harness(directory.resolve("minimize-${kind.fileId}"), kind, count = 100).use { h ->
                h.tick()
                h.clickSearch()
                assertTrue(h.host.character('x'))
                h.tick()
                val bounds = requireNotNull(h.session.visibleModuleView(h.id)?.contentBounds)
                assertTrue(h.host.scroll(bounds.left + 10, bounds.top + 32, -1.0))
                assertEquals(1, h.browser.view().page)
                val old = h.context
                val materialized = h.queries.latest
                assertTrue(h.session.minimizeModule(h.id))
                h.tick(); h.tick()
                assertNull(old.snapshot())
                assertSame(materialized, h.queries.latest)
                assertTrue(h.session.restoreModule(h.id))
                h.queries.available = false
                h.tick()
                assertTrue(h.browser.view().cells.isEmpty())
                h.queries.available = true
                h.tick()
                assertNotSame(materialized, h.queries.latest)
                assertEquals("x", h.browser.view().query)
                assertEquals(1, h.browser.view().page)
                assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                assertEquals("", h.savedQuery())
                assertFalse(h.host.character('y'))
            }
        }
    }

    @TestFactory
    fun `real host accepts search focus replies and failed Enter is attempted only once`() = LayoutKind.entries.flatMap { kind ->
        listOf("enter", "failed-enter", "mouse-clear", "keyboard-clear").map { action -> DynamicTest.dynamicTest("${kind.name} $action") {
            Harness(directory.resolve("${kind.fileId}-$action"), kind, if (action.endsWith("clear")) "saved query" else "").use { h ->
                h.tick()
                if (action.endsWith("clear")) {
                    assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                    if (action == "mouse-clear") {
                        assertTrue(h.press(10.0, 10.0, 1))
                        assertTrue(h.release(10.0, 10.0, 1))
                    } else {
                        h.binding = JeiClearBinding(InputConstants.Type.KEYSYM.getOrCreate(75), KeyModifier.CONTROL)
                        h.key(75, 2)
                    }
                    assertEquals("", h.browser.view().query)
                    assertEquals(ModuleFocus.TEXT, h.snapshot().focus, "Observe the actual accepted runtime focus, not reply.focus")
                    h.tick()
                    assertEquals(ModuleFocus.TEXT, h.snapshot().focus)
                    assertTrue(h.host.character('x'))
                    assertEquals("x", h.browser.view().query)
                } else {
                    h.clickSearch()
                    " raw query ".forEach { assertTrue(h.host.character(it)) }
                    h.failSaves = action == "failed-enter"
                    h.key(257)
                    assertEquals(ModuleFocus.NONE, h.snapshot().focus, "Enter must relinquish the production runtime's text owner")
                    assertEquals(1, h.attempts)
                    h.tick()
                    assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                    h.host.controlsOwner()
                    h.press(200.0, 200.0, 0); h.release(200.0, 200.0, 0)
                    assertEquals(1, h.attempts, "Ordinary outside blur after a tick must not retry a failed Enter")
                    if (h.failSaves) {
                        assertEquals("", h.savedQuery())
                        assertNotNull(h.browser.view().saveError)
                        assertEquals(" raw query ", h.browser.view().query)
                    } else assertEquals(" raw query ", h.savedQuery())
                }
            }
        } }
    }

    @TestFactory
    fun `real host navigation survives ordinary rematerialization but cancels semantic changes`() = LayoutKind.entries.flatMap { kind ->
        listOf("roomy_top", "roomy_bottom").map { variant -> DynamicTest.dynamicTest("${kind.name} $variant navigation") {
            Harness(directory.resolve("nav-${kind.fileId}-$variant"), kind, variant = variant, count = 100).use { h ->
                h.tick()
                val next = requireNotNull(h.browser.view().layout?.next).center()
                val previous = requireNotNull(h.browser.view().layout?.previous).center()
                val pressedResult = h.queries.latest
                assertTrue(h.press(next.x, next.y, 0))
                h.tick(); h.tick()
                assertNotSame(pressedResult, h.queries.latest, "Each normal query tick really rematerializes a different typed result")
                assertTrue(h.release(next.x, next.y, 0))
                assertEquals(1, h.browser.view().page, "A normal two-tick click must turn the current UI page")
                val cell = h.browser.view().cells.first()
                val current = h.queries.latest
                h.key(75, 5, cell.x + 4.0, cell.y + 4.0)
                assertEquals(listOf(current!!.stamp), h.queries.opened, "Only the new current typed snapshot can reach the recipe helper")
                h.press(previous.x, previous.y, 0); h.tick(); h.release(previous.x, previous.y, 0)
                assertEquals(0, h.browser.view().page, "Previous also survives a one-tick click")
            }
            for (cancel in listOf("drag-out", "disabled", "resize", "variant", "runtime-lost", "runtime-replaced", "query")) {
                Harness(directory.resolve("nav-${kind.fileId}-$variant-$cancel"), kind, variant = variant, count = 100).use { h ->
                    h.tick()
                    if (cancel == "query") {
                        val search = requireNotNull(h.browser.view().layout).search.center()
                        h.press(search.x, search.y, 0); h.release(search.x, search.y, 0)
                    }
                    val button = (if (cancel == "disabled") h.browser.view().layout?.previous else h.browser.view().layout?.next)!!.center()
                    h.press(button.x, button.y, 0)
                    when (cancel) {
                        "resize" -> h.session.resize(1200, 800)
                        "variant" -> {
                            h.session.setMode(LayoutMode.EDIT)
                            assertTrue(h.session.setVariant(h.id, if (variant == "roomy_top") "roomy_bottom" else "roomy_top"))
                            h.session.setMode(LayoutMode.USE)
                        }
                        "runtime-lost" -> { h.queries.available = false; h.tick() }
                        "runtime-replaced" -> { h.queries.generation++; h.tick() }
                        "query" -> { h.host.character('X'); h.tick() }
                    }
                    assertTrue(h.release(if (cancel == "drag-out") 80.0 else button.x, button.y, 0))
                    assertEquals(0, h.browser.view().page, "$cancel must still cancel the old navigation gesture")
                    assertTrue(h.queries.opened.isEmpty())
                }
            }
        } }
    }

    @TestFactory
    fun `higher owner cancellation cannot join an old clear press to a later unrelated release`() = LayoutKind.entries.flatMap { kind ->
        listOf("controls", "management").map { owner -> DynamicTest.dynamicTest("${kind.name} $owner cancels clear") {
            Harness(directory.resolve("cancel-${kind.fileId}-$owner"), kind, "preserve this query").use { h ->
                h.tick()
                assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                assertTrue(h.press(10.0, 10.0, 1))
                val beforeCancel = h.events.toList()
                val notifications = h.invalidations.toList()
                if (owner == "controls") h.host.controlsOwner() else h.host.managementOwner()
                assertTrue(h.release(200.0, 200.0, 1), "The production host must consume its retired release on the higher owner")
                assertEquals(beforeCancel, h.events, "An unfocused capture gets neither a fake release nor a focus-loss notification")
                assertEquals(notifications, h.invalidations, "Ordinary owner cancellation does not invent geometry/content invalidation")
                assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                assertEquals("preserve this query", h.browser.view().query)

                h.host.moduleOwner()
                h.tick(); h.tick()
                assertTrue(h.press(50.0, 50.0, 1)) // Empty catalogue, not search and not an ingredient.
                assertTrue(h.release(10.0, 10.0, 1))
                assertEquals("preserve this query", h.browser.view().query, "A new blank-catalogue press must not revive the cancelled search gesture")
                assertEquals(ModuleFocus.NONE, h.snapshot().focus)
                assertTrue(h.queries.opened.isEmpty())

                assertTrue(h.press(10.0, 10.0, 1))
                h.tick(); h.tick() // A genuine new search capture must survive ordinary query ticks.
                assertTrue(h.release(10.0, 10.0, 1))
                assertEquals("", h.browser.view().query)
                assertEquals(ModuleFocus.TEXT, h.snapshot().focus)
            }
        } }
    }

    private fun JeiBrowserRect.center() = ModulePointer(x + width / 2.0, y + height / 2.0)

    private class Harness(root: Path, val kind: LayoutKind, initial: String = "", variant: String = "compact_top", count: Int = 0) : AutoCloseable {
        val definitions = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val store = LayoutStore(root.resolve("layouts"), registry = definitions)
        val session = store.open(LayoutEnvironment.singleplayer(root.resolve("world")), kind)
        val id: String
        lateinit var context: ModuleClientContext
        lateinit var browser: JeiBrowserModule
        val events = mutableListOf<ModuleInput>()
        val invalidations = mutableListOf<ModuleInvalidation>()
        var failSaves = false
        var attempts = 0
        var binding: JeiClearBinding? = JeiClearBinding(InputConstants.Type.MOUSE.getOrCreate(1), KeyModifier.NONE)
        val queries = Directory(count)
        val host: RealClientHost
        private var tick = 0L
        init {
            session.resize(1400, 900); session.setMode(LayoutMode.EDIT)
            id = requireNotNull(session.addModule(definitions.types.single())).instanceId
            if (variant != "compact_top") assertTrue(session.setVariant(id, variant))
            assertTrue(store.saveEdit(session))
            session.setMode(LayoutMode.USE)
            if (initial.isNotEmpty()) assertTrue(requireNotNull(store.settingsPort(session, id)).submit(0, 1, mapOf("query" to initial)) is SettingsCommitResult.Applied)
            val clients = ClientModuleRegistry.Builder(definitions).apply {
                register(CompatModuleDefinitions.jeiBrowser.id, ClientModuleFactory { supplied ->
                    // The front instance deliberately handles nothing, even on its blank pixels.
                    if (supplied.instanceId != id) return@ClientModuleFactory object : ClientModule {
                        override fun render(frame: ModuleRenderFrame) = Unit
                    }
                    context = supplied
                    // External settings seam supplies deterministic failure; snapshot, invalidation,
                    // focus, input window and native-page authorization remain the real Entry's.
                    val observed = object : ModuleClientContext by supplied {
                        override val settings = object : ModuleSettingsPort {
                            override fun snapshot() = supplied.settings.snapshot()
                            override fun submit(expectedRevision: Long, schemaVersion: Int, values: Map<String, *>): SettingsCommitResult {
                                attempts++
                                return if (failSaves) SettingsCommitResult.Rejected(SettingsError(SettingsFailure.SAVE_FAILED))
                                else supplied.settings.submit(expectedRevision, schemaVersion, values)
                            }
                        }
                    }
                    browser = JeiBrowserModule.factory(queries, object : JeiBrowserText {
                        override fun width(text: String) = text.length * 6
                        override fun clipboard() = ""
                        override fun clipboard(text: String) = Unit
                    }, JeiClearBindingReader { binding }) { false }.create(observed) as JeiBrowserModule
                    object : ClientModule by browser {
                        override fun input(event: ModuleInput): ModuleInputReply { events += event; return browser.input(event) }
                        override fun invalidated(reason: ModuleInvalidation) { invalidations += reason; browser.invalidated(reason) }
                    }
                })
            }.freeze()
            host = RealClientHost(session, kind, definitions, clients, store)
        }
        fun snapshot() = requireNotNull(context.snapshot())
        private fun bounds() = requireNotNull(session.visibleModuleViews.single { it.instanceId == id }.displayBounds)
        fun tick() { host.tick(++tick) }
        fun press(x: Double, y: Double, button: Int) = host.press(bounds().left + x, bounds().top + y, button)
        fun release(x: Double, y: Double, button: Int) = host.release(bounds().left + x, bounds().top + y, button)
        fun key(code: Int, mods: Int = 0, x: Double = 10.0, y: Double = 10.0): Boolean {
            val consumed = host.key(code, 0, mods, bounds().left + x, bounds().top + y)
            host.keyRelease(code, 0, mods)
            return consumed
        }
        fun clickSearch() { assertTrue(press(10.0, 10.0, 0)); assertTrue(release(10.0, 10.0, 0)); assertEquals(ModuleFocus.TEXT, snapshot().focus) }
        fun savedQuery() = requireNotNull(context.settings.snapshot()).settings[CompatModuleDefinitions.jeiQuery]
        override fun close() { host.close(); session.close() }
    }

    /** Controlled typed materialization on every tick, never evidence about actual JEI indexing/GL. */
    private class Directory(count: Int) : JeiBrowserQueries {
        private val type = IIngredientType<String> { String::class.java }
        private val entries: List<ITypedIngredient<*>> = List(count) { TypedIngredient.createUnvalidated(type, "entry$it") }
        private var tick = 0L
        var generation = 1L
        var available = true
        var latest: QueryResult.Ready? = null
        val opened = mutableListOf<QueryStamp>()
        override fun advanceTick(clientTick: Long) { tick = clientTick }
        override fun query(rawText: String): QueryResult = if (!available) QueryResult.Unavailable(QueryBridgeState.NoRuntime)
            else QueryResult.Ready.fromMaterialized(QueryStamp(generation, tick), entries).also { latest = it }
        override fun isCurrent(result: QueryResult.Ready) = available && result.stamp == QueryStamp(generation, tick)
        override fun dimensions(result: QueryResult.Ready, index: Int): EntryCallResult<IngredientDimensions> =
            if (isCurrent(result)) EntryCallResult.Completed(IngredientDimensions(16, 16)) else EntryCallResult.Stale
        override fun actionForInput(input: ModuleInput.KeyPressed): EntryCallResult<NativeQueryAction?> =
            EntryCallResult.Completed(if (input.keyCode == 75 && input.modifiers == 5) NativeQueryAction.RECIPES else null)
        override fun open(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> {
            assertSame(latest, result)
            assertTrue(isCurrent(result))
            opened += result.stamp
            return EntryCallResult.Completed(Unit)
        }
    }
}
