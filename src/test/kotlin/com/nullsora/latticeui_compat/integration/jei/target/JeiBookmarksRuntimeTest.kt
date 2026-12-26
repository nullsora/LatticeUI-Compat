package com.nullsora.latticeui_compat.integration.jei.target

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JeiBookmarksRuntimeTest {
    @Test fun `only both exact endpoints reach native bookmark data`() {
        for (version in listOf("19.69.0.456", "19.76.1.484", "19.76.1.484-beta", "19.76.1.483", "", "missing")) {
            val environment = ClientEdge().apply { playerReady = true; installedVersion = version }
            val bookmarks = JeiBookmarkRuntime(environment)
            bookmarks.onRuntimeAvailable(JeiBookmarksNativeFixture.recipeThenMaterial())
            if (version == "19.69.0.456" || version == "19.76.1.484") {
                assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read(), version)
            } else {
                assertInstanceOf(BookmarkState.Unavailable::class.java, bookmarks.state(), version)
                assertEquals(0, environment.observations)
            }
            bookmarks.close()
        }
    }

    @Test
    fun `runtime waits for the same client's player then exposes bookmarks without a query probe`() {
        val environment = ClientEdge()
        val bookmarks = JeiBookmarkRuntime(environment)
        assertEquals(0, environment.observations, "Registration must not read the client or runtime")
        bookmarks.onRuntimeAvailable(JeiBookmarksNativeFixture.recipeThenMaterial())
        assertInstanceOf(BookmarkState.Waiting::class.java, bookmarks.state())
        environment.playerReady = true
        val ready = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read())
        assertEquals(listOf(BookmarkKind.RECIPE, BookmarkKind.INGREDIENT), ready.snapshot.entries.map { it.kind })
        bookmarks.close()
    }

    @Test
    fun `resource and language reload each revoke old capabilities with the same native runtime and list`() {
        val environment = ClientEdge().apply { playerReady = true }
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(JeiBookmarksNativeFixture.recipeThenMaterial())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        bookmarks.resourcesReloaded()
        assertFalse(bookmarks.isCurrent(before))
        assertEquals(EntryCallResult.Stale, bookmarks.remove(before, before.entries[0]))
        val after = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        assertTrue(after.stamp.bindingGeneration > before.stamp.bindingGeneration)
        assertEquals(EntryCallResult.Stale, bookmarks.remove(after, before.entries[0]))
        assertEquals(EntryCallResult.Stale, bookmarks.move(after, before.entries[0], after.entries[1], BookmarkMovePosition.AFTER))
        assertEquals(EntryCallResult.Stale, bookmarks.move(after, after.entries[0], before.entries[1], BookmarkMovePosition.BEFORE))
        environment.language = "zh_cn"
        assertFalse(bookmarks.isCurrent(after))
        val translated = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        assertTrue(translated.stamp.bindingGeneration > after.stamp.bindingGeneration)
        bookmarks.close()
    }

    @Test
    fun `off thread entry calls retire capabilities before any native mutation`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        environment.onThread = false
        assertEquals(EntryCallResult.Stale, bookmarks.remove(before, before.entries[0]))
        assertTrue(native.events().isEmpty())
        environment.onThread = true
        assertInstanceOf(BookmarkState.Unavailable::class.java, bookmarks.state())
        bookmarks.onRuntimeAvailable(native.runtime())
        assertFalse(bookmarks.isCurrent(before), "The same failed callback must not restart a binding")
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        bookmarks.close()
    }

    @Test
    fun `native mutation exceptions disable this bookmark binding without replay or navigation`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        native.list().addSourceListChangedListener { throw IllegalStateException("External JEI observer failed") }
        assertInstanceOf(EntryCallResult.Failed::class.java, bookmarks.remove(before, before.entries[0]))
        assertInstanceOf(BookmarkState.Unavailable::class.java, bookmarks.state())
        assertEquals(EntryCallResult.Stale, bookmarks.remove(before, before.entries[0]))
        assertEquals(listOf("changed"), native.events(), "Native failure is not a rollback or retry permission")
        assertTrue(native.pages().isEmpty())
        bookmarks.close()
    }

    @Test
    fun `renderer reentrant retirement does not continue drawing the old recipe badge`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        native.renderer().afterRender = Runnable { bookmarks.runtimeStopped() }
        assertEquals(EntryCallResult.Stale, bookmarks.render(before, before.entries[0], JeiBookmarksNativeFixture.headlessGraphics(), 5, 6))
        assertEquals(1, native.draws().size, "Only the draw authorized before retirement may run")
        assertTrue(native.icons().isEmpty(), "No category/renderer references may continue after retirement")
        assertInstanceOf(BookmarkState.Waiting::class.java, bookmarks.state())
        bookmarks.close()
    }

    @Test
    fun `pending level anchor cannot move to a different client level before readiness`() {
        val environment = ClientEdge().apply { connection = null; transport = null }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        environment.level = Any()
        environment.connection = Any()
        environment.transport = Any()
        environment.playerReady = true
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        assertInstanceOf(BookmarkState.Waiting::class.java, bookmarks.state())
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read())
        assertTrue(native.events().isEmpty())
        bookmarks.close()
    }

    @Test
    fun `unsupported version fails before native observation and does not retry the failed callback`() {
        val environment = ClientEdge().apply { playerReady = true; installedVersion = "19.70.0.999" }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkState.Unavailable::class.java, bookmarks.state())
        assertEquals(0, environment.observations)
        environment.installedVersion = "19.69.0.456"
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        assertEquals(0, environment.observations)
        bookmarks.runtimeStopped()
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read())
        bookmarks.close()
    }

    @Test
    fun `dimension continuity keeps current data but disconnect cannot revive an old binding by polling`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        environment.level = Any()
        assertTrue(bookmarks.isCurrent(before), "A live transport may change dimension without retaining its old level")
        environment.transportConnected = false
        assertInstanceOf(BookmarkState.Waiting::class.java, bookmarks.state())
        assertEquals(EntryCallResult.Stale, bookmarks.remove(before, before.entries[0]))
        environment.transportConnected = true
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        bookmarks.onRuntimeAvailable(native.runtime())
        val rebound = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        assertTrue(rebound.stamp.bindingGeneration > before.stamp.bindingGeneration)
        assertFalse(bookmarks.isCurrent(before))
        assertTrue(native.events().isEmpty())
        bookmarks.close()
    }

    @Test
    fun `metadata reentry cannot publish a snapshot retired or changed while descriptors were built`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        native.renderer().afterLabel = Runnable {
            native.renderer().afterLabel = Runnable {}
            bookmarks.runtimeStopped()
        }
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        assertInstanceOf(BookmarkState.Waiting::class.java, bookmarks.state())
        native.renderer().afterLabel = Runnable {
            native.renderer().afterLabel = Runnable {}
            native.list().setFromConfigFile(emptyList())
        }
        bookmarks.onRuntimeAvailable(native.runtime())
        assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read(), "Do not publish metadata for a changed native list")
        val fresh = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        assertTrue(fresh.entries.isEmpty(), "A transient metadata race may recover from current authoritative data")
        assertTrue(native.saves().isEmpty())
        bookmarks.close()
    }

    @Test
    fun `unknown native list implementation fails the fixed binding probe without invoking it`() {
        val environment = ClientEdge().apply { playerReady = true }
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks = JeiBookmarkRuntime(environment)
        bookmarks.onRuntimeAvailable(native.runtime())
        val before = assertInstanceOf(BookmarkRead.Ready::class.java, bookmarks.read()).snapshot
        val replacement = JeiBookmarksNativeFixture.UnknownBookmarkList()
        JeiBookmarksNativeFixture.replaceList(native, replacement)
        val rejected = assertInstanceOf(BookmarkRead.Unavailable::class.java, bookmarks.read())
        assertInstanceOf(BookmarkState.Unavailable::class.java, rejected.state)
        assertFalse(bookmarks.isCurrent(before))
        assertEquals(EntryCallResult.Stale, bookmarks.remove(before, before.entries[0]))
        assertEquals(0, replacement.reads)
        assertTrue(native.events().isEmpty())
        bookmarks.close()
    }

    private class ClientEdge : BookmarkClientEnvironment {
        var observations = 0
        var playerReady = false
        var connection: Any? = Any()
        var transport: Any? = Any()
        var level: Any? = Any()
        var language = "en_us"
        var onThread = true
        var installedVersion = "19.69.0.456"
        var transportConnected = true
        override fun isClientThread(): Boolean = onThread
        override fun version(): String = installedVersion
        override fun connected(transport: Any): Boolean = transportConnected
        override fun observe(): BookmarkClientContext {
            observations++
            return BookmarkClientContext(connection, transport, level, playerReady, language)
        }
    }
}
