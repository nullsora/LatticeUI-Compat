package com.nullsora.latticeui_compat.integration.bd.shared

import net.neoforged.fml.ModList

/** Resolve the pair before linking either generation of the optional SDKs. */
enum class BdVersion(val bd: String, val compixel: String) {
    V080("0.8.0", "0.1.12"),
    V091("0.9.1", "0.3.4");

    companion object {
        internal fun select(bd: String?, compixel: String?): BdVersion? =
            entries.firstOrNull { it.bd == bd && it.compixel == compixel }

        internal fun versionOf(id: String): String? =
            ModList.get().getModContainerById(id).orElse(null)?.modInfo?.version?.toString()

        @JvmStatic
        fun installed(): BdVersion? = select(versionOf(BD_MOD), versionOf(COMPIXEL_MOD))
    }
}
