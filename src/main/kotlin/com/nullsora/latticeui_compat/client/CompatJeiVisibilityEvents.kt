package com.nullsora.latticeui_compat.client

import com.nullsora.latticeui_compat.LatticeUICompat
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityHooks
import com.nullsora.latticeui_compat.integration.jei.visibility.JeiVisibilityWeave
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.ScreenEvent

@EventBusSubscriber(modid = LatticeUICompat.MODID, value = [Dist.CLIENT])
object CompatJeiVisibilityEvents {
    @SubscribeEvent
    fun tick(event: ClientTickEvent.Pre) = synchronize()

    /** Observe even consumed input; never consume, cancel, rewrite or synthesize an event. */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun key(event: ScreenEvent.KeyPressed.Pre) = synchronize()
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun character(event: ScreenEvent.CharacterTyped.Pre) = synchronize()
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun press(event: ScreenEvent.MouseButtonPressed.Pre) = synchronize()
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun release(event: ScreenEvent.MouseButtonReleased.Pre) = synchronize()
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun drag(event: ScreenEvent.MouseDragged.Pre) = synchronize()
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    fun scroll(event: ScreenEvent.MouseScrolled.Pre) = synchronize()

    private fun synchronize() { if (JeiVisibilityWeave.healthy()) JeiVisibilityHooks.synchronize() }
}
