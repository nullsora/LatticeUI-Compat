package com.nullsora.latticeui_compat.integration;

import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions;
import com.nullsora.latticeui_compat.integration.curios.binding.CuriosVersions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryVersionsTest {
    private static final String OLD_SB = "1.21.1-3.26.13.2214";
    private static final String OLD_SC = "1.21.1-1.5.16.2422";
    private static final String SB_26 = "1.21.1-3.26.26.2281";
    private static final String SB_27 = "1.21.1-3.26.27.2292";
    private static final String SC_51 = "1.21.1-1.5.51.2541";
    private static final String SC_52 = "1.21.1-1.5.52.2544";
    private static final String SC_53 = "1.21.1-1.5.53.2551";

    @Test
    void curiosRequiresTheExactFmlVersionIncludingMinecraft() {
        assertTrue(CuriosVersions.supports("9.5.1+1.21.1"));
        assertTrue(CuriosVersions.supports("9.6.0+1.21.1"));
        assertTrue(CuriosVersions.supports("9.6.1+1.21.1"));
        assertFalse(CuriosVersions.supports(null));
        assertFalse(CuriosVersions.supports(""));
        assertFalse(CuriosVersions.supports("9.6.1"));
        assertFalse(CuriosVersions.supports("9.6.1+1.21"));
        assertFalse(CuriosVersions.supports("9.6.2+1.21.1"));
    }

    @Test
    void backpackRequiresAnExactPairOfDistributionBuilds() {
        assertTrue(BackpackVersions.supports(OLD_SB, OLD_SC));
        assertTrue(BackpackVersions.supports(SB_26, SC_51));
        assertTrue(BackpackVersions.supports(SB_26, SC_52));
        assertTrue(BackpackVersions.supports(SB_26, SC_53));
        assertTrue(BackpackVersions.supports(SB_27, SC_51));
        assertTrue(BackpackVersions.supports(SB_27, SC_52));
        assertTrue(BackpackVersions.supports(SB_27, SC_53));
        assertFalse(BackpackVersions.supports(OLD_SB, SC_53));
        assertFalse(BackpackVersions.supports(SB_26, OLD_SC));
        assertFalse(BackpackVersions.supports(null, SC_53));
        assertFalse(BackpackVersions.supports(SB_27, null));
        assertFalse(BackpackVersions.supports("", ""));
        assertFalse(BackpackVersions.supports("3.26.27.2292", SC_53));
        assertFalse(BackpackVersions.supports("1.21.1-3.26.27", SC_53));
        assertFalse(BackpackVersions.supports(SB_27, "1.21.1-1.5.53"));
        assertFalse(BackpackVersions.supports("1.21.1-3.26.27.2293", SC_53));
        assertFalse(BackpackVersions.supports(SB_27, "1.21.1-1.5.54.2552"));
    }

    @Test
    void onlyReadableMainImplementationVersionsCanSelectTheBridge(@TempDir Path dir) throws IOException {
        var sb = dir.resolve("SB.MF");
        var sc = dir.resolve("SC.MF");
        Files.writeString(sb, "Manifest-Version: 1.0\nImplementation-Version: 1.21.1-3.26.27.2292\n\n");
        Files.writeString(sc, "Manifest-Version: 1.0\nImplementation-Version: 1.21.1-1.5.53.2551\n\n");
        assertTrue(BackpackVersions.supports(BackpackVersions.readManifest(sb), BackpackVersions.readManifest(sc)));
        Files.writeString(sc, "Manifest-Version: 1.0\nSpecification-Version: 1.21.1-1.5.53.2551\n\n");
        assertNull(BackpackVersions.readManifest(sc));
        assertFalse(BackpackVersions.supports(SB_27, BackpackVersions.readManifest(sc)));
        Files.writeString(sc, "Manifest-Version: 1.0\nImplementation-Version: 1.21.1-1.5.53.2551\nbad header\n");
        assertThrows(IOException.class, () -> BackpackVersions.readManifest(sc));
        Files.delete(sb);
        assertThrows(IOException.class, () -> BackpackVersions.readManifest(sb));
    }

    @Test
    void runtimeRequiresTheSameSupportedVersionsSelectedForMixins() {
        var curios = new InventorySelection<>(CuriosVersions::supports);
        var backpack = new InventorySelection<BackpackVersions>(v -> BackpackVersions.supports(v.sb(), v.sc()));
        assertFalse(curios.matches("9.6.1+1.21.1"));
        assertFalse(backpack.select(new BackpackVersions(OLD_SB, SC_52)));
        assertFalse(backpack.matches(new BackpackVersions(OLD_SB, SC_52)));
        assertFalse(backpack.matches(new BackpackVersions(SB_27, SC_52)));
        assertTrue(curios.select("9.6.1+1.21.1"));
        assertTrue(backpack.select(new BackpackVersions(SB_27, SC_52)));
        assertFalse(curios.matches("9.6.0+1.21.1"));
        assertFalse(curios.matches(null));
        assertFalse(backpack.matches(new BackpackVersions(SB_26, SC_52)));
        assertFalse(backpack.matches(new BackpackVersions(SB_27, SC_53)));
        assertTrue(curios.matches("9.6.1+1.21.1"));
        assertTrue(backpack.matches(new BackpackVersions(SB_27, SC_52)));
    }

    @Test
    void nativeHooksRequireSuccessfulRegistrationOfTheSelectedBuild() {
        var selection = new InventorySelection<BackpackVersions>(v -> BackpackVersions.supports(v.sb(), v.sc()));
        var selected = new BackpackVersions(SB_27, SC_53);
        assertTrue(selection.select(selected));
        assertFalse(selection.registered(), "metadata rejection never calls register");
        assertFalse(selection.register(new BackpackVersions(SB_26, SC_53), () -> {
            throw new AssertionError("mismatched runtime must not enter the adapter");
        }));
        assertFalse(selection.registered());
        assertThrows(IllegalStateException.class, () -> selection.register(selected, () -> {
            assertFalse(selection.registered());
            throw new IllegalStateException("incomplete registration");
        }));
        assertFalse(selection.registered());
        assertTrue(selection.register(selected, () -> assertFalse(selection.registered())));
        assertTrue(selection.registered());
    }
}
