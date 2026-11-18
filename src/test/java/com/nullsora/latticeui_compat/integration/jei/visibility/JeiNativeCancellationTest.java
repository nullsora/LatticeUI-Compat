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

/** Real .456 controller, capture.cancel, preview and ghost list. No GLFW/Minecraft instance or weave. */
class JeiNativeCancellationTest {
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
        GuiInputController controller = new GuiInputController(new GuiInputScene(), new InputCommands(), editor, null);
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
