package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.*
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.layout.*
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.jei.target.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import mezz.jei.api.runtime.IJeiKeyMappings
import mezz.jei.api.runtime.IJeiKeyMapping
import java.lang.reflect.Proxy
import net.minecraft.network.chat.Component

/** Production layout, host routing, module and fixed JEI data Adapter; only SDK/graphics edges are headless. */
class JeiBookmarksHostRoutingTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `minimizing a bookmark view retains only its page and refresh clamps to the new list`() {
        Harness(directory.resolve("minimize"), LayoutKind.SHARED_OVERLAY).use { h ->
            h.native.config().front = false
            repeat(27) { h.native.runtime().bookmarkManager.add(JeiBookmarksNativeFixture.newMaterial(h.native.runtime(), "material$it")) }
            h.tick()
            assertTrue(h.scroll(10.0, 30.0, -1.0))
            assertEquals(1, h.module.view().page)
            val previous = h.module
            val reads = h.bookmarkReads
            assertTrue(h.session.minimizeModule(h.id))
            h.tick(); h.tick()
            assertEquals(reads, h.bookmarkReads)
            assertTrue(h.session.restoreModule(h.id))
            h.tick()
            assertNotSame(previous, h.module)
            assertEquals(1, h.module.view().page)
            assertTrue(h.session.minimizeModule(h.id))
            h.tick()
            h.native.list().setFromConfigFile(emptyList())
            assertTrue(h.session.restoreModule(h.id))
            h.tick()
            assertEquals(0, h.module.view().page)
            assertTrue(h.module.view().cells.isEmpty())
        }
    }

    @TestFactory
    fun `rebound bookmark key removes the hovered exact recipe without opening a page`() = LayoutKind.entries.map { kind ->
        DynamicTest.dynamicTest(kind.name) {
            Harness(directory.resolve(kind.fileId), kind).use { h ->
                h.tick()
                h.native.keys().bookmark = 75
                h.key(66, 10.0, 30.0)
                assertEquals(2, h.native.list().elements.size)
                if (kind == LayoutKind.BACKPACK) {
                    // Exercise shared input reentrancy once, not once per independent layout.
                    val field = h.native.runtime().javaClass.declaredFields.single { it.type == IJeiKeyMappings::class.java }.apply { isAccessible = true }
                    val mappings = field.get(h.native.runtime()) as IJeiKeyMappings
                    val cancelled = Proxy.newProxyInstance(IJeiKeyMapping::class.java.classLoader, arrayOf(IJeiKeyMapping::class.java)) { _, method, args ->
                        h.host.geometryChanged()
                        method.invoke(mappings.showRecipe, *(args ?: emptyArray()))
                    } as IJeiKeyMapping
                    field.set(h.native.runtime(), object : IJeiKeyMappings by mappings { override fun getShowRecipe() = cancelled })
                    h.key(75, 10.0, 30.0)
                    assertEquals(2, h.native.list().elements.size, "A synchronous host cancellation must defeat the old matched action")
                    field.set(h.native.runtime(), mappings)
                    h.tick()
                }
                h.key(75, 10.0, 30.0)
                assertEquals(1, h.native.list().elements.size, "Actual module input must remove the recipe bookmark")
                assertTrue(h.native.list().elements.single().bookmark.orElseThrow() is mezz.jei.gui.bookmarks.IngredientBookmark<*>)
                assertEquals(listOf("changed", "saved"), h.native.events())
                assertEquals(0, h.pageScopes, "Removal must not request native-page navigation")
                assertTrue(h.native.pages().isEmpty())
            }
        }
    }

    @Test
    fun `held drag survives ticks and wheel paging then moves its opaque source before the new page anchor`() {
        Harness(directory.resolve("drag"), LayoutKind.SHARED_OVERLAY).use { h ->
            h.native.config().front = false
            repeat(26) { h.native.runtime().bookmarkManager.add(JeiBookmarksNativeFixture.newMaterial(h.native.runtime(), "material$it")) }
            val originals = h.native.list().elements.map { it.bookmark.orElseThrow() }
            h.native.events().clear(); h.native.saves().clear()
            h.tick()
            assertTrue(h.press(10.0, 30.0))
            assertTrue(h.drag(16.0, 30.0, 6.0, 0.0))
            h.tick(); h.tick()
            assertTrue(h.scroll(10.0, 30.0, -1.0))
            h.tick(); h.tick()
            assertTrue(h.release(10.0, 30.0))
            val moved = h.native.list().elements.map { it.bookmark.orElseThrow() }
            assertSame(originals[0], moved[24], "The recipe dragged from page one must precede the original page-two anchor")
            assertEquals(originals.drop(1).take(24), moved.take(24))
            assertEquals(originals.drop(25), moved.drop(25))
            assertEquals(listOf("changed", "saved"), h.native.events())
            assertEquals(0, h.pageScopes)
            assertTrue(h.native.pages().isEmpty())
        }
    }

    @TestFactory
    fun `query keys open the exact recipe in the real host page scope and win bookmark conflicts`() =
        listOf(LayoutKind.BACKPACK to 82, LayoutKind.SHARED_OVERLAY to 85).map { (kind, key) -> DynamicTest.dynamicTest("${kind.name} $key") {
            Harness(directory.resolve("page-${kind.fileId}-$key"), kind).use { h ->
                val original = h.native.list().elements.first().bookmark.orElseThrow() as mezz.jei.gui.bookmarks.RecipeBookmark<*, *>
                h.native.keys().bookmark = key
                h.tick(); h.key(key, 10.0, 30.0)
                assertEquals(1, h.pageScopes)
                val page = h.native.pages().single()
                assertSame(original.recipeCategory, page.category())
                assertSame(original.recipe, page.recipes().single())
                assertEquals(2, h.native.list().elements.size)
                assertTrue(h.native.saves().isEmpty())
                assertTrue(h.native.focuses().isEmpty(), "A recipe bookmark is not a search for its display ingredient")
            }
        } }

    @TestFactory
    fun `mouse bookmark binding clicks below threshold but threshold drag never activates the click`() =
        listOf(3.0, 4.0).map { distance -> DynamicTest.dynamicTest("threshold $distance") {
            Harness(directory.resolve("mouse-$distance"), LayoutKind.BACKPACK).use { h ->
                h.native.keys().bookmark = 0
                h.tick()
                h.native.keys().modifiersActive = false
                h.press(10.0, 30.0)
                h.native.keys().modifiersActive = true
                h.release(10.0, 30.0)
                assertEquals(2, h.native.list().elements.size, "Modifiers becoming active after an unmatched press must not authorize its release")
                h.native.keys().bookmark = 75
                h.press(10.0, 30.0)
                h.native.keys().bookmark = 0
                h.release(10.0, 30.0)
                assertEquals(2, h.native.list().elements.size, "Rebinding after an unmatched press must not authorize its release")
                assertTrue(h.native.events().isEmpty()); assertTrue(h.native.pages().isEmpty())
                h.press(10.0, 30.0)
                h.native.keys().bookmark = 75
                h.native.keys().modifiersActive = false
                h.drag(10.0 + distance, 30.0, distance, 0.0)
                h.release(if (distance < 4) 13.0 else 50.0, 30.0)
                assertEquals(if (distance < 4) 1 else 2, h.native.list().elements.size)
                assertTrue(h.native.list().elements.first().bookmark.orElseThrow() is mezz.jei.gui.bookmarks.IngredientBookmark<*>)
                assertEquals(listOf("changed", "saved"), h.native.events())
                assertEquals(0, h.pageScopes)
            }
        } }

    @TestFactory
    fun `stale snapshots geometry mode and higher ownership cancel captured reorder without stale mutations`() =
        listOf("native-change", "geometry", "mode", "higher-owner", "outside").map { cancel -> DynamicTest.dynamicTest(cancel) {
            Harness(directory.resolve("cancel-$cancel"), LayoutKind.SHARED_OVERLAY).use { h ->
                h.tick(); h.press(10.0, 30.0); h.drag(16.0, 30.0, 6.0, 0.0)
                when (cancel) {
                    "native-change" -> h.native.list().setFromConfigFile(h.native.list().elements.map { it.bookmark.orElseThrow() }.reversed())
                    "geometry" -> h.host.geometryChanged()
                    "mode" -> h.session.setMode(LayoutMode.EDIT)
                    "higher-owner" -> h.host.controlsOwner()
                }
                val expected = h.native.list().elements.map { it.bookmark.orElseThrow() }
                h.native.events().clear()
                if (cancel == "native-change") h.tick() // Replace the snapshot while the button is held.
                h.release(if (cancel == "outside") -20.0 else 50.0, 30.0)
                if (cancel == "native-change") assertFalse(h.key(70, -20.0, 30.0), "A retired pointer gesture must not keep keyboard focus")
                assertEquals(expected, h.native.list().elements.map { it.bookmark.orElseThrow() })
                assertTrue(h.native.events().isEmpty()); assertTrue(h.native.saves().isEmpty())
                assertEquals(0, h.pageScopes)
            }
        } }

    @Test
    fun `module drawing schedules native entries and geometry revokes its delayed tooltip`() {
        Harness(directory.resolve("drawing"), LayoutKind.BACKPACK).use { h ->
            h.tick()
            val graphics = JeiBookmarksNativeFixture.headlessGraphics()
            val delayed = mutableListOf<(JeiBookmarksTooltipSurface) -> Unit>()
            val editTitles = mutableListOf<Component>()
            var pageChrome = 0
            var retireDuringDraw = false
            val surface = object : JeiBookmarksSurface, JeiEditPlaceholderSurface {
                override val state get() = requireNotNull(h.context.snapshot())
                override val pointer = ModulePointer(10.0, 30.0)
                override val screenMouseX = 100
                override val screenMouseY = 200
                override fun chrome(view: JeiBookmarksView) { pageChrome++ }
                override fun editPlaceholder(title: Component) { editTitles += title }
                override fun entry(snapshot: BookmarkSnapshot, cell: JeiBookmarkCell) =
                    h.bookmarks.render(snapshot, cell.entry, graphics, cell.x, cell.y).also {
                        if (retireDuringDraw) assertTrue(h.session.minimizeModule(h.id))
                    }
                override fun tooltip(draw: (JeiBookmarksTooltipSurface) -> Unit): Boolean { delayed += draw; return true }
            }
            h.module.draw(surface)
            assertEquals(2, h.native.draws().size, "Both entries must reach native drawing through the module")
            var tooltips = 0
            val tooltip = JeiBookmarksTooltipSurface { snapshot, entry, x, y ->
                assertTrue(h.bookmarks.isCurrent(snapshot)); assertEquals(100, x); assertEquals(200, y)
                tooltips++; EntryCallResult.Completed(Unit)
            }
            repeat(2) { delayed.single()(tooltip) }
            assertEquals(1, tooltips)
            h.module.draw(surface)
            h.host.geometryChanged()
            delayed.last()(tooltip)
            assertEquals(1, tooltips, "A queued tooltip cannot survive a real host geometry boundary")
            val beforeEdit = listOf(pageChrome, h.native.draws().size, delayed.size, h.bookmarkReads)
            h.session.setMode(LayoutMode.EDIT)
            h.tick()
            assertEquals(LayoutMode.EDIT, surface.state.mode)
            assertFalse(surface.state.contentVisible)
            h.module.draw(surface)
            assertEquals(listOf(Component.translatable("screen.latticeui_compat.module.jei_bookmarks")), editTitles)
            assertEquals(beforeEdit, listOf(pageChrome, h.native.draws().size, delayed.size, h.bookmarkReads),
                "EDIT draws no page chrome, native bookmarks or tooltip and does not read bookmarks")
            h.session.setMode(LayoutMode.USE)
            h.tick()
            h.module.draw(surface)
            assertEquals(beforeEdit[0] + 1, pageChrome)
            assertEquals(beforeEdit[1] + 2, h.native.draws().size, "USE restores the native bookmarks")
            assertEquals(1, editTitles.size, "USE does not paint the edit placeholder")
            val beforeTitleEdit = listOf(pageChrome, h.native.draws().size, delayed.size)
            h.host.keepContentInEdit(true)
            h.session.setMode(LayoutMode.EDIT)
            h.release(10.0, 30.0) // Observes mode change without waiting for the next provider tick.
            assertEquals(LayoutMode.EDIT, surface.state.mode)
            assertTrue(surface.state.contentVisible)
            h.module.draw(surface)
            assertEquals(listOf(beforeTitleEdit[0] + 1, beforeTitleEdit[1] + 2, beforeTitleEdit[2]),
                listOf(pageChrome, h.native.draws().size, delayed.size),
                "title editing keeps the rendered bookmarks but never schedules a hover tooltip")
            assertEquals(1, editTitles.size, "title editing does not draw the protection-edit placeholder")
            assertFalse(h.press(10.0, 30.0))
            h.session.setMode(LayoutMode.USE)
            h.tick()
            h.module.draw(surface)
            val beforeRetire = h.native.draws().size
            val callbacks = delayed.size
            retireDuringDraw = true
            h.module.draw(surface)
            assertEquals(beforeRetire + 1, h.native.draws().size)
            assertEquals(callbacks, delayed.size)
            delayed.last()(tooltip)
            assertEquals(1, tooltips)
        }
    }

    @TestFactory
    fun `both page bar variants navigate on valid release and deleting the last page entry clamps the page`() =
        listOf(LayoutKind.BACKPACK to "pages_top", LayoutKind.SHARED_OVERLAY to "pages_bottom").map { (kind, variant) -> DynamicTest.dynamicTest(variant) {
            Harness(directory.resolve("paging-${kind.fileId}-$variant"), kind, variant).use { h ->
                h.native.config().front = false
                repeat(25) { h.native.runtime().bookmarkManager.add(JeiBookmarksNativeFixture.newMaterial(h.native.runtime(), "material$it")) }
                h.tick()
                assertEquals(2, h.module.view().pages)
                val next = requireNotNull(h.module.view().layout).next
                h.press(next.x + 8.0, next.y + 8.0); h.tick(); h.tick()
                assertEquals(1, h.module.view().navigationPressed)
                assertEquals(0, h.module.view().page)
                h.release(next.x + 8.0, next.y + 8.0)
                assertNull(h.module.view().navigationPressed)
                assertEquals(1, h.module.view().page)
                val current = h.module.view().cells.first()
                h.key(66, current.x + 2.0, current.y + 2.0)
                h.module.view() // The UI may draw between the mutation and the next tick.
                h.tick()
                assertEquals(1, h.module.view().page, "Removing a bookmark must not jump away from a page which still exists")
                val last = h.module.view().cells.single()
                h.key(66, last.x + 2.0, last.y + 2.0); h.tick()
                assertEquals(0, h.module.view().page); assertEquals(1, h.module.view().pages)
                assertEquals(25, h.module.view().cells.size)
                assertEquals(0, h.pageScopes)
                h.native.list().elements.first().bookmark.orElseThrow().isVisible = false
                h.tick()
                assertEquals(24, h.module.view().cells.size, "Hidden native entries must not become extra presentation cells")
                h.native.list().setFromConfigFile(emptyList()); h.tick()
                assertEquals(1, h.module.view().pages); assertTrue(h.module.view().cells.isEmpty())
                assertNotNull(h.module.view().notice)
            }
        } }

    private class Harness(root: Path, kind: LayoutKind, variant: String = "pages_top") : AutoCloseable {
        val native = JeiBookmarksNativeFixture.data()
        var bookmarkReads = 0
        private val nativeBookmarks = JeiBookmarks456(native.runtime(), 1)
        val bookmarks: JeiBookmarks = object : JeiBookmarks by nativeBookmarks {
            override fun read(): BookmarkRead { bookmarkReads++; return nativeBookmarks.read() }
        }
        val definitions = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBookmarks) }.freeze()
        val store = LayoutStore(root.resolve("layouts"), registry = definitions)
        val session = store.open(LayoutEnvironment.singleplayer(root.resolve("world")), kind)
        val id: String
        lateinit var module: JeiBookmarksModule
        lateinit var context: ModuleClientContext
        var pageScopes = 0
        val host: RealClientHost
        private var token = 0L
        init {
            session.resize(1400, 900); session.setMode(LayoutMode.EDIT)
            id = requireNotNull(session.addModule(definitions.types.single())).instanceId
            assertTrue(session.setVariant(id, variant) || variant == "pages_top")
            assertTrue(store.saveEdit(session))
            session.setMode(LayoutMode.USE)
            val clients = ClientModuleRegistry.Builder(definitions).apply {
                register(CompatModuleDefinitions.jeiBookmarks.id, ClientModuleFactory { supplied ->
                    context = supplied
                    val observed = object : ModuleClientContext by supplied {
                        override fun openNativePage(open: Runnable): PageOpenResult {
                            pageScopes++
                            return supplied.openNativePage(open)
                        }
                    }
                    (JeiBookmarksModule.factory(bookmarks).create(observed) as JeiBookmarksModule).also { module = it }
                })
            }.freeze()
            host = RealClientHost(session, kind, definitions, clients, store)
        }
        private fun bounds() = requireNotNull(session.visibleModuleViews.single { it.instanceId == id }.displayBounds)
        fun tick() = host.tick(++token)
        fun press(x: Double, y: Double, button: Int = 0) = bounds().let { host.press(it.left + x, it.top + y, button) }
        fun release(x: Double, y: Double, button: Int = 0) = bounds().let { host.release(it.left + x, it.top + y, button) }
        fun drag(x: Double, y: Double, dx: Double, dy: Double) = bounds().let { host.drag(it.left + x, it.top + y, 0, dx, dy) }
        fun scroll(x: Double, y: Double, amount: Double) = bounds().let { host.scroll(it.left + x, it.top + y, amount) }
        fun key(code: Int, x: Double, y: Double): Boolean {
            val b = bounds()
            val handled = host.key(code, 0, 0, b.left + x, b.top + y)
            host.keyRelease(code, 0, 0)
            return handled
        }
        override fun close() { host.close(); session.close(); bookmarks.close() }
    }
}
