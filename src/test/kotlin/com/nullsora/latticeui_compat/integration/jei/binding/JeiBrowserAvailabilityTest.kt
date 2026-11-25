package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.*

import com.nullsora.latticeui.api.ModuleRegistry
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModuleRegistry
import com.nullsora.latticeui.api.client.ModuleAvailability
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JeiBrowserAvailabilityTest {
    @Test fun `all browser variants use the shared default skin`() {
        val common = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val clients = ClientModuleRegistry.Builder(common)
        assertTrue(JeiBrowserIntegration.registerClient(clients, JeiBrowserAvailability { QueryBridgeState.NoRuntime }) is ClientModuleRegistrationResult.Registered)
        val registered = requireNotNull(clients.freeze().find(CompatModuleDefinitions.jeiBrowser.id))
        for (variant in CompatModuleDefinitions.jeiBrowser.variants) {
            assertEquals(null, registered.skinFor(variant.id), "${variant.id} must use the same default tiled skin as the other browser variants")
        }
    }

    @Test
    fun `registered dormant browsers progress on availability tick while reads stay cached and listeners detach`() {
        // Lifecycle-state fixture only, not a claimed successful native engine probe.
        var bridge: QueryBridgeState = QueryBridgeState.WaitingForClient(1, setOf(QueryClientRequirement.PLAYER))
        var advances = 0
        val availability = JeiBrowserAvailability { advances++; bridge }
        val common = ModuleRegistry.Builder(includeBuiltIns = false).apply { register(CompatModuleDefinitions.jeiBrowser) }.freeze()
        val clients = ClientModuleRegistry.Builder(common)
        assertTrue(JeiBrowserIntegration.registerClient(clients, availability) is ClientModuleRegistrationResult.Registered)
        val registered = requireNotNull(clients.freeze().find(CompatModuleDefinitions.jeiBrowser.id))
        val initial = registered.availability.read(LayoutKind.BACKPACK)
        assertTrue(initial is ModuleAvailability.Waiting)
        assertSame(initial, registered.availability.read(LayoutKind.SHARED_OVERLAY), "Reads return the cached reason, never native progress")
        assertEquals(0, advances)
        var notices = 0
        val listener = availability.listen(Runnable { notices++ })
        bridge = QueryBridgeState.Ready(QueryStamp(1, 1), NativeQueryComparison("fixture", 0, emptyList(), 0))
        registered.availability.advanceTick(90)
        assertEquals(ModuleAvailability.Available, registered.availability.read(LayoutKind.BACKPACK), "No browser instance exists, but its availability tick must restore readiness")
        registered.availability.advanceTick(90)
        assertEquals(1, advances)
        assertEquals(1, notices)
        listener.close()
        bridge = QueryBridgeState.Disabled(QueryBridgeFailure(QueryFailureCode.ACCESS_UNAVAILABLE, "fixture loader denied access"))
        registered.availability.advanceTick(91)
        val disabled = registered.availability.read(LayoutKind.BACKPACK) as ModuleAvailability.Unavailable
        assertTrue(disabled.reason.string.contains("denied access"))
        assertEquals(1, notices, "A detached host must not retain callbacks")
        assertEquals(2, advances)
    }
}
