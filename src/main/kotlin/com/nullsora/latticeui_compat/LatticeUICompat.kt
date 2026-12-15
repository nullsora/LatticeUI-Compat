package com.nullsora.latticeui_compat

import net.neoforged.fml.common.Mod
import net.neoforged.fml.ModList
import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackIntegration
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackVersions
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosIntegration
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSourceHooks
import com.nullsora.latticeui_compat.client.CompatClientConfig
import net.neoforged.fml.ModContainer
import net.neoforged.fml.config.ModConfig
import net.neoforged.bus.api.IEventBus
import com.nullsora.latticeui_compat.integration.bd.server.BdIntegration
import com.nullsora.latticeui_compat.integration.bd.shared.BD_MOD
import com.nullsora.latticeui_compat.integration.bd.shared.BD_VERSION

@Mod(LatticeUICompat.MODID)
class LatticeUICompat(modContainer: ModContainer, bus: IEventBus) {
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
        val mods = ModList.get()
        if (mods.isLoaded(BackpackVersions.SB_MOD)) registerBackpack(mods)
        if (mods.isLoaded(BD_MOD)) {
            val registrations = listOf(CompatModuleDefinitions.bdStorage, CompatModuleDefinitions.bdCrafting)
                .map(ModuleRegistries::register)
            val version = mods.getModContainerById(BD_MOD).orElse(null)?.modInfo?.version?.toString()
            if (version != BD_VERSION || registrations.any { it !is ModuleRegistrationResult.Registered }) {
                LOGGER.warn("BD terminal unavailable: expected {}, found {}, registrations {}", BD_VERSION, version, registrations)
            } else try {
                BdIntegration.register(bus)
            } catch (failure: Throwable) {
                if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
                LOGGER.warn("BD terminal bridge could not initialize", failure)
            }
        }
    }

    private fun registerBackpack(mods: ModList) {
        when (val result = ModuleRegistries.register(CompatModuleDefinitions.carriedBackpack)) {
            is ModuleRegistrationResult.Rejected ->
                LOGGER.warn("Sophisticated Backpacks metadata was not registered: {}", result)
            is ModuleRegistrationResult.Registered -> try {
                val sb = BackpackVersions.installed(mods, BackpackVersions.SB_MOD)
                val sc = BackpackVersions.installed(mods, BackpackVersions.SC_MOD)
                if (sb == BackpackVersions.SB && sc == BackpackVersions.SC) {
                    BackpackIntegration.register()
                } else {
                    LOGGER.warn("Sophisticated Backpacks integration unavailable: found SB {}, SC {}; expected SB {}, SC {}",
                        sb, sc, BackpackVersions.SB, BackpackVersions.SC)
                }
            } catch (failure: Exception) {
                LOGGER.warn("Sophisticated Backpacks integration could not initialize", failure)
            } catch (failure: LinkageError) {
                LOGGER.warn("Sophisticated Backpacks native bridge could not link", failure)
            }
        }
    }

    companion object {
        const val MODID = "latticeui_compat"
        private val LOGGER = LogUtils.getLogger()
    }
}
