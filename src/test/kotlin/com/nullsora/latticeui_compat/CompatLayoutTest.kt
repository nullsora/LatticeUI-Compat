package com.nullsora.latticeui_compat
import com.nullsora.latticeui.client.extensions.settings.settingsPort
import com.nullsora.latticeui.client.session.importLayout
import com.nullsora.latticeui.client.session.scope.LayoutEnvironment
import com.nullsora.latticeui_compat.integration.bd.client.BdPreferences

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.FootprintSpec
import com.nullsora.latticeui.api.ModuleDefinition
import com.nullsora.latticeui.api.ModuleTitleDisplay
import com.nullsora.latticeui.api.SettingsCommitResult
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.client.HostGuiRect
import com.nullsora.latticeui.layout.LayoutMode
import com.nullsora.latticeui.shared.layout.LayoutScope
import com.nullsora.latticeui.client.storage.layout.LayoutStore
import com.nullsora.latticeui.client.storage.layout.LayoutTransferResult
import com.nullsora.latticeui.api.ModuleGridSize
import com.nullsora.latticeui.layout.ModuleSize
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import org.lwjgl.glfw.GLFW.*

class CompatLayoutTest {
    @org.junit.jupiter.api.Test fun `documented full defaults template loads unchanged with all actual definitions`(
        @org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path,
    ) {
        val registry = com.nullsora.latticeui.api.ModuleRegistry.Builder().apply {
            register(CompatModuleDefinitions.jeiBrowser); register(CompatModuleDefinitions.curiosAccessories); register(CompatModuleDefinitions.jeiBookmarks)
        }.freeze()
        val compat = listOf(CompatModuleDefinitions.jeiBrowser, CompatModuleDefinitions.curiosAccessories, CompatModuleDefinitions.jeiBookmarks)
        compat.forEach {
            assertTrue(it.supportsHoverTitle, it.id)
            assertEquals(ModuleTitleDisplay.ON_HOVER, it.defaultTitleDisplay, it.id)
        }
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
                val author = com.nullsora.latticeui.layout.ModuleDefaults.author(type, kind)
                assertEquals(author, defaults.forModule(type, kind))
                val entry = json[type.definition.id].asJsonObject[kind.fileId].asJsonObject
                assertEquals(setOf("variant", "titleDisplay", "size", "anchor", "gridOffset", "present", "hidden", "order", "settings"),
                    entry.keySet())
                assertEquals(author.titleDisplay.id, entry["titleDisplay"].asString)
            }
        }
        org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, java.nio.file.Files.readAllBytes(directory.resolve("module-defaults.json")))
    }

    @org.junit.jupiter.api.Test fun `real compat definition consumes the shared defaults file and layout store`(
        @org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path,
    ) {
        val registry = com.nullsora.latticeui.api.ModuleRegistry.Builder().apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        java.nio.file.Files.writeString(directory.resolve("module-defaults.json"), """{"schema":1,"modules":{"latticeui_compat:jei_browser":{"shared_overlay":{"variant":"compact_bottom","titleDisplay":"always","size":[20,18],"present":true,"anchor":"TOP_LEFT","gridOffset":[8,12],"settings":{"query":"configured"}}}}}""")
        val defaults = com.nullsora.latticeui.client.storage.layout.ModuleDefaultsStore(directory).load(registry)
        val store = com.nullsora.latticeui.client.storage.layout.LayoutStore(directory.resolve("layouts"), registry = registry, defaults = defaults)
        val scope = com.nullsora.latticeui.client.session.scope.LayoutEnvironment.singleplayer(directory)
        val layout = store.open(scope, com.nullsora.latticeui.api.LayoutKind.SHARED_OVERLAY).also { it.resize(1200,900) }
        val browser = layout.moduleViews.single { it.type.definition.id == CompatModuleDefinitions.jeiBrowser.id }
        org.junit.jupiter.api.Assertions.assertEquals("compact_bottom", browser.variantId)
        org.junit.jupiter.api.Assertions.assertEquals(com.nullsora.latticeui.layout.ModuleSize(180,162), browser.size)
        assertEquals(ModuleTitleDisplay.ALWAYS, browser.titleDisplay)
        assertEquals(162.0, requireNotNull(browser.contentBounds).height)
        assertEquals(171.0, requireNotNull(browser.displayBounds).height)
        org.junit.jupiter.api.Assertions.assertEquals("configured", browser.settings[CompatModuleDefinitions.jeiQuery])
        org.junit.jupiter.api.Assertions.assertEquals("", CompatModuleDefinitions.jeiBrowser.settings.defaults[CompatModuleDefinitions.jeiQuery])
        layout.close()
    }

    @TempDir lateinit var directory: Path

    @TestFactory fun `actual JEI and Curios definitions edit in two grid unit steps through the real panel and file`() =
        listOf(CompatModuleDefinitions.jeiBrowser, CompatModuleDefinitions.curiosAccessories).flatMap { definition ->
            LayoutKind.entries.map { kind -> DynamicTest.dynamicTest("${definition.id} ${kind.name}") {
                GridEditingPanelFixture.withNativeWidgets {
                    val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(definition) }.freeze()
                    val type = requireNotNull(registry.find(definition.id))
                    val store = LayoutStore(directory.resolve("${definition.id.substringAfter(':')}-${kind.fileId}"), registry = registry)
                    val scope = LayoutEnvironment.singleplayer(directory.resolve("world"))
                    val layout = store.open(scope, kind).also { it.resize(1400, 900) }
                    try {
                        val id = requireNotNull(layout.addModule(type)).instanceId
                        fun view() = layout.moduleViews.single { it.instanceId == id }
                        val isJei = definition == CompatModuleDefinitions.jeiBrowser
                        assertEquals(if (isJei) ModuleSize(162, 144) else ModuleSize(72, 18), view().size)
                        assertTrue(store.saveEdit(layout))
                        var saveAllowed = true
                        GridEditingPanelFixture(layout) { saveAllowed && store.saveEdit(layout) }.use { panel ->
                            assertEquals(LayoutMode.USE, layout.mode)
                            panel.select(view())
                            assertEquals(LayoutMode.EDIT, layout.mode)
                            fun field(key: String) = panel.widgets().filterIsInstance<EditBox>().single {
                                it.message == Component.translatable("screen.latticeui.inplace.$key")
                            }
                            fun plus(key: String) = panel.widgets().filterIsInstance<Button>().single {
                                it.y == field(key).y && it.message == Component.literal("+")
                            }
                            fun hasField(key: String) = panel.widgets().filterIsInstance<EditBox>().any {
                                it.message == Component.translatable("screen.latticeui.inplace.$key")
                            }
                            assertEquals(if (isJei) "18" else "8", field("width").value)
                            if (isJei) assertEquals("16", field("height").value) else assertFalse(hasField("height"))
                            assertEquals(Component.translatable("latticeui.configuration.defaults.size_range",
                                if (isJei) 8 else 2, 64, if (isJei) 8 else 2, if (isJei) 64 else 2, 2, 2), panel.tooltip(field("width")))
                            assertEquals(Component.translatable("screen.latticeui.inplace.step", field("width").message, "+2",
                                Component.translatable("screen.latticeui.inplace.grid_unit")), panel.tooltip(plus("width")))
                            panel.click(plus("width"))
                            assertEquals(if (isJei) 180 else 90, view().size.width, "one button step remains 2 layout grid units, not 2 GUI pixels or item slots")
                            if (isJei) {
                                panel.enter(field("height"), "19")
                                assertEquals(162, view().size.height, "the original two-unit legal lattice and lower tie remain in effect")
                                fun label(id: String) = Component.translatable("screen.latticeui.inplace.variant_size",
                                    Component.translatable("screen.latticeui_compat.jei_browser.variant.$id"), 20, 18)
                                val owner = panel.choiceFields().single { it.message == label("compact_top") }
                                panel.click(owner)
                                assertEquals(listOf("compact_top", "compact_bottom", "roomy_top", "roomy_bottom").map(::label),
                                    panel.choiceItems().map { it.message })
                                assertTrue(panel.key(GLFW_KEY_DOWN)); assertTrue(panel.key(GLFW_KEY_ENTER)); panel.rebuild()
                                assertEquals("compact_bottom", view().variantId)
                                assertEquals(ModuleSize(180, 162), view().size)
                            } else {
                                val horizontal = Component.translatable("screen.latticeui.inplace.variant_size",
                                    Component.translatable("screen.latticeui_compat.curios.variant.horizontal"), 10, 2)
                                panel.click(panel.choiceFields().single { it.message == horizontal })
                                assertTrue(panel.key(GLFW_KEY_DOWN)); assertTrue(panel.key(GLFW_KEY_ENTER)); panel.rebuild()
                                assertEquals("vertical", view().variantId)
                                assertEquals(ModuleSize(18, 18), view().size)
                                assertFalse(hasField("width"))
                                assertEquals("2", field("height").value)
                                panel.click(plus("height"))
                                assertEquals(ModuleSize(18, 36), view().size)
                            }
                            val before = view().size
                            val file = store.path(scope, kind)
                            val bytes = Files.readAllBytes(file)
                            saveAllowed = false
                            val variableAxis = if (isJei) "width" else "height"
                            panel.enter(field(variableAxis), if (isJei) "22" else "9")
                            assertEquals(before, view().size)
                            org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, Files.readAllBytes(file))
                            saveAllowed = true
                            panel.enter(field(variableAxis), if (isJei) "22" else "9")
                            assertEquals(if (isJei) ModuleSize(198, 162) else ModuleSize(18, 72), view().size)

                             val content = requireNotNull(view().contentBounds)
                            val withTitle = content.copy(top = content.top - 9.0, height = content.height + 9.0)
                            assertEquals(content, view().displayBounds)
                            val occupiedWithTitle = HostGuiRect(withTitle.left, withTitle.top, withTitle.width, withTitle.height)
                            assertFalse(occupiedWithTitle in panel.disclosedAreas(),
                                "the pinned hover title does not enlarge the footprint sent to JEI")
                             val hoverTitle = panel.widgets().single { it.message == Component.translatable("screen.latticeui.inplace.title_display") }
                             assertFalse(hoverTitle in panel.choiceFields())
                             panel.click(hoverTitle)
                             assertTrue(panel.choiceItems().isEmpty())
                             panel.rebuild()
                            assertEquals(ModuleTitleDisplay.ALWAYS, view().titleDisplay)
                            assertEquals(content, view().contentBounds)
                            assertEquals(withTitle, view().displayBounds)
                            assertTrue(occupiedWithTitle in panel.disclosedAreas(), "JEI receives the committed base-width title occupancy")

                            val reopened = store.open(scope, kind)
                            try {
                                assertEquals(view().size, reopened.moduleViews.single().size)
                                assertEquals(view().variantId, reopened.moduleViews.single().variantId)
                                assertEquals(ModuleTitleDisplay.ALWAYS, reopened.moduleViews.single().titleDisplay)
                            } finally { reopened.close() }
                            assertTrue(panel.key(GLFW_KEY_ESCAPE))
                            assertEquals(LayoutMode.USE, layout.mode)
                        }
                    } finally { layout.close() }
                }
            } }
        }

    @Test
    fun `accessories variants are four slot horizontal and vertical strips by default in both layouts`() {
        val definition = CompatModuleDefinitions.curiosAccessories
        assertEquals(listOf("horizontal", "vertical"), definition.variants.map { it.id })
        assertEquals(listOf(
            FootprintSpec.Resizable(ModuleGridSize(2, 2), ModuleGridSize(64, 2), ModuleGridSize(2, 2), ModuleGridSize(8, 2)),
            FootprintSpec.Resizable(ModuleGridSize(2, 2), ModuleGridSize(2, 64), ModuleGridSize(2, 2), ModuleGridSize(2, 8)),
        ), definition.variants.map { it.footprint })
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(definition) }.freeze()
        val type = requireNotNull(registry.find(definition.id))
        for (kind in LayoutKind.entries) {
            assertEquals(listOf("horizontal", "vertical"), type.variantsFor(kind).map { it.stableId })
            assertEquals("horizontal", type.defaultVariantFor(kind).stableId)
        }
    }

    @Test
    fun `accessories controls persist per layout but the retired Curios module is not restored as the new module`() {
        val definition = CompatModuleDefinitions.curiosAccessories
        val legacyId = "latticeui_compat:curios_equipment"
        val legacy = ModuleDefinition(legacyId, definition.titleTranslationKey, definition.contexts,
            definition.instances, definition.variants)
        val legacyRegistry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(legacy) }.freeze()
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(definition) }.freeze()
        val storage = directory.resolve("accessories")
        val scope = LayoutEnvironment.singleplayer(directory.resolve("world"))
        val legacyStore = LayoutStore(storage, registry = legacyRegistry)
        legacyStore.open(scope, LayoutKind.BACKPACK).also {
            it.resize(1400, 900)
            it.setMode(LayoutMode.EDIT)
            assertTrue(it.addModule(requireNotNull(legacyRegistry.find(legacyId))) != null)
            assertTrue(legacyStore.saveEdit(it))
        }.close()

        val store = LayoutStore(storage, registry = registry)
        val type = requireNotNull(registry.find(definition.id))
        val setting = CompatModuleDefinitions.curiosRenderControls
        store.open(scope, LayoutKind.BACKPACK).also { layout ->
            layout.resize(1400, 900)
            layout.setMode(LayoutMode.EDIT)
            assertTrue(layout.moduleViews.isEmpty(), "the retired record must not instantiate any accessories module")
            val view = requireNotNull(layout.addModule(type))
            assertTrue(layout.addModule(type) == null, "one aggregate slot area per layout")
            val settings = requireNotNull(store.settingsPort(layout, view.instanceId))
            val revision = requireNotNull(settings.snapshot()).revision
            assertTrue(settings.submit(revision, 1, mapOf(setting.id to false)) is SettingsCommitResult.Applied)
            val exported = store.exportLayout(layout) as LayoutTransferResult.Exported
            val json = Files.readString(exported.path)
            assertTrue(json.contains(setting.id))
            listOf(legacyId, "generation", "tailStart", "scrollAnchor", "cosmetic", "stack").forEach {
                assertFalse(json.contains(it), "presentation preferences must not export old module records or live state: $it")
            }
        }.close()
        store.open(scope, LayoutKind.BACKPACK).also { layout ->
            assertFalse(layout.moduleViews.single().settings[setting])
        }.close()
        store.open(scope, LayoutKind.SHARED_OVERLAY).also { layout ->
            layout.resize(1400, 900)
            layout.setMode(LayoutMode.EDIT)
            assertTrue(requireNotNull(layout.addModule(type)).settings[setting])
            assertTrue(layout.addModule(type) == null, "the shared overlay also has a singleton strip")
        }.close()
    }

    @Test
    fun `bookmark pagination variants list top before bottom and keep the same default in both layouts`() {
        val definition = CompatModuleDefinitions.jeiBookmarks
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(definition) }.freeze()
        val type = requireNotNull(registry.find(definition.id))
        for (kind in LayoutKind.entries) {
            assertEquals(listOf("pages_top", "pages_bottom"), type.variantsFor(kind).map { it.stableId })
            assertEquals("pages_top", type.defaultVariantFor(kind).stableId)
        }
    }

    @Test
    fun `BD view choices survive local reopen but imported layouts require fresh selections`() {
        val storage = CompatModuleDefinitions.bdStorage
        val craft = CompatModuleDefinitions.bdCrafting
        val choice = CompatModuleDefinitions.bdNetwork
        val registry = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(storage)
            register(craft)
        }.freeze()
        val root = directory.resolve("layouts")
        val player = BdPreferences(java.util.UUID.randomUUID())
        val otherPlayer = BdPreferences(java.util.UUID.randomUUID())
        val store = LayoutStore(root, registry = registry)
        val scope = LayoutEnvironment.singleplayer(directory.resolve("world"))
        val layout = store.open(scope, LayoutKind.BACKPACK)
        layout.resize(1400, 900)
        layout.setMode(LayoutMode.EDIT)
        val settings = listOf(storage, storage, craft).map { definition ->
            requireNotNull(layout.addModule(requireNotNull(registry.find(definition.id)))).instanceId
        }.zip(listOf("713852", "980245|latticeui_compat:curios_function|1|i:back", "917524")).toMap()
        assertEquals(null, layout.addModule(requireNotNull(registry.find(craft.id))))
        for ((id, value) in settings) {
            val port = requireNotNull(store.settingsPort(layout, id))
            val first = player.remember("", value)
            assertEquals("", otherPlayer.read(first))
            val local = otherPlayer.remember(first, "409033")
            assertTrue(port.submit(0, 1, mapOf(choice.id to local)) is SettingsCommitResult.Applied)
        }
        val exported = store.exportLayout(layout) as LayoutTransferResult.Exported
        val json = Files.readString(exported.path)
        assertFalse(json.contains("curios_function") || json.contains("409033") ||
            settings.values.any { json.contains(it.substringBefore('|')) })
        layout.close()
        val reopened = LayoutStore(root, registry = registry).open(scope, LayoutKind.BACKPACK)
        assertEquals(settings, reopened.moduleViews.associate { it.instanceId to player.read(it.settings[choice]) })
        assertTrue(reopened.moduleViews.all { otherPlayer.read(it.settings[choice]) == "409033" })
        reopened.close()
        val other = store.open(LayoutEnvironment.singleplayer(directory.resolve("other-world")), LayoutKind.BACKPACK)
        other.resize(1400, 900)
        other.setMode(LayoutMode.EDIT)
        assertTrue(store.importLayout(other, exported.path.fileName.toString()) is LayoutTransferResult.Imported)
        assertEquals(3, other.moduleViews.size)
        assertTrue(other.moduleViews.all { it.settings[choice].isEmpty() })
        other.close()
    }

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
