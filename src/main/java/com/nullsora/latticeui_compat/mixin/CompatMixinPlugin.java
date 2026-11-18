package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityContract;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityWeave;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** No Kotlin, Minecraft or JEI class linking on the early Mixin loading path. */
public final class CompatMixinPlugin implements IMixinConfigPlugin {
    private boolean selected;
    @Override public void onLoad(String mixinPackage) {
        try {
            if (FMLLoader.getDist() != Dist.CLIENT || FMLLoader.getLoadingModList() == null) return;
            var file = FMLLoader.getLoadingModList().getModFileById("jei");
            if (file == null) return;
            String version = file.getMods().stream().filter(m -> m.getModId().equals("jei"))
                .map(m -> m.getVersion().toString()).findFirst().orElse(null);
            selected = JeiVisibilityContract.eligible(true, version, name -> {
                try { return Files.readAllBytes(file.getFile().findResource(name + ".class")); }
                catch (Exception failure) { return null; }
            });
            if (!selected) JeiVisibilityWeave.fail("Unsupported JEI version or incomplete original signature group: " + version);
        } catch (RuntimeException | LinkageError failure) {
            JeiVisibilityWeave.fail("Early loader metadata unavailable: " + failure);
        } finally { JeiVisibilityWeave.select(selected); }
    }
    @Override public List<String> getMixins() { return selected ? JeiVisibilityContract.MIXINS : List.of(); }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return selected; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        if (!JeiVisibilityContract.validOriginal(node)) JeiVisibilityWeave.fail("Transformed target signature changed: " + target);
    }
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) { JeiVisibilityWeave.check(node); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
}
