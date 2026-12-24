package com.nullsora.latticeui_compat;

import com.nullsora.latticeui.api.client.HostGuiRect;
import com.nullsora.latticeui.client.editing.InPlaceDropdown;
import com.nullsora.latticeui.client.editing.ManagementPanel;
import com.nullsora.latticeui.client.rendering.HostAreaProjection;
import com.nullsora.latticeui.client.rendering.ModuleAppearances;
import com.nullsora.latticeui.client.rendering.ModuleDrawingPlan;
import com.nullsora.latticeui.client.rendering.ModuleTitle;
import com.nullsora.latticeui.client.rendering.ModuleTitleBars;
import com.nullsora.latticeui.client.storage.layout.LayoutTransferFailure;
import com.nullsora.latticeui.client.storage.layout.LayoutTransferResult;
import com.nullsora.latticeui.layout.LayoutSession;
import com.nullsora.latticeui.layout.ModuleView;
import com.nullsora.latticeui.layout.UiRect;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.loading.LoadingModList;
import org.lwjgl.glfw.GLFW;
import sun.misc.Unsafe;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** JVM-public panel boundary, without widening core's Kotlin internal API or invoking private edits. */
public final class GridEditingPanelFixture implements AutoCloseable {
    private static final int WIDTH = 1400;
    private static final int HEIGHT = 900;
    private final LayoutSession layout;
    private final ManagementPanel panel;

    public GridEditingPanelFixture(LayoutSession layout, Function1<String, Boolean> save) {
        this.layout = layout;
        FontSet fonts = new FontSet(new TextureManager(ResourceManager.Empty.INSTANCE), ResourceLocation.withDefaultNamespace("default"));
        Font font = new Font(ignored -> fonts, false);
        panel = new ManagementPanel(layout, () -> Unit.INSTANCE, () -> Unit.INSTANCE, () -> Unit.INSTANCE,
            layout::resetToDefaultLayout, System::currentTimeMillis, () -> null, Collections::emptyList,
            () -> new LayoutTransferResult.Failed(LayoutTransferFailure.NO_SESSION),
            ignored -> new LayoutTransferResult.Failed(LayoutTransferFailure.NO_SESSION), ignored -> false,
            (id, hidden) -> false, null, () -> true, () -> Unit.INSTANCE,
             (text, width) -> 96, save, () -> font, Collections::emptyMap, layout::getModuleTypes, ignored -> true,
             null, ignored -> 0, ignored -> false, layout::addModule,
             ignored -> { throw new AssertionError("The in-place editor does not plan module additions"); }, null,
             () -> true, ignored -> Unit.INSTANCE);
    }

    private ModuleTitle revealTitle(ModuleView target) {
        panel.syncGeometry(WIDTH, HEIGHT);
        UiRect content = Objects.requireNonNull(target.getContentBounds());
        UiRect viewport = new UiRect(0.0, 0.0, WIDTH, HEIGHT);
        var titles = ModuleTitleBars.INSTANCE.project(layout.getVisibleModuleViews(), viewport, List.of(),
            content.getLeft() + 2, content.getTop() + 2, true, null, null, null, null, null);
        ModuleTitle reveal = titles.getTitles().stream().filter(title -> title.getInstanceId().equals(target.getInstanceId()))
            .findFirst().orElseThrow();
        double x = reveal.getBounds().getLeft() + 2;
        double y = reveal.getBounds().getTop() + 2;
        return Objects.requireNonNull(ModuleTitleBars.INSTANCE.project(layout.getVisibleModuleViews(), viewport,
            List.of(), x, y, true, null, null, titles.getHover(), null, null).titleAt(x, y));
    }

    public void drag(ModuleView target, double dx, double dy, Runnable preview) {
        ModuleTitle title = revealTitle(target);
        double x = title.getBounds().getLeft() + 2;
        double y = title.getBounds().getTop() + 2;
        int left = GLFW.GLFW_MOUSE_BUTTON_LEFT;
        assertTrue(panel.pressTitle(title, x, y, left));
        assertTrue(panel.mouseDragged(x + dx, y + dy, left));
        preview.run();
        assertTrue(panel.mouseReleased(x + dx, y + dy, left, null));
    }

    public void select(ModuleView target) {
        ModuleTitle title = revealTitle(target);
        double x = title.getBounds().getLeft() + 2;
        double y = title.getBounds().getTop() + 2;
        int right = GLFW.GLFW_MOUSE_BUTTON_RIGHT;
        assertTrue(panel.pressTitle(title, x, y, right));
        assertTrue(panel.mouseReleased(x, y, right, title));
        assertTrue(panel.getModulePanelOpen());
        rebuild();
    }

    public void rebuild() { panel.rebuild(WIDTH, HEIGHT, 0, null, button -> button); }
    public List<HostGuiRect> disclosedAreas() {
        var views = layout.getVisibleModuleViews();
        var plan = ModuleDrawingPlan.Companion.create(views, ModuleAppearances.INSTANCE.getSnapshot(), List.of());
        return HostAreaProjection.INSTANCE.project(WIDTH, HEIGHT, views, plan, List.of(), null, true);
    }
    public List<AbstractWidget> widgets() { return panel.getInPlaceWidgets(); }
    public List<AbstractWidget> choiceFields() { return widgets().stream().filter(widget -> widget instanceof InPlaceDropdown.Field).toList(); }
    public List<AbstractWidget> choiceItems() { return widgets().stream().filter(widget -> widget instanceof InPlaceDropdown.Item).toList(); }
    public Component tooltip(AbstractWidget widget) { return panel.inPlaceTooltip(widget.getX() + 1.0, widget.getY() + 1.0); }
    public boolean key(int key) { return panel.keyPressed(key, 0, 0); }

    public void click(AbstractWidget widget) {
        assertTrue(widget.visible && widget.active);
        assertTrue(panel.mouseClicked(widget.getX() + 1.0, widget.getY() + 1.0, 0));
        assertTrue(panel.mouseReleased(widget.getX() + 1.0, widget.getY() + 1.0, 0));
    }

    public void enter(EditBox box, String value) {
        box.setValue(value);
        box.setFocused(true);
        assertTrue(key(GLFW.GLFW_KEY_ENTER));
    }

    @Override public void close() { panel.close(true); }

    private static final class SilentSoundManager extends SoundManager {
        private SilentSoundManager() { super(null); }
        @Override public void play(SoundInstance sound) {}
    }

    /** Only font/audio/native singleton setup is substituted; the panel, input and files are real. */
    public static synchronized <T> T withNativeWidgets(Supplier<T> action) throws Exception {
        if (LoadingModList.get() == null) LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Collections.emptyMap());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        Minecraft client = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        Field sound = Minecraft.class.getDeclaredField("soundManager");
        sound.setAccessible(true);
        sound.set(client, unsafe.allocateInstance(SilentSoundManager.class));
        Field instance = Minecraft.class.getDeclaredField("instance");
        instance.setAccessible(true);
        Object previous = instance.get(null);
        instance.set(null, client);
        try { return action.get(); } finally { instance.set(null, previous); }
    }
}
