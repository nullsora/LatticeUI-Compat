package com.nullsora.latticeui_compat.integration.backpack.binding;

import com.nullsora.latticeui_compat.integration.InventorySelection;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Function;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import net.neoforged.neoforgespi.language.IModFileInfo;
import org.jetbrains.annotations.Nullable;

/** FML mod metadata truncates the build number needed to qualify the native bridge. */
public record BackpackVersions(@Nullable String sb, @Nullable String sc) {
    public static final String SB_MOD = "sophisticatedbackpacks";
    public static final String SC_MOD = "sophisticatedcore";
    public static final InventorySelection<BackpackVersions> SELECTION =
        new InventorySelection<>(v -> supports(v.sb(), v.sc()));
    private static final Set<BackpackVersions> SUPPORTED = Set.of(
        new BackpackVersions("1.21.1-3.26.13.2214", "1.21.1-1.5.16.2422"),
        new BackpackVersions("1.21.1-3.26.26.2281", "1.21.1-1.5.51.2541"),
        new BackpackVersions("1.21.1-3.26.26.2281", "1.21.1-1.5.52.2544"),
        new BackpackVersions("1.21.1-3.26.26.2281", "1.21.1-1.5.53.2551"),
        new BackpackVersions("1.21.1-3.26.27.2292", "1.21.1-1.5.51.2541"),
        new BackpackVersions("1.21.1-3.26.27.2292", "1.21.1-1.5.52.2544"),
        new BackpackVersions("1.21.1-3.26.27.2292", "1.21.1-1.5.53.2551")
    );

    public static boolean supports(@Nullable String sb, @Nullable String sc) {
        return SUPPORTED.contains(new BackpackVersions(sb, sc));
    }

    public static BackpackVersions installed(Function<String, IModFileInfo> files) {
        return new BackpackVersions(version(files.apply(SB_MOD)), version(files.apply(SC_MOD)));
    }

    private static @Nullable String version(@Nullable IModFileInfo file) {
        if (file == null) return null;
        return readManifest(file.getFile().findResource("META-INF", "MANIFEST.MF"));
    }

    public static @Nullable String readManifest(Path path) {
        try (var stream = Files.newInputStream(path)) {
            return new Manifest(stream).getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
        } catch (IOException unreadable) {
            return null;
        }
    }
}
