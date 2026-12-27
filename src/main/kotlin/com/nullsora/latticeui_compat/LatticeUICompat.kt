package com.nullsora.latticeui_compat

import net.neoforged.fml.common.Mod
import net.neoforged.fml.ModList
import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleDefinition
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui_compat.integration.InventorySelection
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackIntegration
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosIntegration
import com.nullsora.latticeui_compat.integration.curios.binding.CuriosVersions
import com.nullsora.latticeui_compat.client.CompatClientConfig
import net.neoforged.fml.ModContainer
import net.neoforged.fml.config.ModConfig
import net.neoforged.bus.api.IEventBus
import com.nullsora.latticeui_compat.integration.bd.server.BdIntegration
import com.nullsora.latticeui_compat.integration.bd.shared.BD_MOD
import com.nullsora.latticeui_compat.integration.bd.shared.COMPIXEL_MOD
import com.nullsora.latticeui_compat.integration.bd.shared.BdVersion

@Mod(LatticeUICompat.MODID)
class LatticeUICompat(modContainer: ModContainer, bus: IEventBus) {
    init {
        modContainer.registerConfig(ModConfig.Type.CLIENT, CompatClientConfig.SPEC, "latticeui_compat-client.toml")
        val mods = ModList.get()
        if (mods.isLoaded("curios")) {
            registerInventory("Curios", CompatModuleDefinitions.curiosAccessories, CuriosVersions.SELECTION,
                { mods.getModContainerById("curios").orElse(null)?.modInfo?.version?.toString() },
                { CuriosIntegration.register() })
        } else LOGGER.info("Curios not installed")
        if (mods.isLoaded(BackpackVersions.SB_MOD)) {
            registerInventory("Sophisticated Backpacks", CompatModuleDefinitions.carriedBackpack, BackpackVersions.SELECTION,
                { BackpackVersions.installed(mods::getModFileById) },
                { BackpackIntegration.register() })
        } else LOGGER.info("Sophisticated Backpacks not installed")
        if (mods.isLoaded(BD_MOD)) registerBd(bus)
    }

    private fun registerBd(bus: IEventBus) {
        val version = BdVersion.installed()
        if (version == null) {
            LOGGER.warn("Unsupported Beyond Dimensions {} with CompixelUI {}; skipping BD terminals",
                BdVersion.versionOf(BD_MOD), BdVersion.versionOf(COMPIXEL_MOD))
            return
        }
        val registrations = listOf(CompatModuleDefinitions.bdStorage, CompatModuleDefinitions.bdCrafting)
            .map(ModuleRegistries::register)
        if (registrations.any { it !is ModuleRegistrationResult.Registered }) {
            LOGGER.warn("BD terminal metadata rejected: {}", registrations)
            return
        }
        try {
            BdIntegration.register(bus)
            bdEnabled = true
            LOGGER.info("BD terminals registered for Beyond Dimensions {} with CompixelUI {}", version.bd, version.compixel)
        } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            LOGGER.warn("BD terminal bridge could not initialize", failure)
        }
    }

    private inline fun <T> registerInventory(name: String, definition: ModuleDefinition, selection: InventorySelection<T>,
                                             read: () -> T?, register: Runnable) {
        // Keep the definition for client diagnostics even if the native bridge must stay off.
        val result = ModuleRegistries.register(definition)
        var runtime: T? = null
        try {
            runtime = read()
            when {
                result is ModuleRegistrationResult.Rejected ->
                    LOGGER.warn("{} metadata rejected (early={}, runtime={}): {}", name, selection.early(), runtime, result)
                !selection.register(runtime, register) ->
                    LOGGER.warn("{} inventory unavailable: unsupported or inconsistent versions (early={}, runtime={})",
                        name, selection.early(), runtime)
                else -> LOGGER.info("{} inventory selected (early={}, runtime={})", name, selection.early(), runtime)
            }
        } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            LOGGER.warn("{} inventory initialization failed (early={}, runtime={})", name, selection.early(), runtime, failure)
        }
    }

    companion object {
        const val MODID = "latticeui_compat"
        internal var bdEnabled = false
            private set
        private val LOGGER = LogUtils.getLogger()
    }
}
