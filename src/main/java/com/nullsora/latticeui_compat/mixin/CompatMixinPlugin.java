package com.nullsora.latticeui_compat.mixin;

import com.nullsora.latticeui_compat.integration.curios.binding.CuriosVersions;
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSourceHooks;
import com.nullsora.latticeui_compat.integration.jei.target.JeiVersion;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityContract;
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityWeave;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** No Kotlin, Minecraft or JEI class linking on the early Mixin loading path. */
public final class CompatMixinPlugin implements IMixinConfigPlugin {
    private JeiVersion selected;
    private boolean curiosSelected;
    @Override public void onLoad(String mixinPackage) {
        curiosSelected = CuriosVersions.SELECTION.select(curiosVersion());
        try {
            if (FMLLoader.getDist() != Dist.CLIENT || FMLLoader.getLoadingModList() == null) return;
            var file = FMLLoader.getLoadingModList().getModFileById("jei");
            if (file == null) return;
            String version = file.getMods().stream().filter(m -> m.getModId().equals("jei"))
                .map(m -> m.getVersion().toString()).findFirst().orElse(null);
            if (JeiVisibilityContract.eligible(true, version, name -> {
                try { return Files.readAllBytes(file.getFile().findResource(name + ".class")); }
                catch (Exception failure) { return null; }
            })) selected = JeiVersion.select(version);
            else JeiVisibilityWeave.fail("Unsupported JEI version or incomplete original signature group: " + version);
        } catch (RuntimeException | LinkageError failure) {
            JeiVisibilityWeave.fail("Early loader metadata unavailable: " + failure);
        } finally { JeiVisibilityWeave.select(selected); }
    }
    private static String curiosVersion() {
        try {
            if (FMLLoader.getLoadingModList() == null) return null;
            var curios = FMLLoader.getLoadingModList().getModFileById("curios");
            return curios == null ? null : curios.getMods().stream().filter(m -> m.getModId().equals("curios"))
                .map(m -> m.getVersion().toString()).findFirst().orElse(null);
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }
    @Override public List<String> getMixins() {
        var mixins = new ArrayList<String>();
        if (selected != null) mixins.addAll(JeiVisibilityContract.MIXINS);
        if (selected == JeiVersion.V484) mixins.add("JeiRecipesGuiMixin");
        if (curiosSelected) mixins.addAll(List.of("CuriosSourceHandlerMixin", "CuriosSourceShrinkMixin", "CuriosSourceReplaceMixin",
            "CuriosStacksObservation", "CuriosAttachmentObservation", "CuriosActiveStatesMixin"));
        return mixins;
    }
    private static boolean curiosMixin(String name) { return name.startsWith("com.nullsora.latticeui_compat.mixin.Curios"); }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return curiosMixin(mixinClassName) ? curiosSelected : selected != null;
    }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        if (curiosMixin(mixin)) return;
        if (!JeiVisibilityContract.validOriginal(node, selected)) JeiVisibilityWeave.fail("Transformed target signature changed: " + target);
    }
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        if (!curiosMixin(mixin)) {
            JeiVisibilityWeave.check(node);
        } else if (mixin.endsWith("CuriosActiveStatesMixin") && calls(node, "set", "$beforeDeactivate") == 1) {
            CuriosSourceHooks.applied(CuriosSourceHooks.ACTIVE);
        } else if (mixin.endsWith("CuriosSourceHandlerMixin") &&
            calls(node, "setStackInSlot", "$beforeSet") == 1 && calls(node, "insertItem", "$beforeInsert") == 2 &&
            calls(node, "extractItem", "$beforeExtract") == 2 && calls(node, "setSize", "$beforeSizeReset") == 1) {
            CuriosSourceHooks.applied(CuriosSourceHooks.MUTATIONS);
        } else if (mixin.endsWith("CuriosSourceShrinkMixin")) {
            if (calls(node, "grow", "$beforeGrow") == 1 && calls(node, "shrink", "$beforeShrink") == 1)
                CuriosSourceHooks.applied(CuriosSourceHooks.RESIZE);
            if (calls(node, "extractItem", "$guardExtraction") == 1)
                CuriosSourceHooks.applied(CuriosSourceHooks.EXTRACTION);
        } else if (mixin.endsWith("CuriosSourceReplaceMixin") &&
            calls(node, "reset", "$beforeReset") == 1 && calls(node, "setCurios", "$beforeReplacement") == 1) {
            CuriosSourceHooks.applied(CuriosSourceHooks.REPLACEMENT);
        }
    }
    private static int calls(ClassNode node, String methodName, String callbackName) {
        int count = 0;
        for (var method : node.methods) {
            if (!method.name.equals(methodName)) continue;
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(node.name) && call.name.endsWith(callbackName)) count++;
            }
        }
        return count;
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
}
