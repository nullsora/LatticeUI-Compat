package com.nullsora.latticeui_compat.integration.jei.binding

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.*
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.jei.target.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class JeiBrowserBookmarksTest {
    @TempDir lateinit var directory: Path

    @TestFactory
    fun `browser bookmark fallback toggles the native material without navigating or removing its display recipe`() = LayoutKind.entries.map { kind ->
        DynamicTest.dynamicTest(kind.name) {
            val native = JeiBookmarksNativeFixture.data()
            val ingredient = native.list().elements.last().typedIngredient
            val definitions = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
            val store = LayoutStore(directory.resolve(kind.fileId), registry = definitions)
            val session = store.open(LayoutEnvironment.singleplayer(directory.resolve("world")), kind)
            session.resize(1400, 900); session.setMode(LayoutMode.EDIT)
            val id = requireNotNull(session.addModule(definitions.types.single())).instanceId
            session.setMode(LayoutMode.USE)
            var pageScopes = 0
            var failBookmark = false
            var latest = QueryResult.Ready.fromMaterialized(QueryStamp(1, 0), listOf(ingredient))
            // Only query materialization is supplied. Toggle/matching execute the same typed SDK
            // helpers against real BookmarkManager/BookmarkList, not a parallel collection.
            val queries = object : JeiBrowserQueries {
                override fun advanceTick(clientTick: Long) { latest = QueryResult.Ready.fromMaterialized(QueryStamp(1, clientTick), listOf(ingredient)) }
                override fun query(rawText: String): QueryResult = latest
                override fun isCurrent(result: QueryResult.Ready) = result === latest
                override fun dimensions(result: QueryResult.Ready, index: Int) = EntryCallResult.Completed(JeiTypedEntries.dimensions(native.runtime(), ingredient))
                override fun actionForInput(input: ModuleInput.KeyPressed): EntryCallResult<NativeQueryAction?> {
                    val key = InputConstants.getKey(input.keyCode, input.scanCode)
                    return EntryCallResult.Completed(when {
                        native.runtime().keyMappings.showRecipe.isActiveAndMatches(key) -> NativeQueryAction.RECIPES
                        native.runtime().keyMappings.showUses.isActiveAndMatches(key) -> NativeQueryAction.USES
                        else -> null
                    })
                }
                override fun actionForMouse(input: ModuleInput.PointerPressed): EntryCallResult<NativeQueryAction?> = EntryCallResult.Completed(null)
                override fun bookmarkForInput(input: ModuleInput.KeyPressed) = EntryCallResult.Completed(JeiTypedEntries.bookmarkActionForKey(native.runtime(), InputConstants.getKey(input.keyCode, input.scanCode)))
                override fun bookmarkForMouse(input: ModuleInput.PointerPressed) = EntryCallResult.Completed(JeiTypedEntries.bookmarkActionForKey(native.runtime(), InputConstants.Type.MOUSE.getOrCreate(input.button)))
                override fun toggleBookmark(result: QueryResult.Ready, index: Int): EntryCallResult<Boolean> =
                    if (failBookmark) EntryCallResult.Failed("Bookmark helper unavailable")
                    else if (isCurrent(result)) EntryCallResult.Completed(JeiTypedEntries.toggleBookmark(native.runtime(), ingredient)) else EntryCallResult.Stale
                override fun open(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> =
                    if (isCurrent(result)) EntryCallResult.Completed(JeiTypedEntries.show(native.runtime(), ingredient, action)) else EntryCallResult.Stale
            }
            val clients = ClientModuleRegistry.Builder(definitions).apply {
                register(CompatModuleDefinitions.jeiBrowser.id, ClientModuleFactory { supplied ->
                    JeiBrowserModule.factory(queries, object : JeiBrowserText {
                        override fun width(text: String) = text.length * 6
                        override fun clipboard() = ""
                        override fun clipboard(text: String) = Unit
                    }, JeiClearBindingReader { null }) { false }.create(object : ModuleClientContext by supplied {
                        override fun openNativePage(open: Runnable): PageOpenResult { pageScopes++; return supplied.openNativePage(open) }
                    })
                })
            }.freeze()
            RealClientHost(session, kind, definitions, clients, store).use { host ->
                fun bounds() = requireNotNull(session.visibleModuleViews.single { it.instanceId == id }.displayBounds)
                fun key(code: Int, y: Double = 30.0) { val b = bounds(); host.key(code, 17, 0, b.left + 10, b.top + y); host.keyRelease(code, 17, 0) }
                host.tick(1)
                native.keys().bookmark = 75
                key(66); assertEquals(2, native.list().elements.size)
                key(75); assertEquals(1, native.list().elements.size)
                assertTrue(native.list().elements.single().bookmark.orElseThrow() is mezz.jei.gui.bookmarks.RecipeBookmark<*, *>)
                host.tick(2)
                native.config().front = false
                key(75); assertEquals(2, native.list().elements.size)
                assertTrue(native.list().elements.last().bookmark.orElseThrow() is mezz.jei.gui.bookmarks.IngredientBookmark<*>)
                failBookmark = true
                key(75)
                host.tick(3)
                key(82)
                assertEquals(1, pageScopes, "A bookmark helper failure must not block independent query navigation")
                assertEquals(1, native.focuses().size)
                host.tick(4)
                val b = bounds()
                host.press(b.left + 10.0, b.top + 10.0, 0); host.release(b.left + 10.0, b.top + 10.0, 0)
                key(75); assertEquals(2, native.list().elements.size, "Actual text focus owns the key")
                session.setMode(LayoutMode.EDIT); key(75)
                assertEquals(2, native.list().elements.size)
                assertEquals(1, pageScopes); assertTrue(native.pages().isEmpty())
                assertEquals(2, native.saves().size)
            }
            session.close()
        }
    }
}
