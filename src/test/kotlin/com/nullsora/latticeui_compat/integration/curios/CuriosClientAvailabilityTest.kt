package com.nullsora.latticeui_compat.integration.curios

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModuleRegistry
import com.nullsora.latticeui.api.client.ModuleAvailability
import com.nullsora.latticeui.layout.LayoutKind
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.client.CuriosClientAvailability
import com.nullsora.latticeui_compat.integration.curios.client.CuriosClientIntegration
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CuriosClientAvailabilityTest {
    @Test
    fun `registered dormant Curios display recovers from cached client readiness once per tick and detaches listeners`() {
        // Adapter cache/scheduling evidence only, not a real Minecraft client or native capability probe.
        var ready = false
        var observations = 0
        val availability = CuriosClientAvailability { observations++; ready }
        val common = ModuleRegistry.Builder(includeBuiltIns = false).apply {
            register(CompatModuleDefinitions.curiosEquipment)
        }.freeze()
        val clients = ClientModuleRegistry.Builder(common)
        assertTrue(CuriosClientIntegration.registerClient(clients, availability) is ClientModuleRegistrationResult.Registered)
        val registered = requireNotNull(clients.freeze().find(CompatModuleDefinitions.curiosEquipment.id))
        val source = registered.availability
        val waitingReason = Component.literal(
            "Waiting for the local player, world, connection and synchronized Curios capability. Display resumes when they are ready.",
        )
        val initial = source.read(LayoutKind.BACKPACK)
        assertEquals(ModuleAvailability.Waiting(waitingReason), initial)
        assertSame(initial, source.read(LayoutKind.SHARED_OVERLAY))
        var notices = 0
        val subscription = source.listen(Runnable { notices++ })
        try {
            ready = true
            assertSame(initial, source.read(LayoutKind.BACKPACK), "Reads cannot observe readiness or advance a probe")
            assertEquals(0, observations, "Construction, public registration, read and listen must not observe the environment")
            assertEquals(0, notices)

            // No factory.create, module instance, command port or server handler exists in this fixture.
            source.advanceTick(90)
            assertEquals(ModuleAvailability.Available, source.read(LayoutKind.BACKPACK),
                "A dormant Curios display must recover on its availability tick without an instance or server command handler")
            assertSame(ModuleAvailability.Available, source.read(LayoutKind.SHARED_OVERLAY))
            assertEquals(1, observations)
            assertEquals(1, notices)
            source.advanceTick(90) // The same shared token delivered again must not repeat native work.
            assertEquals(1, observations)
            assertEquals(1, notices)

            source.advanceTick(91)
            assertEquals(2, observations)
            assertEquals(1, notices, "Unchanged readiness does not notify subscribers")
            ready = false
            assertEquals(ModuleAvailability.Available, source.read(LayoutKind.BACKPACK))
            assertEquals(2, observations)
            source.advanceTick(92)
            val waiting = source.read(LayoutKind.BACKPACK)
            assertEquals(ModuleAvailability.Waiting(waitingReason), waiting,
                "Losing native client readiness must retain its specific Component reason and recovery condition")
            assertSame(waiting, source.read(LayoutKind.SHARED_OVERLAY))
            assertEquals(3, observations)
            assertEquals(2, notices)
            source.advanceTick(92)
            assertEquals(3, observations)
            assertEquals(2, notices)
        } finally {
            subscription.close()
        }

        ready = true
        source.advanceTick(93)
        assertEquals(ModuleAvailability.Available, source.read(LayoutKind.BACKPACK))
        assertEquals(4, observations, "Availability still progresses with no instance or remaining subscription")
        assertEquals(2, notices, "A released subscription must not retain callbacks")
    }
}
