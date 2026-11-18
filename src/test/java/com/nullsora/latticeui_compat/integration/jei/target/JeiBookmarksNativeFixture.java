package com.nullsora.latticeui_compat.integration.jei.target;

import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.util.ArrayList;
import java.util.List;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import mezz.jei.api.helpers.ICodecHelper;
import mezz.jei.api.helpers.IJeiHelpers;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiKeyMapping;
import mezz.jei.api.runtime.IJeiKeyMappings;
import mezz.jei.api.runtime.IRecipesGui;
import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientConfigs;
import mezz.jei.common.config.IClientConfig;
import mezz.jei.common.config.BookmarkAddPosition;
import net.mezzdev.config.api.value.IConfigValue;
import mezz.jei.common.ingredients.TypedIngredient;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.gui.bookmarks.BookmarkFactory;
import mezz.jei.gui.bookmarks.BookmarkManager;
import mezz.jei.gui.bookmarks.IngredientBookmark;
import mezz.jei.gui.bookmarks.IBookmark;
import mezz.jei.gui.bookmarks.RecipeBookmark;
import mezz.jei.gui.config.IBookmarkConfig;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.library.runtime.JeiRuntime;
import mezz.jei.library.focus.FocusFactory;
import net.minecraft.network.chat.Component;
import net.minecraft.core.RegistryAccess;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.resources.ResourceLocation;
import sun.misc.Unsafe;

/** Real JEI data objects; only the unused GUI/configuration edge is headless. */
public final class JeiBookmarksNativeFixture {
    private record NativeRecipe(ResourceLocation id) {}

