package com.nullsora.latticeui_compat.integration.jei

import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.resources.ResourceLocation

/** Loaded by JEI's client plugin scan only; deliberately not referenced by the common @Mod. */
@JeiPlugin
class LatticeUIJeiPlugin : IModPlugin {
    override fun getPluginUid(): ResourceLocation = ResourceLocation.fromNamespaceAndPath("latticeui_compat", "independent_queries")

    override fun onRuntimeAvailable(jeiRuntime: IJeiRuntime) {
        JeiQueries.bind(jeiRuntime)
    }

    override fun onRuntimeUnavailable() {
        // Also drops an early WaitingForClient runtime, not only a fully probed binding.
        JeiQueries.unbind()
    }
}
