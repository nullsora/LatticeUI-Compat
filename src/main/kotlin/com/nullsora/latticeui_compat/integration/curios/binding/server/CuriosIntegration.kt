package com.nullsora.latticeui_compat.integration.curios.binding.server

import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands

import com.nullsora.latticeui.api.server.commands.ServerCommands
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.common.NeoForge
import top.theillusivec4.curios.api.event.SlotModifiersUpdatedEvent

/** Call only after the optional target and its public module metadata are registered. */
object CuriosIntegration {
    private var registered = false

    @JvmStatic
    @Synchronized
    fun register() {
        if (registered) return
        ServerCommands.register(CuriosCommands.READ) { context, request ->
            CuriosControls.read(context.sender, request.page, request.cosmetic)
        }
        ServerCommands.register(CuriosCommands.SET_RENDERING) { context, request ->
            CuriosControls.setRendering(context.sender, request)
        }
        NeoForge.EVENT_BUS.addListener { event: SlotModifiersUpdatedEvent ->
            val player = event.entity as? ServerPlayer
            if (player != null) {
                if (player.server.isSameThread) CuriosControls.invalidate(player)
                else player.server.execute { CuriosControls.invalidate(player) }
            }
        }
        registered = true
    }
}
