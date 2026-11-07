package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.client.ClientModuleAvailability
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModuleRegistry
import com.nullsora.latticeui.api.client.ClientModules
import com.nullsora.latticeui.api.client.ModuleAvailability
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.curios.target.CuriosNativeDisplay
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/** Client-only native readiness probe, reserved for advanceTick; never requests server controls. */
private fun nativeCuriosReady(): Boolean {
    val client = Minecraft.getInstance() ?: return false
    val player = client.player ?: return false
    if (client.level == null || client.connection?.connection?.isConnected != true) return false
    // This existing read checks the native capability and synchronized display flags without mutation.
    return CuriosNativeDisplay.read(player) != null
}

/** Tick owns native readiness observations; reads/listeners never query the environment. */
class CuriosClientAvailability(
    private val ready: () -> Boolean = ::nativeCuriosReady,
) : ClientModuleAvailability {
    private val waiting: ModuleAvailability = ModuleAvailability.Waiting(Component.literal(
        "Waiting for the local player, world, connection and synchronized Curios capability. Display resumes when they are ready.",
    ))
    private var cached: ModuleAvailability = waiting
    private var lastTick: Long? = null
    private var nextListener = 0L
    private val listeners = linkedMapOf<Long, Runnable>()

    override fun advanceTick(clientTick: Long) {
        if (lastTick == clientTick) return
        lastTick = clientTick
        val next = if (ready()) ModuleAvailability.Available else waiting
        if (cached == next) return
        cached = next
        listeners.values.toList().forEach(Runnable::run)
    }

    override fun read(kind: LayoutKind): ModuleAvailability = cached

    override fun listen(changed: Runnable): AutoCloseable {
        val id = nextListener++
        listeners[id] = changed
        return AutoCloseable { listeners.remove(id) }
    }
}

/** Call only on the client, with Curios present and its common module metadata already registered. */
object CuriosClientIntegration {
    @JvmStatic
    fun registerClient(): ClientModuleRegistrationResult = ClientModules.register(
        CompatModuleDefinitions.curiosEquipment.id, CuriosModule.factory(), CuriosClientAvailability(),
    )

    /** Public registration path for an explicitly supplied, not-yet-frozen client directory. */
    fun registerClient(registry: ClientModuleRegistry.Builder, availability: ClientModuleAvailability): ClientModuleRegistrationResult = registry.register(
        CompatModuleDefinitions.curiosEquipment.id, CuriosModule.factory(), availability,
    )
}
