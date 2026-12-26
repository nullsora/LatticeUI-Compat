package com.nullsora.latticeui_compat.integration.jei.target;

import com.mojang.serialization.Codec;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import mezz.jei.api.helpers.IModIdHelper;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.runtime.IIngredientVisibility;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientConfigs;
import mezz.jei.common.config.IClientConfig;
import mezz.jei.common.config.IClientToggleState;
import mezz.jei.common.config.IIngredientFilterConfig;
import mezz.jei.common.config.SearchMode;
import mezz.jei.common.ingredients.TypedIngredient;
import mezz.jei.common.search.LuceneSearchStorageBuilder;
import mezz.jei.gui.config.IngredientTypeSortingConfig;
import mezz.jei.gui.filter.FilterTextSource;
import mezz.jei.gui.ingredients.IListElement;
import mezz.jei.gui.ingredients.IngredientFilter;
import mezz.jei.gui.ingredients.IngredientFilterApi;
import mezz.jei.gui.ingredients.ListElementInfo;
import mezz.jei.library.ingredients.IngredientInfo;
import mezz.jei.library.ingredients.IngredientManager;
import mezz.jei.library.ingredients.RegisteredIngredients;
import net.mezzdev.config.api.sorting.ISortingConfig;
import net.mezzdev.config.api.value.IConfigValue;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real JEI runtime/filter, parser, seven search indexes and Lucene. Only config and ingredient services are headless. */
class JeiNativeQueryTest {
    private boolean reverse, hideIron, typeVisible = true;
    private String translation = "Iron";
    private IngredientFilter filter;
    private ITypedIngredient<String> iron, gold;
    private final FilterTextSource text = new FilterTextSource();

    @Test void nativeIdentityOrderAndIndependentTextSurviveSortVisibilityAndSameRuntimeRebuild() throws Exception {
        var runtime = runtime();
        exerciseFilter(runtime);
    }

    IJeiRuntime runtime() throws Exception {
        var previous = Internal.getOptionalClientConfigs().orElse(null);
        try {
            Internal.setClientConfigs(edge(IClientConfigs.class, (p, m, a) -> {
                assertEquals("registerRuntimeListenerRemoval", m.getName());
                return null;
            }));
            return build();
        } finally {
            Internal.setClientConfigs(previous);
        }
    }

    private IJeiRuntime build() throws Exception {
        IIngredientType<String> type = () -> String.class;
        iron = TypedIngredient.createUnvalidated(type, "iron");
        gold = TypedIngredient.createUnvalidated(type, "gold");
        var ingredients = manager(type, List.of(iron, gold));
        var config = edge(IIngredientFilterConfig.class, (p, m, a) ->
            value(m.getName().endsWith("SearchMode") ? SearchMode.DISABLED : false));
        var mods = edge(IModIdHelper.class, (p, m, a) -> "Fixture");
        filter = new IngredientFilter(text,
            edge(IClientConfig.class, (p, m, a) -> value(List.of())), config, ingredients,
            entries -> {
                for (var entry : entries) entry.getElement().setSortedIndex((entry.getTypedIngredient() == iron) == reverse ? 1 : 0);
                return Comparator.comparingInt(IListElement::getSortedIndex);
            }, List.of(ListElementInfo.create(iron, ingredients, config, mods), ListElementInfo.create(gold, ingredients, config, mods)),
            mods, edge(IIngredientVisibility.class, (p, m, a) -> !hideIron || a[0] != iron),
            sorting(), null, LuceneSearchStorageBuilder.FACTORY, edge(IClientToggleState.class, (p, m, a) -> null));
        return NativeJeiRuntime.create(ingredients, null, null, null, null, null, new IngredientFilterApi(filter, text));
    }

    void translate() {
        translation = "Fer";
        filter.rebuildItemFilter();
    }

    private void exerciseFilter(IJeiRuntime runtime) {
        var adapter = new JeiQueryAdapter456(runtime);
        assertEquals(2, adapter.compareNative().getEntryCount());
        assertSame(iron, adapter.query("").getFirst());
        reverse = true;
        filter.onIngredientTypeSortOrderConfigChanged();
        assertSame(gold, adapter.query("").getFirst());
        assertEquals(2, adapter.compareNative().getEntryCount());
        typeVisible = false;
        filter.onIngredientTypeSortOrderConfigChanged();
        assertEquals(0, adapter.compareNative().getEntryCount());
        typeVisible = true;
        filter.onIngredientTypeSortOrderConfigChanged();
        hideIron = true;
        assertEquals(1, adapter.compareNative().getEntryCount());
        hideIron = false;
        text.setFilterText("GOLD");
        assertEquals(1, adapter.compareNative().getEntryCount());
        var cached = filter.getElements();
        assertSame(iron, adapter.query("IrON").getFirst());
        assertSame(cached, filter.getElements());
        translate();
        assertEquals(1, adapter.compareNative().getEntryCount());
        assertTrue(adapter.query("iron").isEmpty());
        assertSame(iron, adapter.query("FER").getFirst());
        assertEquals("GOLD", text.getFilterText());
    }

    private IngredientManager manager(IIngredientType<String> type, List<ITypedIngredient<String>> values) {
        IIngredientHelper<String> helper = new IIngredientHelper<>() {
            public IIngredientType<String> getIngredientType() { return type; }
            public String getUniqueId(String value, UidContext context) { return value; }
            public String getDisplayName(String value) { return value.equals("iron") ? translation : "Gold"; }
            public ResourceLocation getResourceLocation(String value) { return ResourceLocation.fromNamespaceAndPath("fixture", value); }
            public String copyIngredient(String value) { return value; }
            public String getErrorInfo(String value) { return value; }
        };
        var data = new LinkedHashMap<IIngredientType<?>, IngredientInfo<?>>();
        data.put(type, new IngredientInfo<>(type, values, helper, null, Codec.STRING, null));
        return new IngredientManager(new RegisteredIngredients(data));
    }

    @SuppressWarnings("unchecked")
    private IngredientTypeSortingConfig sorting() {
        return new IngredientTypeSortingConfig(edge(ISortingConfig.class, (p, m, a) -> switch (m.getName()) {
            case "isVisible" -> typeVisible;
            case "getSnapshot" -> {
                boolean visible = typeVisible;
                yield edge(m.getReturnType(), (snapshot, method, args) -> {
                    assertEquals("isVisible", method.getName());
                    return visible;
                });
            }
            default -> throw new AssertionError(m);
        }));
    }

    private static Object value(Object value) {
        return edge(IConfigValue.class, (p, m, a) -> switch (m.getName()) {
            case "get" -> value;
            case "addListener" -> (Runnable) () -> {};
            default -> throw new AssertionError(m);
        });
    }

    private static <T> T edge(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
