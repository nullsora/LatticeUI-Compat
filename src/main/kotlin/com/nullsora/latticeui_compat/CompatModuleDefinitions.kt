package com.nullsora.latticeui_compat

import com.nullsora.latticeui.api.FootprintSpec
import com.nullsora.latticeui.api.DisplayVariant
import com.nullsora.latticeui.api.InstancePolicy
import com.nullsora.latticeui.api.ModuleDefinition
import com.nullsora.latticeui.api.SettingSharing
import com.nullsora.latticeui.api.SettingsSchema
import com.nullsora.latticeui.api.StringSetting
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.ModuleGridSize

/** Common display declarations contain no optional-target or Minecraft client types. */
object CompatModuleDefinitions {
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
    )

    val curiosEquipment = ModuleDefinition(
        id = "latticeui_compat:curios_equipment",
        titleTranslationKey = "screen.latticeui_compat.module.curios_equipment",
        contexts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY),
        instances = InstancePolicy.SINGLE,
        variants = listOf(DisplayVariant("default", "screen.latticeui_compat.module.curios_equipment", FootprintSpec.Resizable(
            ModuleGridSize(18, 22), ModuleGridSize(64, 64), ModuleGridSize(2, 2), ModuleGridSize(18, 22),
        ))),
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
    )
}
