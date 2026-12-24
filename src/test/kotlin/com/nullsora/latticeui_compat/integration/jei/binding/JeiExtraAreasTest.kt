package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.client.HostGuiRect
import com.nullsora.latticeui.layout.LayoutSession
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.GridEditingPanelFixture
import mezz.jei.api.gui.handlers.IGlobalGuiHandler
import mezz.jei.api.registration.IGuiHandlerRegistration
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class JeiExtraAreasTest {
    @Test
    fun `JEI follows committed browser and Curios footprints but not activation pinning or title drag`() {
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.jeiBrowser)
            register(CompatModuleDefinitions.curiosAccessories)
        }.freeze()
        val screen = object : Screen(Component.empty()) {}
        GridEditingPanelFixture.withNativeWidgets {
            for (kind in LayoutKind.entries) {
                val layout = LayoutSession(kind, registry)
                try {
                    layout.resize(1400, 900)
                    fun add(type: String) = requireNotNull(layout.addModule(requireNotNull(registry.find(type)))).instanceId
                    val browser = add(CompatModuleDefinitions.jeiBrowser.id)
                    val strip = add(CompatModuleDefinitions.curiosAccessories.id)
                    assertTrue(layout.restoreModuleAt(browser, 180.0, 180.0))
                    val body = requireNotNull(layout.visibleModuleView(browser)?.contentBounds)
                    assertTrue(layout.restoreModuleAt(strip, body.right - 18, body.top + 36))
                    GridEditingPanelFixture(layout) { true }.use { panel ->
                        val handler = JeiExtraAreas({ screen }) { panel.disclosedAreas() }
                        fun areas() = handler.guiExtraAreas.map { listOf(it.x, it.y, it.width, it.height) }
                        fun covers(x: Double, y: Double) = handler.guiExtraAreas.any {
                            x >= it.x && x < it.x + it.width && y >= it.y && y < it.y + it.height
                        }
                        val before = areas()
                        assertTrue(covers(body.right - 5, body.top + 5))
                        assertTrue(covers(body.right + 9, body.top + 45))
                        assertFalse(covers(body.right + 9, body.top + 5), "Keep the gap beside the browser")
                        assertTrue(layout.activateWindow(browser))
                        assertEquals(before, areas())
                        assertTrue(layout.setWindowPinned(strip, true))
                        assertEquals(before, areas())
                        panel.drag(requireNotNull(layout.visibleModuleView(strip)), 108.0, 0.0) {
                            assertTrue(requireNotNull(layout.visibleModuleView(strip)).isDragging)
                            assertEquals(before, areas())
                        }
                        assertFalse(covers(body.right + 9, body.top + 45))
                        assertTrue(covers(body.right + 117, body.top + 45))
                        layout.toggleWindowsHidden()
                        assertTrue(areas().isEmpty())
                    }
                } finally { layout.close() }
            }
        }
    }

    @Test
    fun `plugin registers a real global handler which polls public geometry independently of query availability`() {
        // Native Screen objects only as identity tokens: no GUI is opened or rendered.
        val first = object : Screen(Component.empty()) {}
        val second = object : Screen(Component.empty()) {}
        var current: Screen? = first
        var live = true
        var calls = 0
        var areas = listOf(HostGuiRect(10.25, 20.75, 30.5, 5.5))
        val adapter = JeiExtraAreas({ current }) { screen ->
            calls++
            assertSame(current, screen)
            if (live && screen === first) areas else emptyList()
        }
        val registered = mutableListOf<IGlobalGuiHandler>()
        val registration = IGuiHandlerRegistration::class.java.cast(Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(IGuiHandlerRegistration::class.java),
        ) { _, method, args ->
            assertEquals("addGlobalGuiHandler", method.name)
            registered += IGlobalGuiHandler::class.java.cast(args!![0])
            null
        })
        val plugin = LatticeUIJeiPlugin(adapter)
        plugin.registerGuiHandlers(registration)
        assertEquals(1, registered.size, "The real plugin callback must install its public global handler exactly once")
        val handler = registered.single()
        assertSame(adapter, handler)
        fun bounds() = handler.guiExtraAreas.map { listOf(it.x, it.y, it.width, it.height) }
        assertEquals(listOf(listOf(10, 20, 31, 7)), bounds(), "Floor left/top and ceil right/bottom must preserve fractional outer edges")
        handler.guiExtraAreas.single().width = 0
        assertEquals(listOf(listOf(10, 20, 31, 7)), bounds(), "Returned native mutable rectangles are fresh copies")
        areas = listOf(HostGuiRect(100.5, 40.5, 8.0, 9.0), HostGuiRect(200.0, 0.0, 20.0, 100.0))
        plugin.onRuntimeUnavailable()
        assertEquals(listOf(listOf(100, 40, 9, 10), listOf(200, 0, 20, 100)), bounds(), "Move/resize/panel/variant geometry must be polled without a query runtime or re-registration")
        assertEquals(1, registered.size)
        live = false
        assertTrue(bounds().isEmpty())
        live = true; current = second
        assertTrue(bounds().isEmpty(), "The public geometry owner rejects a different screen")
        val before = calls
        current = null
        assertTrue(bounds().isEmpty())
        assertEquals(before, calls, "No current Screen means no geometry lookup, solve or probe")
    }
}
