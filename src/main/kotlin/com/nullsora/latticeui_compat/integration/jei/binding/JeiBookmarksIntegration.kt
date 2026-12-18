package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.client.*
import com.nullsora.latticeui_compat.CompatModuleDefinitions
import com.nullsora.latticeui_compat.integration.jei.target.*
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

class JeiBookmarksAvailability(
    private val advance: (Long) -> BookmarkState = { RuntimeJeiBookmarks.state() },
) : ClientModuleAvailability {
    private var cached: ModuleAvailability = ModuleAvailability.Waiting(Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting"))
    private var lastTick: Long? = null
    private var nextListener = 0L
    private val listeners = linkedMapOf<Long, Runnable>()
    override fun advanceTick(clientTick: Long) {
        if (lastTick == clientTick) return
        lastTick = clientTick
        val next = when (val state = advance(clientTick)) {
            is BookmarkState.Ready -> ModuleAvailability.Available
            is BookmarkState.Waiting -> ModuleAvailability.Waiting(Component.translatable("screen.latticeui_compat.jei_bookmarks.waiting_detail", state.detail))
            is BookmarkState.Unavailable -> ModuleAvailability.Unavailable(Component.translatable("screen.latticeui_compat.jei_bookmarks.unavailable", state.detail))
        }
        if (next != cached) {
            cached = next
            listeners.values.toList().forEach(Runnable::run)
        }
    }
    override fun read(kind: LayoutKind): ModuleAvailability = cached
    override fun listen(changed: Runnable): AutoCloseable {
        val id = nextListener++
        listeners[id] = changed
        return AutoCloseable { listeners.remove(id) }
    }
}

object JeiBookmarksIntegration {
    private val icon = ResourceLocation.withDefaultNamespace("book")
    fun registerClient(): ClientModuleRegistrationResult = ClientModules.register(
        CompatModuleDefinitions.jeiBookmarks.id, JeiBookmarksModule.factory(), JeiBookmarksAvailability(),
        taskbarIcon = icon,
    )
    fun registerClient(registry: ClientModuleRegistry.Builder, availability: ClientModuleAvailability): ClientModuleRegistrationResult = registry.register(
        CompatModuleDefinitions.jeiBookmarks.id, JeiBookmarksModule.factory(), availability,
        taskbarIcon = icon,
    )
}
