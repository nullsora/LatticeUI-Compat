package com.nullsora.latticeui_compat.integration.jei.target;

import java.lang.reflect.Proxy;
import mezz.jei.api.helpers.IJeiHelpers;
import mezz.jei.api.runtime.IBookmarkManager;
import mezz.jei.api.runtime.IBookmarkOverlay;
import mezz.jei.api.runtime.IIngredientFilter;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiKeyMappings;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IRecipesGui;
import mezz.jei.library.runtime.JeiRuntime;

/** Both real runtime constructors. .484 groups the GUI services behind a new interface. */
final class NativeJeiRuntime {
    static IJeiRuntime create(IIngredientManager ingredients, IJeiKeyMappings mappings, IJeiHelpers helpers,
                              IBookmarkOverlay overlay, IBookmarkManager manager, IRecipesGui recipes,
                              IIngredientFilter filter) throws ReflectiveOperationException {
        var constructor = JeiRuntime.class.getConstructors()[0];
        return switch (JeiRuntime.class.getPackage().getImplementationVersion()) {
            case "19.69.0.456" -> (IJeiRuntime) constructor.newInstance(null, ingredients, mappings, helpers, null, null,
                null, null, overlay, manager, recipes, filter, null);
            case "19.76.1.484" -> {
                Class<?> guiType = Class.forName("mezz.jei.api.runtime.IJeiGuiRuntime");
                var gui = Proxy.newProxyInstance(guiType.getClassLoader(), new Class<?>[]{guiType},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getBookmarkOverlay" -> overlay;
                        case "getBookmarkManager" -> manager;
                        case "getRecipesGui" -> recipes;
                        case "getIngredientFilter" -> filter;
                        default -> throw new AssertionError(method);
                    });
                yield (IJeiRuntime) constructor.newInstance(null, ingredients, mappings, helpers, null, null, null, gui, null);
            }
            default -> throw new AssertionError("Unexpected JEI test classpath");
        };
    }
}
