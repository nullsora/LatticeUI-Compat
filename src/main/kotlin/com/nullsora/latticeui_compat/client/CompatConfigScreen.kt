package com.nullsora.latticeui_compat.client

import com.nullsora.latticeui_compat.LatticeUICompat
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.ModList
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.neoforge.client.gui.ConfigurationScreen
import net.neoforged.neoforge.client.gui.IConfigScreenFactory

/** Independent native entry, available even without JEI. No integration registration is changed. */
@EventBusSubscriber(modid = LatticeUICompat.MODID, value = [Dist.CLIENT], bus = EventBusSubscriber.Bus.MOD)
object CompatConfigScreen {
    @SubscribeEvent
    fun setup(event: FMLClientSetupEvent) {
        ModList.get().getModContainerById(LatticeUICompat.MODID).orElseThrow()
            .registerExtensionPoint(IConfigScreenFactory::class.java,
                IConfigScreenFactory { container, parent -> ConfigurationScreen(container, parent) })
    }
}
