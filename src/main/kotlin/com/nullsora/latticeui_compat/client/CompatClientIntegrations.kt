package com.nullsora.latticeui_compat.client

import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.ModuleRegistries
import com.nullsora.latticeui.api.ModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.LatticeUICompat
import com.nullsora.latticeui_compat.integration.curios.binding.client.CuriosClientIntegration
import com.nullsora.latticeui_compat.integration.jei.binding.JeiBrowserIntegration
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent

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
        if (ModList.get().isLoaded("jei")) isolated("JEI") {
            when (val definition = ModuleRegistries.register(CompatModuleDefinitions.jeiBrowser)) {
                is ModuleRegistrationResult.Registered -> checkFactory("JEI", JeiBrowserIntegration.registerClient())
                is ModuleRegistrationResult.Rejected -> logger.warn("JEI display metadata was not registered: {}", definition)
            }
        }
        if (ModList.get().isLoaded("curios")) isolated("Curios") {
            if (ModuleRegistries.find(CompatModuleDefinitions.curiosEquipment.id)?.definition === CompatModuleDefinitions.curiosEquipment) {
                checkFactory("Curios", CuriosClientIntegration.registerClient())
            } else logger.warn("Curios client factory was not registered because its common definition is absent")
        }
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
