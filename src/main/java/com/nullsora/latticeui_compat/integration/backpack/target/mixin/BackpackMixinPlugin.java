package com.nullsora.latticeui_compat.integration.backpack.target.mixin;

import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackVersions;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Select the fixed native bridge without linking Kotlin, client, or optional target classes. */
public final class BackpackMixinPlugin implements IMixinConfigPlugin {
    private boolean selected;

    @Override public void onLoad(String mixinPackage) {
        var mods = FMLLoader.getLoadingModList();
        if (mods == null) return;
        try {
            selected = BackpackVersions.SB.equals(BackpackVersions.installed(mods.getModFileById(BackpackVersions.SB_MOD)))
                && BackpackVersions.SC.equals(BackpackVersions.installed(mods.getModFileById(BackpackVersions.SC_MOD)));
        } catch (IOException | RuntimeException | LinkageError ignored) {
            // Runtime registration reports the unreadable or incompatible distribution.
        }
    }

    @Override public List<String> getMixins() {
        if (!selected) return List.of();
        var mixins = new java.util.ArrayList<>(List.of("BackpackNativeMenusMixin", "BackpackSortBatchMixin", "BackpackSortTrackerMixin"));
        if (FMLLoader.getDist() == Dist.CLIENT) mixins.add("BackpackStashSignMixin");
        return mixins;
    }

    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return selected; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
