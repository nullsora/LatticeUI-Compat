package com.nullsora.latticeui_compat.client

import net.neoforged.bus.api.BusBuilder
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CompatClientEventRegistrationTest {
    @Test
    fun `Kotlin For Forge can register the production client subscriber as its object instance`() {
        // KFF registers Kotlin object subscribers by INSTANCE, not by their Java Class.
        val subscriber = CompatClientIntegrations
        val setupMethods = subscriber.javaClass.declaredMethods.filter {
            it.isAnnotationPresent(SubscribeEvent::class.java) &&
                it.parameterTypes.contentEquals(arrayOf(FMLClientSetupEvent::class.java))
        }
        assertEquals(1, setupMethods.size, "The real client setup subscription must not be removed to hide registration failure")

        val bus = BusBuilder.builder().build()
        try {
            assertDoesNotThrow { bus.register(subscriber) }
        } finally {
            bus.unregister(subscriber)
        }
    }
}
