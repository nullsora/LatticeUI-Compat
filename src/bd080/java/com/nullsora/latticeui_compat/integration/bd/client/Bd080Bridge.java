package com.nullsora.latticeui_compat.integration.bd.client;

import com.wintercogs.beyonddimensions.client.ui.kit.BdPixelIcon;
import dev.compixel.forge.theme.ColorSchemes;
import dev.compixel.ui.theme.Schemes;

/** Narrow JVM bridge to the Kotlin-internal BD 0.8.0 icon runs and Compixel 0.1.12 scheme store. */
final class Bd080Bridge {
    private Bd080Bridge() {}

    static Schemes schemes() {
        return ColorSchemes.INSTANCE.getCurrent();
    }

    static BdGlyph glyph(BdPixelIcon icon) {
        int[] runs = icon.getRuns$com_wintercogs_beyonddimensions_beyonddimensions_1_21_1_neoforge();
        return new BdGlyph(icon.getWidth(), icon.getHeight(), runs);
    }
}
