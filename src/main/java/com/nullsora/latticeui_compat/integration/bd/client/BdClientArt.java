package com.nullsora.latticeui_compat.integration.bd.client;

import com.wintercogs.beyonddimensions.client.ui.kit.BdPixelIcon;
import dev.compixel.forge.theme.ColorSchemes;
import dev.compixel.ui.theme.Schemes;
import net.minecraft.client.gui.GuiGraphics;

/** Narrow JVM bridge to the Kotlin-internal BD 0.8.0 icon runs and Compixel 0.1.12 scheme store. */
final class BdClientArt {
    private BdClientArt() {}

    static Schemes schemes() {
        return ColorSchemes.INSTANCE.getCurrent();
    }

    static void draw(GuiGraphics gui, BdPixelIcon icon, int x, int centerY, int color) {
        int[] runs = icon.getRuns$com_wintercogs_beyonddimensions_beyonddimensions_1_21_1_neoforge();
        int y = centerY - icon.getHeight() / 2;
        for (int i = 0; i < runs.length; i += 4) {
            int left = x + runs[i];
            int top = y + runs[i + 1];
            gui.fill(left, top, left + runs[i + 2], top + runs[i + 3], color);
        }
    }
}
