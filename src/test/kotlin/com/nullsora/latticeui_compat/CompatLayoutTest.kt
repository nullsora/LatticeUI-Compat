package com.nullsora.latticeui_compat
import com.nullsora.latticeui.client.extensions.settings.settingsPort
import com.nullsora.latticeui.client.session.importLayout
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.FootprintSpec
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.shared.layout.LayoutScope
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.client.storage.layout.LayoutTransferResult
import com.nullsora.latticeui.api.ModuleGridSize
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CompatLayoutTest {
    @org.junit.jupiter.api.Test fun `documented full defaults template loads unchanged with all actual definitions`(
        @org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path,
    ) {
        val registry = com.nullsora.latticeui.api.ModuleRegistry.Builder().apply {
            register(CompatModuleDefinitions.jeiBrowser); register(CompatModuleDefinitions.curiosEquipment); register(CompatModuleDefinitions.jeiBookmarks)
        }.freeze()
        val bytes = requireNotNull(javaClass.getResourceAsStream("/examples/module-defaults.json")).use { it.readBytes() }
        java.nio.file.Files.write(directory.resolve("module-defaults.json"), bytes)
        val warnings = mutableListOf<String>()
        val defaults = com.nullsora.latticeui.client.storage.layout.ModuleDefaultsStore(directory, warnings::add).load(registry)
        org.junit.jupiter.api.Assertions.assertTrue(warnings.isEmpty(), warnings.joinToString())
        val json = com.google.gson.JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject["modules"].asJsonObject
        org.junit.jupiter.api.Assertions.assertEquals(registry.types.map { it.definition.id }.toSet(), json.keySet())
        for (type in registry.types) {
            org.junit.jupiter.api.Assertions.assertEquals(type.allowedKinds.map { it.fileId }.toSet(), json[type.definition.id].asJsonObject.keySet())
            for (kind in type.allowedKinds) {
                org.junit.jupiter.api.Assertions.assertEquals(com.nullsora.latticeui.layout.ModuleDefaults.author(type, kind), defaults.forModule(type, kind))
                org.junit.jupiter.api.Assertions.assertEquals(setOf("variant", "size", "anchor", "gridOffset", "present", "hidden", "order", "settings"),
                    json[type.definition.id].asJsonObject[kind.fileId].asJsonObject.keySet())
            }
        }
        org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, java.nio.file.Files.readAllBytes(directory.resolve("module-defaults.json")))
    }

    @org.junit.jupiter.api.Test fun `real compat definition consumes the shared defaults file and layout store`(
        @org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path,
    ) {
        val registry = com.nullsora.latticeui.api.ModuleRegistry.Builder().apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        java.nio.file.Files.writeString(directory.resolve("module-defaults.json"), """{"schema":1,"modules":{"latticeui_compat:jei_browser":{"shared_overlay":{"variant":"compact_bottom","size":[20,18],"present":true,"anchor":"TOP_LEFT","gridOffset":[8,12],"settings":{"query":"configured"}}}}}""")
        val defaults = com.nullsora.latticeui.client.storage.layout.ModuleDefaultsStore(directory).load(registry)
        val store = com.nullsora.latticeui.client.storage.layout.LayoutStore(directory.resolve("layouts"), registry = registry, defaults = defaults)
        val scope = com.nullsora.latticeui.client.session.scope.LayoutEnvironment.singleplayer(directory)
        val layout = store.open(scope, com.nullsora.latticeui.api.LayoutKind.SHARED_OVERLAY).also { it.resize(1200,900) }
        val browser = layout.moduleViews.single { it.type.definition.id == CompatModuleDefinitions.jeiBrowser.id }
        org.junit.jupiter.api.Assertions.assertEquals("compact_bottom", browser.variantId)
        org.junit.jupiter.api.Assertions.assertEquals(com.nullsora.latticeui.layout.ModuleSize(180,162), browser.size)
        org.junit.jupiter.api.Assertions.assertEquals("configured", browser.settings[CompatModuleDefinitions.jeiQuery])
        org.junit.jupiter.api.Assertions.assertEquals("", CompatModuleDefinitions.jeiBrowser.settings.defaults[CompatModuleDefinitions.jeiQuery])
        layout.close()
    }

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
        val scope = LayoutEnvironment.singleplayer(directory.resolve("world"))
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
        val imported = store.open(LayoutEnvironment.singleplayer(directory.resolve("other-world")), LayoutKind.BACKPACK).also {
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
