package com.nullsora.latticeui_compat.integration.curios.binding.server

import com.nullsora.latticeui.api.carried.CarriedLocationProviders
import com.nullsora.latticeui.api.server.commands.ServerCommands
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlots
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCommands
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent

/** Call only after the optional target and its public module metadata are registered. */
object CuriosIntegration {
    private var registered = false

    @JvmStatic
    @Synchronized
    fun register() {
        if (registered) return
        CarriedLocationProviders.register(CuriosCarriedLocations)
        ServerModuleSlots.register(ACCESSORIES_ID, CuriosAccessories::slots)
        ServerCommands.register(CuriosCommands.SELECT_VIEW, CuriosAccessories::selectView)
        ServerCommands.register(CuriosCommands.SET_RENDERING, CuriosAccessories::setRendering)
        NeoForge.EVENT_BUS.addListener { event: PlayerEvent.PlayerLoggedOutEvent ->
            (event.entity as? ServerPlayer)?.let(CuriosSources::forget)
        }
        registered = true
    }
}
