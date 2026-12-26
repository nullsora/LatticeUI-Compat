package com.nullsora.latticeui_compat.integration.jei.visibility;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import com.nullsora.latticeui.api.LayoutKind;
import com.nullsora.latticeui.client.host.LatticeInventoryScreen;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.gui.bookmarks.IBookmark;
import mezz.jei.gui.ghost.GhostIngredientDrag;
import mezz.jei.gui.overlay.GuiPropertiesCache;
import mezz.jei.common.util.ImmutableRect2i;
import mezz.jei.gui.overlay.IScreenPropertiesUpdater;
import mezz.jei.gui.overlay.bookmarks.BookmarkDrag;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.IngredientListOverlay;
import mezz.jei.gui.overlay.bookmarks.history.LookupHistoryOverlay;
import mezz.jei.gui.overlay.ingredients.IngredientGridWithNavigation;
import mezz.jei.gui.events.GuiEventHandler;
import mezz.jei.api.runtime.IScreenHelper;
import mezz.jei.common.input.InputPhase;
import mezz.jei.common.input.UserInput;
import mezz.jei.common.input.interaction.IInputInteraction;
import mezz.jei.gui.ghost.GhostIngredientDragManager;
import mezz.jei.gui.ghost.GhostIngredientReturning;
import mezz.jei.gui.input.ClientInputHandler;
import mezz.jei.gui.input.GuiInputController;
import mezz.jei.gui.input.GuiInputScene;
import mezz.jei.gui.input.InputArea;
import mezz.jei.gui.input.IClickableIngredientInternal;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.gui.overlay.ingredients.IIngredientListOverlayContents;
import mezz.jei.common.input.IInputTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import mezz.jei.gui.input.InputCommands;
import mezz.jei.gui.input.ITextInputHandler;
import mezz.jei.gui.overlay.bookmarks.BookmarkDragManager;
import mezz.jei.gui.overlay.bookmarks.BookmarkPreviewTooltipController;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;
import static org.junit.jupiter.api.Assertions.*;

/** Real controller, capture.cancel, preview and ghost list. No GLFW or weave. */
class JeiNativeCancellationTest {
    private static final boolean GRID_FOCUS = "19.76.1.484".equals(GuiInputScene.class.getPackage().getImplementationVersion());

    private static GuiInputScene scene(Object focus, InputArea... areas) throws Exception {
        if (!GRID_FOCUS) return GuiInputScene.class.getConstructor(InputArea[].class).newInstance((Object) areas);
        return GuiInputScene.class.getConstructor(focus.getClass(), InputArea[].class).newInstance(focus, areas);
    }

