package com.nullsora.latticeui_compat.integration.backpack.binding;

import java.io.IOException;
import java.nio.file.Files;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModFileInfo;
import org.jetbrains.annotations.Nullable;

/** FML mod metadata truncates the build number needed to qualify the native bridge. */
public final class BackpackVersions {
    public static final String SB_MOD = "sophisticatedbackpacks";
    public static final String SC_MOD = "sophisticatedcore";
    public static final String SB = "1.21.1-3.26.13.2214";
    public static final String SC = "1.21.1-1.5.16.2422";

    private BackpackVersions() {}

    public static @Nullable String installed(ModList mods, String id) throws IOException {
        return installed(mods.getModFileById(id));
    }

    public static @Nullable String installed(@Nullable IModFileInfo file) throws IOException {
        if (file == null) return null;
        try (var stream = Files.newInputStream(file.getFile().findResource("META-INF", "MANIFEST.MF"))) {
            return new Manifest(stream).getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
        }
    }
}
