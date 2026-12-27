package com.nullsora.latticeui_compat.integration.bd.client;

import dev.compixel.forge.theme.MinecraftColorSchemes;
import dev.compixel.ui.theme.ColorSchemes;

/** Compixel 0.3.4 keeps the Minecraft scheme store Kotlin-internal. */
final class Bd091Bridge {
    private Bd091Bridge() {}

    static ColorSchemes schemes() {
        return MinecraftColorSchemes.INSTANCE.getCurrent();
    }
}
