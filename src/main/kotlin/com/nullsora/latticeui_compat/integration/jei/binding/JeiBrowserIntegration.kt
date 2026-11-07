package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.JeiQueries
import com.nullsora.latticeui_compat.integration.jei.target.QueryBridgeState

import com.nullsora.latticeui.api.client.ClientModuleAvailability
import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModuleRegistry
import com.nullsora.latticeui.api.client.ClientModules
import com.nullsora.latticeui.api.client.ModuleAvailability
import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** Tick owns native progress. Reads/listeners must never query, probe, or depend on an instance. */
class JeiBrowserAvailability(
    private val advance: (Long) -> QueryBridgeState = { tick -> JeiQueries.advanceTick(tick); JeiQueries.state() },
) : ClientModuleAvailability {
    private var cached: ModuleAvailability = ModuleAvailability.Waiting(Component.literal("Waiting for JEI runtime"))
    private var lastTick: Long? = null
    private var nextListener = 0L
    private val listeners = linkedMapOf<Long, Runnable>()

    override fun advanceTick(clientTick: Long) {
        if (lastTick == clientTick) return
        lastTick = clientTick
        val next = when (val state = advance(clientTick)) {
            is QueryBridgeState.Ready -> ModuleAvailability.Available
            is QueryBridgeState.Disabled -> ModuleAvailability.Unavailable(Component.literal("JEI independent queries disabled: ${state.failure.detail}. ${state.failure.recovery}"))
            is QueryBridgeState.WaitingForClient -> ModuleAvailability.Waiting(Component.literal("Waiting for JEI client: ${state.missing.map { it.name }.sorted().joinToString()}"))
            is QueryBridgeState.Probing -> ModuleAvailability.Waiting(Component.literal("Probing the current JEI runtime"))
            QueryBridgeState.NoRuntime -> ModuleAvailability.Waiting(Component.literal("Waiting for JEI runtime"))
        }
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

/** Call at client setup, only with JEI present, after the common module definition is registered. */
object JeiBrowserIntegration {
    private val skins = mapOf("compact_top" to ResourceLocation.parse("latticeui_compat:jei_compact_panel"))
    @JvmStatic
    fun registerClient(): ClientModuleRegistrationResult = ClientModules.register(
        CompatModuleDefinitions.jeiBrowser.id, JeiBrowserModule.factory(), JeiBrowserAvailability(),
        variantSkins = skins,
    )

    /** The same public registration path for an explicitly supplied, not-yet-frozen directory. */
    fun registerClient(registry: ClientModuleRegistry.Builder, availability: ClientModuleAvailability): ClientModuleRegistrationResult = registry.register(
        CompatModuleDefinitions.jeiBrowser.id, JeiBrowserModule.factory(), availability,
        variantSkins = skins,
    )
}
