package com.nullsora.latticeui_compat

import com.nullsora.latticeui.api.FootprintSpec
import com.nullsora.latticeui.api.BooleanSetting
import com.nullsora.latticeui.api.DisplayVariant
import com.nullsora.latticeui.api.InstancePolicy
import com.nullsora.latticeui.api.ModuleDefinition
import com.nullsora.latticeui.api.SettingSharing
import com.nullsora.latticeui.api.SettingsSchema
import com.nullsora.latticeui.api.StringSetting
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.ModuleGridSize
import com.nullsora.latticeui.api.ModuleTitleDisplay
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_MODULE_ID
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_VIEWPORT
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.bd.shared.BD_STORAGE
import com.nullsora.latticeui_compat.integration.bd.shared.BD_CRAFT

/** Common display declarations contain no optional-target or Minecraft client types. */
object CompatModuleDefinitions {
    val bdNetwork = StringSetting("network", "", 4096, SettingSharing.LOCAL_DISPLAY)

    private fun terminal(id: String, policy: InstancePolicy, footprint: FootprintSpec) = ModuleDefinition(
        id = id,
        titleTranslationKey = "screen.latticeui_compat.module.${id.substringAfter(':')}",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = policy,
        variants = listOf(DisplayVariant("default", "screen.latticeui_compat.bd.default", footprint)),
        settings = SettingsSchema(1, listOf(bdNetwork)),
        supportsHoverTitle = true,
    )

    val bdStorage = terminal(BD_STORAGE, InstancePolicy.MULTIPLE, FootprintSpec.Resizable(
        ModuleGridSize(20, 14), ModuleGridSize(64, 64), ModuleGridSize(2, 2), ModuleGridSize(22, 18)))
    val bdCrafting = terminal(BD_CRAFT, InstancePolicy.SINGLE, FootprintSpec.Fixed(ModuleGridSize(14, 10)))

    val carriedBackpack = ModuleDefinition(
        id = BACKPACK_MODULE_ID,
        titleTranslationKey = "screen.latticeui_compat.module.carried_backpack",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = InstancePolicy.MULTIPLE,
        variants = listOf(DisplayVariant(BACKPACK_VIEWPORT, "screen.latticeui_compat.backpack.variant.scrolling",
            FootprintSpec.Resizable(ModuleGridSize(13, 6), ModuleGridSize(33, 20),
                ModuleGridSize(2, 2), ModuleGridSize(23, 10)))),
        supportsHoverTitle = true,
        carried = true,
    )

    val jeiQuery = StringSetting("query", "", 1024, SettingSharing.SHARED_DISPLAY)

    val jeiBrowser = ModuleDefinition(
        id = "latticeui_compat:jei_browser",
        titleTranslationKey = "screen.latticeui_compat.module.jei_browser",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = InstancePolicy.MULTIPLE,
        variants = listOf("compact_top", "compact_bottom", "roomy_top", "roomy_bottom").map { id ->
            DisplayVariant(id, "screen.latticeui_compat.jei_browser.variant.$id", FootprintSpec.Resizable(
                ModuleGridSize(8, 8), ModuleGridSize(64, 64), ModuleGridSize(2, 2), ModuleGridSize(18, 16),
            ))
        },
        defaultVariantId = "compact_top",
        settings = SettingsSchema(1, listOf(jeiQuery)),
        supportsHoverTitle = true,
        defaultTitleDisplay = ModuleTitleDisplay.ON_HOVER,
    )

    val curiosRenderControls = BooleanSetting("show_render_controls", true, SettingSharing.SHARED_DISPLAY)

    val curiosAccessories = ModuleDefinition(
        id = ACCESSORIES_ID,
        titleTranslationKey = "screen.latticeui_compat.module.curios_accessories",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = InstancePolicy.SINGLE,
        variants = listOf(
            DisplayVariant("horizontal", "screen.latticeui_compat.curios.variant.horizontal", FootprintSpec.Resizable(
                ModuleGridSize(2, 2), ModuleGridSize(64, 2), ModuleGridSize(2, 2), ModuleGridSize(8, 2),
            )),
            DisplayVariant("vertical", "screen.latticeui_compat.curios.variant.vertical", FootprintSpec.Resizable(
                ModuleGridSize(2, 2), ModuleGridSize(2, 64), ModuleGridSize(2, 2), ModuleGridSize(2, 8),
            )),
        ),
        defaultVariantId = "horizontal",
        settings = SettingsSchema(1, listOf(curiosRenderControls)),
        supportsHoverTitle = true,
        defaultTitleDisplay = ModuleTitleDisplay.ON_HOVER,
    )

    val jeiBookmarks = ModuleDefinition(
        id = "latticeui_compat:jei_bookmarks",
        titleTranslationKey = "screen.latticeui_compat.module.jei_bookmarks",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = InstancePolicy.SINGLE,
        variants = listOf("pages_top", "pages_bottom").map { id ->
            DisplayVariant(id, "screen.latticeui_compat.jei_bookmarks.variant.$id", FootprintSpec.Resizable(
                ModuleGridSize(8, 8), ModuleGridSize(64, 64), ModuleGridSize(2, 2), ModuleGridSize(18, 16),
            ))
        },
        defaultVariantId = "pages_top",
        supportsHoverTitle = true,
        defaultTitleDisplay = ModuleTitleDisplay.ON_HOVER,
    )
}
