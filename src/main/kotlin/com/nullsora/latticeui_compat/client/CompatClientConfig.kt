package com.nullsora.latticeui_compat.client

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilitySettings
import net.neoforged.neoforge.common.ModConfigSpec

/** Common-safe declaration. Merely registering CLIENT config must not load Minecraft or JEI. */
object CompatClientConfig {
    private val builder = ModConfigSpec.Builder().translation("latticeui_compat.configuration.jei").push("jei")
    @JvmField val HIDE_IN_BACKPACK: ModConfigSpec.BooleanValue = builder
        .comment("Hide native JEI sidebars only in an active LatticeUI backpack. False preserves JEI's own behavior.")
        .translation("latticeui_compat.configuration.jei.hideInBackpack").define("hideInBackpack", false)
    @JvmField val HIDE_IN_SHARED_OVERLAY: ModConfigSpec.BooleanValue = builder
        .comment("Hide native JEI sidebars only while the current LatticeUI shared overlay is enabled. False preserves JEI's own behavior.")
        .translation("latticeui_compat.configuration.jei.hideInSharedOverlay").define("hideInSharedOverlay", false)
    @JvmField val SPEC: ModConfigSpec = builder.pop().build()
    internal fun visibility(): JeiVisibilitySettings = if (!SPEC.isLoaded) JeiVisibilitySettings()
        else JeiVisibilitySettings(HIDE_IN_BACKPACK.get(), HIDE_IN_SHARED_OVERLAY.get())
}
