package com.nullsora.latticeui_compat.integration.bd.client

import com.nullsora.latticeui.api.ModuleSettingsSnapshot
import com.nullsora.latticeui.api.SettingsValidation
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.bd.shared.BdOperation
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.lwjgl.glfw.GLFW

class BdLayoutTest {
    @Test fun `default grid retains eleven by six cells and each icon uses its own hit rectangle`() {
        val state = ModuleClientSnapshot(198, 162, LayoutMode.USE,
            ModuleSettingsSnapshot(CompatModuleDefinitions.bdStorage.settings.defaults, 0),
            0, ModuleFocus.NONE, 1, "default")
        val view = BdBrowserLayout(state.width, state.height)
        assertEquals(11, view.columns)
        assertEquals(6, view.rows)
        val sent = mutableListOf<BdOperation>()
        val browser = BdBrowser { action, _, _ -> sent += action }
        fun click(button: BdRect, mouse: Int = 0) = browser.input(
            ModuleInput.PointerPressed(button.x.toDouble(), button.y.toDouble(), mouse, 0), state).focus
        assertEquals(ModuleFocusRequest.TEXT, click(view.search))
        browser.input(ModuleInput.CharacterTyped('a', 0), state)
        assertEquals("a", browser.browsing().query)
        click(view.search, 1)
        assertEquals("", browser.browsing().query)
        click(view.filter)
        click(view.order)
        click(view.order, 1)
        assertEquals(BdBrowser.Filter.ITEMS, browser.browsing().filter)
        assertEquals(BdBrowser.Order.NAME, browser.browsing().order)
        assertTrue(browser.browsing().reverse)
        assertEquals(ModuleFocusRequest.TEXT, click(view.amount))
        for (button in view.actions) {
            click(button)
            browser.input(ModuleInput.PointerPressed(button.right.toDouble(), button.y.toDouble(), 0, 0), state)
        }
        assertEquals(listOf(BdOperation.PUT_MAIN, BdOperation.PUT_HOTBAR, BdOperation.PUT_SAME, BdOperation.DRAIN), sent)
    }

    @Test fun `restored browsing does not restore text focus or clamp scroll to the first partial batch`() {
        val state = ModuleClientSnapshot(198, 162, LayoutMode.USE,
            ModuleSettingsSnapshot(CompatModuleDefinitions.bdStorage.settings.defaults, 0),
            0, ModuleFocus.NONE, 1, "default")
        val browser = BdBrowser { _, _, _ -> error("presentation cannot request a transfer") }
        val saved = BdBrowser.Browsing("@mod", BdBrowser.Filter.ITEMS, BdBrowser.Order.NAME, true, "7", 32)
        browser.reset(saved)
        browser.tick(state)
        browser.update(emptyList(), more = true)
        browser.tick(state)
        assertEquals(saved, browser.browsing())
        assertEquals(ModuleFocusRequest.CLEAR, browser.input(ModuleInput.CharacterTyped('a', 0), state).focus)
        browser.update(emptyList(), more = false)
        browser.tick(state)
        assertEquals(saved.copy(top = 0), browser.browsing())
    }

    @Test fun `toolbar gaps never deposit and quantity survives resizing until reset`() {
        val settings = CompatModuleDefinitions.bdStorage.settings.validate(1, emptyMap<String, String>()) as SettingsValidation.Valid
        var state = ModuleClientSnapshot(198, 162, LayoutMode.USE, ModuleSettingsSnapshot(settings.settings, 0),
            0, ModuleFocus.NONE, 1, "default")
        val sent = mutableListOf<Pair<BdOperation, Long>>()
        val browser = BdBrowser { operation, _, amount -> sent += operation to amount }
        fun press(x: Double, y: Double, button: Int = 0, mods: Int = 0) =
            browser.input(ModuleInput.PointerPressed(x, y, button, mods), state).focus
        assertEquals(ModuleFocusRequest.TEXT, press(180.0, 150.0))
        browser.input(ModuleInput.CharacterTyped('7', 0), state)
        state = state.copy(width = 180, height = 126)
        press(5.0, 108.99)
        press(142.99, 112.0)
        press(12.0, 125.0)
        for (button in 1..4) {
            for (x in listOf(10.0, 50.0, 84.0, 120.0)) press(x, 112.0, button, GLFW.GLFW_MOD_SHIFT)
        }
        press(10.0, 42.0, button = 3)
        assertEquals(ModuleFocusRequest.TEXT, press(10.0, 42.0, button = 2))
        assertTrue(sent.isEmpty())
        press(120.0, 112.0, mods = GLFW.GLFW_MOD_SHIFT)
        assertEquals(ModuleFocusRequest.TEXT, press(150.0, 112.0, button = 1))
        press(10.0, 112.0)
        assertEquals(listOf(BdOperation.DRAIN_ALL to 7L, BdOperation.PUT_MAIN to Long.MAX_VALUE), sent)
    }

    @Test fun `last page stays in range when editing widens the grid before the next tick`() {
        val top = BdBrowserLayout(180, 126).lastRow(100)
        val wide = BdBrowserLayout(270, 126)
        val first = wide.firstIndex(top, 100)
        assertEquals(45, first)
        assertEquals(99, first + requireNotNull(wide.cellAt(162.5, 90.5)))
        assertEquals(0, BdBrowserLayout(270, 216).firstIndex(top, 100))
        assertEquals(0, wide.firstIndex(top, 0))
    }

    @Test fun `resizing keeps complete cells between controls and excludes the first toolbar pixel`() {
        for ((width, height) in listOf(180 to 126, 198 to 162, 198 to 180, 576 to 576)) {
            val layout = BdBrowserLayout(width, height)
            val count = layout.rows * layout.columns
            assertEquals(0, layout.cellAt(0.0, 36.0))
            assertEquals(count - 1, layout.cellAt(width - 0.01, height - 18.01))
            assertNull(layout.cellAt(0.0, 35.99))
            assertNull(layout.cellAt(width.toDouble(), 36.0))
            assertNull(layout.cellAt(10.0, height - 18.0))
            assertEquals(0, layout.lastRow(count))
            assertEquals(1, layout.lastRow(count + 1))
            val controls = layout.actions + layout.amount
            assertTrue(controls.all { it.y >= layout.grid.bottom && it.bottom <= height })
            assertTrue(controls.zipWithNext().all { (a, b) -> a.right < b.x })
        }
    }

    @Test fun `small crafting picker and clear button leave room for every real slot`() {
        val picker = BdLayout(126, 90)
        assertTrue(picker.option(picker.rows - 1).bottom <= picker.prev.y)
        val slots = (0..8).map(BdLayout::ingredient) + BdLayout.result
        assertTrue(slots.all { it.y >= picker.header.bottom && it.bottom <= 90 })
        assertEquals(slots.first().y - picker.header.bottom, 90 - slots.maxOf { it.bottom })
        assertTrue(slots.all { it.right <= BdLayout.clear.x || it.bottom <= BdLayout.clear.y })
        assertEquals(BdLayout.ingredient(4).y, BdLayout.result.y)
    }
}
