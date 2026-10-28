package com.nullsora.latticeui_compat

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.FootprintSpec
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.layout.LayoutKind
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.layout.LayoutScope
import com.nullsora.latticeui.layout.LayoutStore
import com.nullsora.latticeui.layout.LayoutTransferResult
import com.nullsora.latticeui.layout.ModuleGridSize
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CompatLayoutTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `browser instances save and share raw queries without sharing state across layouts`() {
        assertEquals(listOf("compact_top", "compact_bottom", "roomy_top", "roomy_bottom"), CompatModuleDefinitions.jeiBrowser.variants.map { it.id })
        for (variant in CompatModuleDefinitions.jeiBrowser.variants) {
            assertEquals(FootprintSpec.Resizable(ModuleGridSize(8, 8), ModuleGridSize(64, 64), ModuleGridSize(2, 2), ModuleGridSize(18, 16)), variant.footprint)
        }
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.jeiBrowser)
        }.freeze()
        val store = LayoutStore(directory.resolve("layouts"), registry = registry)
        val scope = LayoutScope.singleplayer(directory.resolve("world"))
        val backpack = store.open(scope, LayoutKind.BACKPACK).also {
            it.resize(1400, 900)
            it.setMode(LayoutMode.EDIT)
        }
        val type = requireNotNull(registry.find("latticeui_compat:jei_browser"))
        val first = requireNotNull(backpack.addModule(type))
        val second = requireNotNull(backpack.addModule(type))
        assertEquals("compact_top", first.variantId)
        assertTrue(backpack.setVariant(first.instanceId, "roomy_bottom"))
        assertTrue(backpack.setVariant(second.instanceId, "compact_bottom"))
        val query = "@minecraft 苹果 | #forge:ingots"
        val firstSettings = requireNotNull(store.settingsPort(backpack, first.instanceId))
        assertTrue(firstSettings.submit(0, 1, mapOf("query" to query)) is SettingsCommitResult.Applied)
        assertEquals("", requireNotNull(store.settingsPort(backpack, second.instanceId)).snapshot()!!.settings[CompatModuleDefinitions.jeiQuery])

        val overlay = store.open(scope, LayoutKind.SHARED_OVERLAY).also {
            it.resize(1400, 900)
            it.setMode(LayoutMode.EDIT)
        }
        val overlayModule = requireNotNull(overlay.addModule(type))
        assertTrue(overlay.setVariant(overlayModule.instanceId, "roomy_top"))
        assertEquals("", overlayModule.settings[CompatModuleDefinitions.jeiQuery])

        val exported = store.exportLayout(backpack) as LayoutTransferResult.Exported
        val shared = Files.readString(exported.path)
        assertFalse(shared.contains("page"))
        assertFalse(shared.contains("focus"))
        assertFalse(shared.contains("runtimeGeneration"))
        backpack.close()
        val reopened = LayoutStore(directory.resolve("layouts"), registry = registry).open(scope, LayoutKind.BACKPACK)
        assertEquals(query, reopened.moduleViews.single { it.instanceId == first.instanceId }.settings[CompatModuleDefinitions.jeiQuery])
        assertEquals("roomy_bottom", reopened.moduleViews.single { it.instanceId == first.instanceId }.variantId)
        assertEquals("", reopened.moduleViews.single { it.instanceId == second.instanceId }.settings[CompatModuleDefinitions.jeiQuery])
        val imported = store.open(LayoutScope.singleplayer(directory.resolve("other-world")), LayoutKind.BACKPACK).also {
            it.resize(1400, 900)
            it.setMode(LayoutMode.EDIT)
        }
        assertTrue(store.importLayout(imported, exported.path.fileName.toString()) is LayoutTransferResult.Imported)
        assertEquals(query, imported.moduleViews.single { it.instanceId == first.instanceId }.settings[CompatModuleDefinitions.jeiQuery])
        assertEquals("roomy_bottom", imported.moduleViews.single { it.instanceId == first.instanceId }.variantId)
        assertEquals("compact_bottom", imported.moduleViews.single { it.instanceId == second.instanceId }.variantId)
        assertEquals("roomy_top", overlay.moduleViews.single().variantId)
        assertEquals("", overlay.moduleViews.single().settings[CompatModuleDefinitions.jeiQuery])
    }
}
