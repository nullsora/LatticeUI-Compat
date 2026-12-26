package com.nullsora.latticeui_compat.client

import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui.api.ModuleDefinition
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.LatticeUICompat
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions
import com.nullsora.latticeui_compat.integration.backpack.binding.client.BackpackClientIntegration
import com.nullsora.latticeui_compat.integration.curios.binding.client.CuriosClientIntegration
import com.nullsora.latticeui_compat.integration.bd.client.BdClient
import com.nullsora.latticeui_compat.integration.bd.shared.BD_MOD
import com.nullsora.latticeui_compat.integration.bd.shared.BD_VERSION
import com.nullsora.latticeui_compat.integration.jei.binding.JeiBrowserIntegration
import com.nullsora.latticeui_compat.integration.jei.binding.JeiBookmarksIntegration
import com.nullsora.latticeui_compat.integration.jei.target.RuntimeJeiBookmarks
import com.nullsora.latticeui_compat.integration.jei.target.JeiQueries
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import net.minecraft.server.packs.resources.ResourceManagerReloadListener

/** Side filtering happens before subscriber loading. Common entry descriptors contain no client types. */
@EventBusSubscriber(modid = LatticeUICompat.MODID, value = [Dist.CLIENT], bus = EventBusSubscriber.Bus.MOD)
object CompatClientIntegrations {
    private val logger = LogUtils.getLogger()

    // Kotlin For Forge registers an object subscriber by INSTANCE, so this must stay non-static.
    @SubscribeEvent
    fun setup(event: FMLClientSetupEvent) {
        // All common constructors/definitions finish before this main-thread setup work.
        event.enqueueWork(Runnable { register() })
    }

    private fun register() {
        val bd = ModList.get().getModContainerById(BD_MOD).orElse(null)
        if (bd != null) isolated("BeyondDimensions") {
            if (bd.modInfo.version.toString() == BD_VERSION) BdClient.register()
            else logger.warn("Unsupported BeyondDimensions version {}", bd.modInfo.version)
        }
        registerJei(ModList.get().isLoaded("jei"), ModuleRegistries::register,
            { JeiBrowserIntegration.registerClient() }, { JeiBookmarksIntegration.registerClient() })
        if (ModList.get().isLoaded("curios")) isolated("Curios") {
            if (ModuleRegistries.find(CompatModuleDefinitions.curiosAccessories.id)?.definition === CompatModuleDefinitions.curiosAccessories) {
                checkFactory("Curios", CuriosClientIntegration.registerClient())
            } else logger.warn("Curios client factory was not registered because its common definition is absent")
        }
        if (ModList.get().isLoaded(BackpackVersions.SB_MOD)) isolated("Sophisticated Backpacks") {
            if (ModuleRegistries.find(CompatModuleDefinitions.carriedBackpack.id)?.definition === CompatModuleDefinitions.carriedBackpack) {
                BackpackClientIntegration.register()
            }
        }
    }

    /** Same registration route for setup and a supplied, unfrozen test directory. */
    internal fun registerJei(present: Boolean, definition: (ModuleDefinition) -> ModuleRegistrationResult,
                             browser: () -> ClientModuleRegistrationResult, bookmarks: () -> ClientModuleRegistrationResult) {
        if (!present) return
        isolated("JEI browser") {
            when (val result = definition(CompatModuleDefinitions.jeiBrowser)) {
                is ModuleRegistrationResult.Registered -> checkFactory("JEI browser", browser())
                is ModuleRegistrationResult.Rejected -> logger.warn("JEI browser metadata was not registered: {}", result)
            }
        }
        isolated("JEI bookmarks") {
            when (val result = definition(CompatModuleDefinitions.jeiBookmarks)) {
                is ModuleRegistrationResult.Registered -> checkFactory("JEI bookmarks", bookmarks())
                is ModuleRegistrationResult.Rejected -> logger.warn("JEI bookmark metadata was not registered: {}", result)
            }
        }
    }

    @SubscribeEvent
    fun reloadListeners(event: RegisterClientReloadListenersEvent) {
        if (ModList.get().isLoaded("jei")) {
            // ResourceManagerReloadListener runs in the reload apply stage, on the game executor.
            event.registerReloadListener(ResourceManagerReloadListener { jeiResourcesReloaded() })
        }
    }

    internal fun jeiResourcesReloaded() {
        try { JeiQueries.resourcesReloaded() }
        finally { RuntimeJeiBookmarks.resourcesReloaded() }
    }

    private fun checkFactory(name: String, result: ClientModuleRegistrationResult) {
        if (result is ClientModuleRegistrationResult.Rejected) logger.warn("{} client factory was not registered: {}", name, result)
    }

    private fun isolated(name: String, register: () -> Unit) {
        try { register() } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            logger.warn("{} client integration could not initialize; other integrations remain independent", name, failure)
        }
    }
}