    public record PageCall(IRecipeCategory<?> category, List<?> recipes) {}
    public record DrawCall(String ingredient, int x, int y) {}
    public record IconCall(float x, float y, float z, float scaleX, float scaleY) {}
    record RichMarker(String value) implements TooltipComponent {}
    public record TooltipCall(String ingredient, Item.TooltipContext context, Player player, TooltipFlag flag) {}
    static final class RendererEdge {
        Runnable afterRender = () -> {};
        Runnable afterLabel = () -> {};
    }
    public static final class ConfigEdge {
        public boolean front = true;
        final IClientConfig client;
        ConfigEdge() {
            IConfigValue<?> position = (IConfigValue<?>) Proxy.newProxyInstance(IConfigValue.class.getClassLoader(), new Class<?>[] { IConfigValue.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("get")) return front ? BookmarkAddPosition.FRONT : BookmarkAddPosition.END;
                    throw new AssertionError("Unexpected configuration value SDK call: " + method);
                });
            client = (IClientConfig) Proxy.newProxyInstance(IClientConfig.class.getClassLoader(), new Class<?>[] { IClientConfig.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("bookmarkAddPosition")) return position;
                    throw new AssertionError("Unexpected JEI client configuration call: " + method);
                });
        }
    }
    public static final class KeyEdge {
        public int bookmark = 66;
        public boolean modifiersActive = true;
        IJeiKeyMapping mapping(int key, boolean bookmarkBinding) {
            return (IJeiKeyMapping) Proxy.newProxyInstance(IJeiKeyMapping.class.getClassLoader(), new Class<?>[] { IJeiKeyMapping.class },
                (proxy, method, args) -> {
                    if (!method.getName().equals("isActiveAndMatches")) throw new AssertionError("Unexpected key SDK call: " + method);
                    return modifiersActive && ((InputConstants.Key) args[0]).getValue() == (bookmarkBinding ? bookmark : key);
                });
        }
    }
    public record NativeData(IJeiRuntime runtime, BookmarkList list, List<String> events, List<List<IBookmark>> saves, List<PageCall> pages, KeyEdge keys, List<DrawCall> draws, List<IconCall> icons, ConfigEdge config, List<TooltipCall> tooltips, List<IFocus<?>> focuses, RendererEdge renderer) {}

    static final class UnknownBookmarkList extends BookmarkList {
        int reads;
        UnknownBookmarkList() { super(null, null, null, null, null, null, null, null, null, null); }
        @Override public List<IElement<?>> getElements() { reads++; return List.of(); }
    }

    static void replaceList(NativeData data, BookmarkList replacement) throws ReflectiveOperationException {
        var field = BookmarkOverlay.class.getDeclaredField("bookmarkList");
        field.setAccessible(true);
        field.set(data.runtime().getBookmarkOverlay(), replacement);
    }

    static IJeiRuntime recipeThenMaterial() throws ReflectiveOperationException {
        return data().runtime();
    }

    public static NativeData data() throws ReflectiveOperationException {
        ConfigEdge config = new ConfigEdge();
        RendererEdge rendererEdge = new RendererEdge();
        IIngredientType<String> type = () -> String.class;
        List<DrawCall> draws = new ArrayList<>();
        List<IconCall> icons = new ArrayList<>();
        List<TooltipCall> tooltips = new ArrayList<>();
        ITypedIngredient<String> sharedDisplay = TypedIngredient.createUnvalidated(type, "Iron ingot");
        IIngredientHelper<String> helper = new IIngredientHelper<>() {
            @Override public IIngredientType<String> getIngredientType() { return type; }
            @Override public String getDisplayName(String ingredient) {
                rendererEdge.afterLabel.run();
                return ingredient;
            }
            @Override public String getUniqueId(String ingredient, UidContext context) { return "fixture:" + ingredient; }
            @Override public ResourceLocation getResourceLocation(String ingredient) { return ResourceLocation.fromNamespaceAndPath("fixture", "iron_ingot"); }
            @Override public String copyIngredient(String ingredient) { return ingredient; }
            @Override public String getErrorInfo(String ingredient) { return ingredient; }
        };
        IIngredientRenderer<String> renderer = new IIngredientRenderer<>() {
            @Override public void render(GuiGraphics graphics, String ingredient) { throw new AssertionError("No GPU in this data fixture"); }
            @Override public void render(GuiGraphics graphics, String ingredient, int x, int y) {
                draws.add(new DrawCall(ingredient, x, y));
                rendererEdge.afterRender.run();
            }
            @Override public List<Component> getTooltip(String ingredient, TooltipFlag flag) { return List.of(Component.literal("Native " + ingredient)); }
            @Override public void getTooltip(ITooltipBuilder builder, String ingredient, Item.TooltipContext context, Player player, TooltipFlag flag) {
                tooltips.add(new TooltipCall(ingredient, context, player, flag));
                builder.add(Component.literal("Native " + ingredient));
                builder.add(new RichMarker(ingredient));
            }
            @Override public int getWidth() { return 24; }
            @Override public int getHeight() { return 18; }
        };
        IIngredientManager ingredients = (IIngredientManager) Proxy.newProxyInstance(IIngredientManager.class.getClassLoader(),
            new Class<?>[] { IIngredientManager.class }, (proxy, method, args) -> switch (method.getName()) {
                case "getIngredientHelper" -> helper;
                case "getIngredientRenderer" -> renderer;
                case "normalizeTypedIngredient" -> args[0];
                default -> throw new AssertionError("Unexpected ingredient SDK call: " + method);
            });
        MapCodec<ITypedIngredient<?>> ingredientCodec = Codec.STRING.<ITypedIngredient<?>>xmap(
            value -> TypedIngredient.createUnvalidated(type, value), value -> value.getIngredient().toString()).fieldOf("ingredient");
        ICodecHelper codecs = (ICodecHelper) Proxy.newProxyInstance(ICodecHelper.class.getClassLoader(), new Class<?>[] { ICodecHelper.class },
            (proxy, method, args) -> {
                if (method.getName().equals("getTypedIngredientCodec")) return ingredientCodec;
                throw new AssertionError("Unexpected codec SDK call: " + method);
            });
        BookmarkFactory factory = new BookmarkFactory(codecs, RegistryAccess.EMPTY, ingredients);
        IngredientBookmark<?> material = factory.create(sharedDisplay);
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath("fixture", "smelt_iron");
        RecipeType<NativeRecipe> recipeType = RecipeType.create("fixture", "smelting", NativeRecipe.class);
        IRecipeCategory<NativeRecipe> category = new IRecipeCategory<>() {
            @Override public RecipeType<NativeRecipe> getRecipeType() { return recipeType; }
            @Override public Component getTitle() { return Component.literal("Fixture smelting"); }
            @Override public IDrawable getIcon() {
                return new IDrawable() {
                    @Override public int getWidth() { return 16; }
                    @Override public int getHeight() { return 16; }
                    @Override public void draw(GuiGraphics graphics, int x, int y) {
                        var pose = graphics.pose().last().pose();
                        icons.add(new IconCall(pose.m30(), pose.m31(), pose.m32(), pose.m00(), pose.m11()));
                    }
                };
            }
            @Override public ResourceLocation getRegistryName(NativeRecipe recipe) { return recipe.id(); }
            @Override public void setRecipe(IRecipeLayoutBuilder builder, NativeRecipe recipe, IFocusGroup focuses) {
                throw new AssertionError("This data fixture must not build a recipe GUI");
            }
        };

        IClientConfigs previous = Internal.getOptionalClientConfigs().orElse(null);
        RecipeBookmark<NativeRecipe, String> recipe;
        try {
            Internal.setClientConfigs(headlessConfigs(config.client));
            recipe = new RecipeBookmark<>(category, new NativeRecipe(recipeId), recipeId, sharedDisplay, true, null);
        } finally {
            Internal.setClientConfigs(previous);
        }

        // These constructor dependencies are not touched by setFromConfigFile/getElements.
        // Do not pretend this fixture exercises persistence, renderers, transfer or native input.
        List<String> events = new ArrayList<>();
        List<List<IBookmark>> saves = new ArrayList<>();
        IBookmarkConfig persistence = (IBookmarkConfig) Proxy.newProxyInstance(IBookmarkConfig.class.getClassLoader(),
            new Class<?>[] { IBookmarkConfig.class }, (proxy, method, args) -> {
                if (!method.getName().equals("saveBookmarks")) throw new AssertionError("Unexpected persistence call: " + method);
                events.add("saved");
                @SuppressWarnings("unchecked") List<IBookmark> saved = (List<IBookmark>) args[6];
                saves.add(List.copyOf(saved));
                return true;
            });
        BookmarkList list = new BookmarkList(null, null, ingredients, null, persistence, config.client, null, null, null, null);
        list.setFromConfigFile(List.of(recipe, material));
        list.addSourceListChangedListener(() -> events.add("changed"));
        BookmarkManager manager = new BookmarkManager(list, factory, null, null, ingredients, null);
        // Skip only the SDK overlay's unrelated widget/graphics constructor. The object and
        // getBookmarkList method are the real .456 class, not a replacement SDK or target seam.
        var unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        BookmarkOverlay overlay = (BookmarkOverlay) unsafe.allocateInstance(BookmarkOverlay.class);
        var listField = BookmarkOverlay.class.getDeclaredField("bookmarkList");
        listField.setAccessible(true);
        listField.set(overlay, list);
        List<PageCall> pages = new ArrayList<>();
        List<IFocus<?>> focuses = new ArrayList<>();
        IRecipesGui recipesGui = (IRecipesGui) Proxy.newProxyInstance(IRecipesGui.class.getClassLoader(),
            new Class<?>[] { IRecipesGui.class }, (proxy, method, args) -> {
                if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                if (method.getName().equals("show")) {
                    for (Object focus : (List<?>) args[0]) focuses.add((IFocus<?>) focus);
                    return null;
                }
                if (!method.getName().equals("showRecipes")) throw new AssertionError("Not an exact recipe page: " + method);
                pages.add(new PageCall((IRecipeCategory<?>) args[0], List.copyOf((List<?>) args[1])));
                return null;
            });
        KeyEdge keys = new KeyEdge();
        IJeiKeyMappings mappings = new IJeiKeyMappings() {
            private final IJeiKeyMapping recipes = keys.mapping(82, false);
            private final IJeiKeyMapping uses = keys.mapping(85, false);
            private final IJeiKeyMapping bookmark = keys.mapping(0, true);
            @Override public IJeiKeyMapping getShowRecipe() { return recipes; }
            @Override public IJeiKeyMapping getShowUses() { return uses; }
            @Override public IJeiKeyMapping getBookmark() { return bookmark; }
        };
        var focusFactory = new FocusFactory(ingredients);
        IJeiHelpers helpers = (IJeiHelpers) Proxy.newProxyInstance(IJeiHelpers.class.getClassLoader(), new Class<?>[] { IJeiHelpers.class },
            (proxy, method, args) -> {
                if (method.getName().equals("getFocusFactory")) return focusFactory;
                throw new AssertionError("Unexpected JEI helper call: " + method);
            });
        IJeiRuntime runtime = new JeiRuntime(null, ingredients, mappings, helpers, null, null, null, null, overlay, manager, recipesGui, null, null);
        return new NativeData(runtime, list, events, saves, pages, keys, draws, icons, config, tooltips, focuses, rendererEdge);
    }

    @SuppressWarnings("unchecked")
    public static ITypedIngredient<String> newMaterial(IJeiRuntime runtime, String name) {
        var type = ((BookmarkOverlay) runtime.getBookmarkOverlay()).getBookmarkList().getElements().getFirst().getTypedIngredient().getType();
        return TypedIngredient.createUnvalidated((IIngredientType<String>) type, name);
    }

    /** Opaque graphics argument for a recording SDK renderer; no drawing methods/GPU are run. */
    public static GuiGraphics headlessGraphics() throws ReflectiveOperationException {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        GuiGraphics graphics = (GuiGraphics) ((Unsafe) field.get(null)).allocateInstance(GuiGraphics.class);
        for (var candidate : GuiGraphics.class.getDeclaredFields()) {
            if (candidate.getType() == PoseStack.class) {
                candidate.setAccessible(true);
                candidate.set(graphics, new PoseStack());
                return graphics;
            }
        }
        throw new NoSuchFieldException("GuiGraphics PoseStack");
    }

    private static IClientConfigs headlessConfigs(IClientConfig client) {
        return (IClientConfigs) Proxy.newProxyInstance(IClientConfigs.class.getClassLoader(), new Class<?>[] { IClientConfigs.class },
            (proxy, method, args) -> {
                if (method.getName().equals("getClientConfig")) return client;
                throw new AssertionError("Unexpected JEI configurations call: " + method);
            });
    }
}
