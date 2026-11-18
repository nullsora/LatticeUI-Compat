package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.JeiQueries
import com.nullsora.latticeui_compat.integration.jei.target.RuntimeJeiBookmarks

import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.gui.handlers.IGlobalGuiHandler
import mezz.jei.api.registration.IGuiHandlerRegistration
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.resources.ResourceLocation
import com.nullsora.latticeui.api.client.ClientUiDiagnostics
import com.nullsora.latticeui.api.client.ClientNativeTextFocus

/** Loaded by JEI's client plugin scan only; deliberately not referenced by the common @Mod. */
@JeiPlugin
class LatticeUIJeiPlugin(private val extraAreas: IGlobalGuiHandler = JeiExtraAreas()) : IModPlugin {
    private var textFocus: AutoCloseable? = null
    override fun getPluginUid(): ResourceLocation = ResourceLocation.fromNamespaceAndPath("latticeui_compat", "independent_queries")

    override fun registerGuiHandlers(registration: IGuiHandlerRegistration) {
        registration.addGlobalGuiHandler(extraAreas)
        if (extraAreas is JeiExtraAreas) ClientUiDiagnostics.support(ClientUiDiagnostics.Stage.JEI_EXTRA_AREAS)
    }

    override fun onRuntimeAvailable(jeiRuntime: IJeiRuntime) {
        textFocus?.close()
        textFocus = ClientNativeTextFocus.register { jeiRuntime.ingredientListOverlay.hasKeyboardFocus() }
        try { JeiQueries.bind(jeiRuntime) }
        finally { RuntimeJeiBookmarks.onRuntimeAvailable(jeiRuntime) }
    }

    override fun onRuntimeUnavailable() {
        textFocus?.close()
        textFocus = null
        // Also drops an early WaitingForClient runtime, not only a fully probed binding.
        try { JeiQueries.unbind() }
        finally { RuntimeJeiBookmarks.runtimeStopped() }
    }
}