    @Test void recipeGridRestorationIsBlockedOnlyForAnInstalledHostRequestingHiding() throws Exception {
        if (!GRID_FOCUS) {
            assertThrows(NoSuchMethodException.class, () -> IngredientListOverlay.class.getMethod("captureKeyboardSelection"));
            return;
        }
        var keyboard = Class.forName("mezz.jei.gui.input.focus.GuiKeyboardFocus").getConstructor().newInstance();
        var overlay = allocate(RightEdge.class);
        var grid = new FocusTarget();
        var item = (IElement<?>) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IElement.class},
            (p, m, a) -> { throw new AssertionError(m); });
        var selected = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IClickableIngredientInternal.class},
            (p, m, a) -> { assertEquals("getElement", m.getName()); return item; });
        var contents = Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IIngredientListOverlayContents.class},
            (p, m, a) -> switch (m.getName()) {
                case "getKeyboardFocusedIngredients" -> Stream.of(selected);
                case "selectKeyboardIngredient" -> { assertSame(item, a[0]); yield true; }
                default -> throw new AssertionError(m);
            });
        set(IngredientListOverlay.class, overlay, "keyboardFocus", keyboard);
        set(IngredientListOverlay.class, overlay, "keyboardNavigation", grid);
        set(IngredientListOverlay.class, overlay, "contents", contents);
        var client = allocate(Minecraft.class);
        var old = Minecraft.getInstance();
        try {
            set(Minecraft.class, null, "instance", client);
            // Native return can install a fresh inventory. Only focus is exercised, not a Menu or layout.
            var parent = allocate(LatticeInventoryScreen.class);
            var successor = allocate(LatticeInventoryScreen.class);
            Screen recipes = new Screen(Component.empty()) {}, replacement = new Screen(Component.empty()) {};
            var controller = new GuiInputController(scene(keyboard), new InputCommands(), null, null);
            record Return(Screen installed, LayoutKind active, boolean backpack, boolean shared, boolean restore) {}
            for (var outcome : List.of(
                new Return(parent, LayoutKind.BACKPACK, false, false, true),
                new Return(successor, LayoutKind.BACKPACK, false, false, true),
                new Return(successor, LayoutKind.BACKPACK, true, false, false),
                new Return(parent, LayoutKind.BACKPACK, true, false, false),
                new Return(recipes, null, true, true, true), // Cancelled
                new Return(replacement, null, true, true, true),
                new Return(successor, null, true, true, true), // Not attached
                new Return(replacement, LayoutKind.SHARED_OVERLAY, true, false, true),
                new Return(replacement, LayoutKind.SHARED_OVERLAY, false, true, false))) {
                var installed = outcome.installed();
                var visibility = new JeiHostVisibility(s -> s == client.screen && s == installed ? outcome.active() : null,
                    () -> new JeiVisibilitySettings(outcome.backpack(), outcome.shared()), nullSidebar());
                client.screen = parent;
                var restore = (Runnable) IngredientListOverlay.class.getMethod("captureKeyboardSelection").invoke(overlay);
                client.screen = recipes;
                controller.screenChanged();
                client.screen = installed;
                var original = new FocusTarget();
                installed.setFocused(original);
                if (visibility.allowParentSelection(client.screen)) restore.run();
                if (outcome.restore()) {
                    assertSame(grid, installed.getFocused(), "Keep JEI's own behavior outside hidden hosts");
                    assertTrue(grid.isFocused());
                    controller.screenChanged();
                    assertSame(original, installed.getFocused(), "Native clear restores the suspended parent focus");
                } else {
                    assertSame(original, installed.getFocused(), "Hidden host must not regain JEI grid focus");
                }
                assertFalse(grid.isFocused());
            }
        } finally {
            set(Minecraft.class, null, "instance", old);
        }
    }

    private static NativeJeiSidebar nullSidebar() {
        return new NativeJeiSidebar() {
            public void cancelInput() { fail("No synthetic page transition"); }
            public void clearTransient() { fail("No synthetic page transition"); }
            public void refresh(Screen screen, boolean hidden) { fail("No candidate refresh"); }
        };
    }

    private static final class FocusTarget implements GuiEventListener {
        private boolean focused;
        public boolean isFocused() { return focused; }
        public void setFocused(boolean value) { focused = value; }
    }

    @Test void activeNativeBookmarkDragRestoresVisibilityAndPageButtonsWithoutDroppingOrMoving() throws Exception {
        BookmarkEdge edge = allocate(BookmarkEdge.class);
        edge.cache = new GuiPropertiesCache<>(screen -> null);
        edge.next = true; edge.back = true;
        AtomicBoolean visible = new AtomicBoolean(false);
        IBookmark bookmark = (IBookmark) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IBookmark.class}, (p, m, a) -> {
            if (m.getName().equals("setVisible")) { visible.set((Boolean) a[0]); return null; }
            if (m.getName().equals("isVisible")) return visible.get();
            throw new AssertionError("Cancellation must not query or rewrite bookmark data: " + m);
        });
        BookmarkDrag<?> active = allocate(BookmarkDrag.class);
        set(BookmarkDrag.class, active, "bookmarkOverlay", edge);
        set(BookmarkDrag.class, active, "bookmark", bookmark);
        BookmarkDragManager manager = new BookmarkDragManager(edge);
        set(BookmarkDragManager.class, manager, "bookmarkDrag", active);
        var cancellation = new JeiNativeCancellation(new ClientInputHandler(null, null), manager,
            new BookmarkPreviewTooltipController(null, null), List.of());
        cancellation.clearTransient();
        assertTrue(visible.get());
        assertFalse(edge.next); assertFalse(edge.back);
        assertNull(get(BookmarkDragManager.class, manager, "bookmarkDrag"));
        cancellation.clearTransient(); // Native stop is also safe after the transition has finished.
    }

    @Test void ghostStopNotifiesNativeHandlersAndClearsEveryReturningListEvenWhenOneHandlerThrows() throws Exception {
        AtomicInteger stopped = new AtomicInteger();
        var ghosts = new java.util.ArrayList<GhostIngredientDragManager>();
        for (int index = 0; index < 4; index++) {
            final boolean fail = index == 0;
            IGhostIngredientHandler<?> handler = (IGhostIngredientHandler<?>) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{IGhostIngredientHandler.class}, (p, m, a) -> {
                    if (!m.getName().equals("onComplete")) throw new AssertionError("Not a stop callback: " + m);
                    stopped.incrementAndGet();
                    if (fail) throw new IllegalStateException("External ghost stop callback");
                    return null;
                });
            GhostIngredientDrag<?> active = allocate(GhostIngredientDrag.class);
            set(GhostIngredientDrag.class, active, "handlersData", List.of(new GhostIngredientDrag.HandlerData<>(handler, List.of(), List.of())));
            GhostIngredientDragManager manager = new GhostIngredientDragManager(null, null, null, null);
            set(GhostIngredientDragManager.class, manager, "ghostIngredientDrag", active);
            @SuppressWarnings("unchecked") List<Object> returning = (List<Object>) get(GhostIngredientDragManager.class, manager, "ghostIngredientsReturning");
            returning.add(allocate(GhostIngredientReturning.class));
            ghosts.add(manager);
        }
        var cancellation = new JeiNativeCancellation(new ClientInputHandler(null, null), new BookmarkDragManager(null),
            new BookmarkPreviewTooltipController(null, null), ghosts);
        assertThrows(IllegalStateException.class, cancellation::clearTransient);
        assertEquals(4, stopped.get(), "All four native sidebar/history managers must be retired");
        for (var ghost : ghosts) assertTrue(((List<?>) get(GhostIngredientDragManager.class, ghost, "ghostIngredientsReturning")).isEmpty());
    }

    @Test void sameScreenHideCancelsRealNativeCaptureOnceButNativePageChangeProtectsANewCapture() throws Exception {
        AtomicInteger canceled = new AtomicInteger(), completed = new AtomicInteger(), focus = new AtomicInteger();
        ITextInputHandler editor = (ITextInputHandler) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{ITextInputHandler.class},
            (p, m, a) -> { if (m.getName().equals("clearFocus")) { focus.incrementAndGet(); return null; } throw new AssertionError(m); });
        var resets = new AtomicInteger();
        var controls = (IInputTarget) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IInputTarget.class},
            (p, m, a) -> { if (m.getName().equals("resetInput")) { resets.incrementAndGet(); return null; } throw new AssertionError(m); });
        InputArea area = InputArea.builder("sidebar", (x, y) -> true).controls(controls).build();
        Object keyboard = null;
        if (GRID_FOCUS) {
            keyboard = Class.forName("mezz.jei.gui.input.focus.GuiKeyboardFocus").getConstructor().newInstance();
            GuiEventListener grid = (GuiEventListener) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{GuiEventListener.class},
                (p, m, a) -> { assertEquals("setFocused", m.getName()); assertEquals(false, a[0]); focus.incrementAndGet(); return null; });
            set(keyboard.getClass(), keyboard, "focused", grid);
        }
        GuiInputController controller = new GuiInputController(scene(keyboard, area), new InputCommands(), editor, null);
        ClientInputHandler handler = new ClientInputHandler(controller, null);
        BookmarkPreviewTooltipController preview = new BookmarkPreviewTooltipController(null, null);
        var tooltip = BookmarkPreviewTooltipController.class.getDeclaredField("activeTooltip");
        tooltip.setAccessible(true);
        tooltip.set(preview, allocate(tooltip.getType()));
        var cancellation = new JeiNativeCancellation(handler, new BookmarkDragManager(null), preview, List.of());
        Screen host = new Screen(Component.empty()) {}, recipes = new Screen(Component.empty()) {};
        AtomicReference<Screen> current = new AtomicReference<>(host);
        AtomicReference<JeiVisibilitySettings> settings = new AtomicReference<>(new JeiVisibilitySettings(false, false));
        JeiHostVisibility visibility = new JeiHostVisibility(s -> s == host && s == current.get() ? LayoutKind.BACKPACK : null,
            settings::get, new NativeJeiSidebar() {
                @Override public void cancelInput() { cancellation.cancelInput(); }
                @Override public void clearTransient() { cancellation.clearTransient(); }
                @Override public void refresh(Screen screen, boolean hidden) {}
            });
        visibility.synchronize(host);
        var key = InputConstants.Type.MOUSE.getOrCreate(0);
        if (GRID_FOCUS) set(ClientInputHandler.class, handler, "characterSuppressionKey", key);
        IInputInteraction interaction = new IInputInteraction() {
            @Override public void complete(UserInput input) { completed.incrementAndGet(); }
            @Override public void cancel() { canceled.incrementAndGet(); }
        };
        var captureType = Class.forName("mezz.jei.gui.input.GuiInputController$MouseCapture");
        var capture = captureType.getDeclaredConstructors()[0]; capture.setAccessible(true);
        @SuppressWarnings("unchecked") Map<Object, Object> captures = (Map<Object, Object>) get(GuiInputController.class, controller, "captures");
        // Seed native capture: mousePressed needs a running Minecraft, cancellation/release do not.
        captures.put(key, capture.newInstance(host, interaction, interaction));
        settings.set(new JeiVisibilitySettings(true, false));
        assertNull(visibility.getterProperties(host, "native properties"));
        for (int i = 0; i < 5; i++) visibility.synchronize(host);
        assertEquals(2, canceled.get(), "Both native interaction and ingredient-drag captures cancel");
        assertEquals(1, focus.get());
        assertEquals(1, resets.get());
        if (GRID_FOCUS) {
            assertNull(get(keyboard.getClass(), keyboard, "focused"));
            assertNull(get(ClientInputHandler.class, handler, "characterSuppressionKey"));
        }
        assertFalse(preview.isVisible());
        assertFalse(handler.onGuiMouseReleased(host, new UserInput(key, 0, 0, 0, InputPhase.RELEASE)));
        assertEquals(0, completed.get());

        current.set(recipes);
        handler.onGuiChanged();
        visibility.nativeScreenChanged(); // The compiled TAIL hook is checked separately.
        Object fresh = capture.newInstance(recipes, interaction, null);
        captures.put(key, fresh);
        for (int i = 0; i < 5; i++) assertFalse(visibility.synchronize(recipes));
        assertSame(fresh, captures.get(key), "Do not globally cancel a new native page's capture after old native cleanup");
        assertEquals(2, canceled.get());
    }

    @Test void nativePairRestoresCurrentScreenExclusionsEvenIfOneLayoutCallbackThrows() throws Exception {
        AtomicInteger rightUpdates = new AtomicInteger(), leftUpdates = new AtomicInteger();
        RightEdge right = allocate(RightEdge.class);
        right.cache = new GuiPropertiesCache<>(screen -> null);
        right.changed = () -> { rightUpdates.incrementAndGet(); throw new IllegalStateException("Native layout listener"); };
        BookmarkEdge left = allocate(BookmarkEdge.class);
        left.cache = new GuiPropertiesCache<>(screen -> null);
        left.changed = leftUpdates::incrementAndGet;
        set(IngredientListOverlay.class, right, "contents", nativeGrid());
        set(BookmarkOverlay.class, left, "contents", nativeGrid());
        for (Object overlay : List.of(right, left)) {
            LookupHistoryOverlay history = allocate(LookupHistoryOverlay.class);
            set(LookupHistoryOverlay.class, history, "contents", nativeGrid());
            set(overlay == right ? IngredientListOverlay.class : BookmarkOverlay.class, overlay, "lookupHistoryOverlay", history);
        }
        set(BookmarkOverlay.class, left, "bookmarkDragManager", new BookmarkDragManager(left));
        set(BookmarkOverlay.class, left, "previewTooltipController", new BookmarkPreviewTooltipController(left, null));
        GuiEventHandler gui = allocate(GuiEventHandler.class);
        Screen successor = new Screen(Component.empty()) {};
        var stale = Set.of(new ImmutableRect2i(10, 20, 30, 40));
        for (var cache : List.of(right.cache, left.cache)) cache.createUpdater(() -> {}).updateExclusionAreas(stale).update();
        IScreenHelper helper = (IScreenHelper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IScreenHelper.class},
            (p, m, a) -> {
                assertSame(successor, a[0], "Restore from the successor, not the retired frame");
                return switch (m.getName()) {
                    case "getGuiProperties" -> Optional.empty();
                    case "getGuiExclusionAreas" -> Stream.of(new Rect2i(1, 2, 3, 4));
                    default -> throw new AssertionError(m);
                };
            });
        set(GuiEventHandler.class, gui, "screenHelper", helper);
        set(GuiEventHandler.class, gui, "ingredientListOverlay", right);
        set(GuiEventHandler.class, gui, "bookmarkOverlay", left);
        JeiNativeSidebar456 nativePair = new JeiNativeSidebar456(gui, new ClientInputHandler(null, null));
        assertThrows(IllegalStateException.class, () -> nativePair.restoreVisible(successor));
        assertEquals(1, rightUpdates.get());
        assertEquals(1, leftUpdates.get(), "A callback exception must not skip the other native cache during fail-open restoration");
        for (var cache : List.of(right.cache, left.cache)) assertEquals(Set.of(new ImmutableRect2i(1, 2, 3, 4)), cache.getGuiExclusionAreas());
    }

    private static IngredientGridWithNavigation nativeGrid() throws Exception {
        IngredientGridWithNavigation grid = allocate(IngredientGridWithNavigation.class);
        set(IngredientGridWithNavigation.class, grid, "ghostIngredientDragManager", new GhostIngredientDragManager(null, null, null, null));
        return grid;
    }

    /** Only the otherwise-unused native GUI edge is replaced. BookmarkDrag.stop itself is real. */
    private static final class BookmarkEdge extends BookmarkOverlay {
        GuiPropertiesCache<Screen> cache;
        Runnable changed;
        boolean next, back;
        private BookmarkEdge() { super(null, null, null, null, null, null, null, null, null, null); }
        @Override public void setPageButtonsForcePressed(boolean next, boolean back) { this.next = next; this.back = back; }
        @Override public IScreenPropertiesUpdater getScreenPropertiesUpdater() { return cache.createUpdater(() -> { if (changed != null) changed.run(); }); }
        @Override public void moveBookmark(IBookmark bookmark, int index) { throw new AssertionError("Cancellation must not drop/reorder a bookmark"); }
    }
    private static final class RightEdge extends IngredientListOverlay {
        GuiPropertiesCache<Screen> cache;
        Runnable changed;
        private RightEdge() { super(null, null, null, null, null, null, null, null, null, null, null); }
        @Override public boolean isListDisplayed() { return true; } // Cached visible until next refresh.
        @Override public IScreenPropertiesUpdater getScreenPropertiesUpdater() { return cache.createUpdater(changed); }
    }
    private static void set(Class<?> owner, Object value, String name, Object data) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(value, data);
    }
    private static Object get(Class<?> owner, Object value, String name) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); return field.get(value);
    }
    private static <T> T allocate(Class<T> type) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }
}
