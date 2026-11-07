package com.nullsora.latticeui_compat

import net.neoforged.fml.common.Mod
import net.neoforged.fml.ModList
import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosIntegration

@Mod(LatticeUICompat.MODID)
class LatticeUICompat {
    init {
        if (ModList.get().isLoaded("curios")) {
            when (val result = ModuleRegistries.register(CompatModuleDefinitions.curiosEquipment)) {
                is ModuleRegistrationResult.Registered -> {
                    try {
                        CuriosIntegration.register()
                    } catch (failure: Throwable) {
                        if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
                        LOGGER.warn("Curios server controls could not initialize; client display capabilities remain separate", failure)
                    }
                }
                is ModuleRegistrationResult.Rejected -> LOGGER.warn("Curios display metadata was not registered: {}", result)
            }
        }
    }

    companion object {
        const val MODID = "latticeui_compat"
        private val LOGGER = LogUtils.getLogger()
    }
}
