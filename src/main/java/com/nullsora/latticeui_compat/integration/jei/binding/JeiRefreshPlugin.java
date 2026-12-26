package com.nullsora.latticeui_compat.integration.jei.binding;

import com.nullsora.latticeui_compat.integration.jei.target.JeiQueries;
import mezz.jei.api.IModPlugin;

/** Overrides .484's default method at the JVM level while still compiling against .456. */
public interface JeiRefreshPlugin extends IModPlugin {
    default void onRuntimeRefreshed() {
        JeiQueries.INSTANCE.runtimeRefreshed();
    }
}
