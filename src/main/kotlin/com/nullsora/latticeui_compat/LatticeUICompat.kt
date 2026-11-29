package com.nullsora.latticeui_compat

import net.neoforged.fml.common.Mod
import net.neoforged.fml.ModList
import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosIntegration
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSourceHooks
import com.nullsora.latticeui_compat.client.CompatClientConfig
import net.neoforged.fml.ModContainer
import net.neoforged.fml.config.ModConfig

@Mod(LatticeUICompat.MODID)
class LatticeUICompat(modContainer: ModContainer) {
    init {
        modContainer.registerConfig(ModConfig.Type.CLIENT, CompatClientConfig.SPEC, "latticeui_compat-client.toml")
        if (ModList.get().isLoaded("curios")) {
            when (val result = ModuleRegistries.register(CompatModuleDefinitions.curiosAccessories)) {
                is ModuleRegistrationResult.Registered -> {
                    val version = ModList.get().getModContainerById("curios").orElse(null)?.modInfo?.version?.toString()
                    if (version != CuriosSourceHooks.SUPPORTED_VERSION) {
                        LOGGER.warn("Curios {} has no verified accessories adapter; expected {}", version, CuriosSourceHooks.SUPPORTED_VERSION)
                    } else {
                        try {
                            CuriosIntegration.register()
                        } catch (failure: Throwable) {
                            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
                            LOGGER.warn("Curios accessories integration could not initialize", failure)
                        }
                    }
                }
                is ModuleRegistrationResult.Rejected -> LOGGER.warn("Curios accessories metadata was not registered: {}", result)
            }
        }
    }

    companion object {
        const val MODID = "latticeui_compat"
        private val LOGGER = LogUtils.getLogger()
    }
}
