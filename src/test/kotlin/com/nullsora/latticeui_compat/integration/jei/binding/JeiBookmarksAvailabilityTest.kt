package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.*
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.jei.target.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import com.nullsora.latticeui_compat.client.CompatClientIntegrations
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.layout.ModuleSize

class JeiBookmarksAvailabilityTest {
    @Test
    fun `conditional setup registers independent modules while missing JEI sleeps saved bookmarks without occupying either layout`(@TempDir directory: Path) {
        fun catalog(present: Boolean, browserFails: Boolean = false): Pair<ModuleRegistry, ClientModuleRegistry> {
            val definitions = ModuleRegistry.Builder(includeBuiltIns = false)
            val clients = ClientModuleRegistry.Builder(definitions::find)
            CompatClientIntegrations.registerJei(present, definitions::register, {
                if (browserFails) error("SDK setup failure")
                JeiBrowserIntegration.registerClient(clients, ClientModuleAvailability.ALWAYS_AVAILABLE)
            }, { JeiBookmarksIntegration.registerClient(clients, ClientModuleAvailability.ALWAYS_AVAILABLE) })
            return definitions.freeze() to clients.freeze()
        }
        val (registered, clients) = catalog(true)
        assertEquals(setOf("latticeui_compat:jei_browser", "latticeui_compat:jei_bookmarks"), registered.types.map { it.stableId }.toSet())
        assertEquals(2, clients.entries.size)
        assertNotNull(catalog(true, browserFails = true).second.find("latticeui_compat:jei_bookmarks"), "One integration factory failure must not suppress the other")
        val (absent, absentClients) = catalog(false)
        assertTrue(absent.types.isEmpty()); assertTrue(absentClients.entries.isEmpty())
        for (kind in LayoutKind.entries) {
            val path = directory.resolve(kind.fileId)
            val scope = LayoutEnvironment.singleplayer(path.resolve("world"))
            val store = LayoutStore(path, registry = registered)
            val id = store.open(scope, kind).let { layout -> try {
                layout.resize(1400, 900); layout.setMode(LayoutMode.EDIT)
                assertTrue(layout.moduleViews.isEmpty(), "Registration does not auto-add a bookmark module")
                val type = requireNotNull(registered.find("latticeui_compat:jei_bookmarks"))
                val module = requireNotNull(layout.addModule(type))
                assertNull(layout.addModule(type), "Single instance is per layout")
                assertTrue(layout.setVariant(module.instanceId, "pages_bottom"))
                assertTrue(layout.resizeModule(module.instanceId, 180, 162))
                assertTrue(store.saveEdit(layout))
                module.instanceId
            } finally { layout.close() } }
            val missingStore = LayoutStore(path, registry = absent)
            missingStore.open(scope, kind).let { sleeping -> try {
                sleeping.resize(1400, 900)
                assertTrue(sleeping.moduleTypes.isEmpty()); assertTrue(sleeping.moduleViews.isEmpty())
                assertTrue(sleeping.visibleModuleViews.isEmpty())
                assertTrue(missingStore.saveEdit(sleeping))
            } finally { sleeping.close() } }
            store.open(scope, kind).let { restored -> try {
                val module = restored.moduleViews.single()
                assertEquals(id, module.instanceId); assertEquals("pages_bottom", module.variantId)
                assertEquals(ModuleSize(180, 162), module.size)
            } finally { restored.close() } }
        }
    }

    @Test
    fun `dormant bookmark registration independently observes native readiness retirement and failure without a query probe`() {
        val connection = Any(); val transport = Any(); val level = Any()
        val environment = object : BookmarkClientEnvironment {
            var version = "19.69.0.456"
            override fun isClientThread() = true
            override fun version() = version
            override fun observe() = BookmarkClientContext(connection, transport, level, true, "en_us")
            override fun connected(transport: Any) = true
        }
        val runtime = JeiBookmarkRuntime(environment)
        var advances = 0
        val availability = JeiBookmarksAvailability { advances++; runtime.state() }
        val definitions = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBookmarks) }.freeze()
        val clients = ClientModuleRegistry.Builder(definitions)
        assertTrue(JeiBookmarksIntegration.registerClient(clients, availability) is ClientModuleRegistrationResult.Registered)
        val registered = requireNotNull(clients.freeze().find(CompatModuleDefinitions.jeiBookmarks.id))
        assertTrue(registered.availability.read(LayoutKind.BACKPACK) is ModuleAvailability.Waiting)
        assertEquals(0, advances)
        var changes = 0
        val listener = availability.listen(Runnable { changes++ })
        runtime.onRuntimeAvailable(JeiBookmarksNativeFixture.data().runtime())
        availability.advanceTick(1)
        assertEquals(ModuleAvailability.Available, availability.read(LayoutKind.SHARED_OVERLAY))
        availability.advanceTick(1); assertEquals(1, advances); assertEquals(1, changes)
        for (variant in CompatModuleDefinitions.jeiBookmarks.variants) assertNull(registered.skinFor(variant.id))
        runtime.runtimeStopped(); availability.advanceTick(2)
        assertTrue(availability.read(LayoutKind.BACKPACK) is ModuleAvailability.Waiting)
        listener.close()
        environment.version = "unsupported"
        runtime.onRuntimeAvailable(JeiBookmarksNativeFixture.data().runtime()); availability.advanceTick(3)
        assertTrue(availability.read(LayoutKind.BACKPACK) is ModuleAvailability.Unavailable)
        assertEquals(2, changes)
        runtime.close()
    }
}
