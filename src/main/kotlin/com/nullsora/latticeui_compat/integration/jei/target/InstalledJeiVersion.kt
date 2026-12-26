package com.nullsora.latticeui_compat.integration.jei.target

import net.neoforged.fml.ModList

internal fun installedJeiVersion(): String =
    ModList.get().getModContainerById("jei").map { it.modInfo.version.toString() }.orElse("missing")
