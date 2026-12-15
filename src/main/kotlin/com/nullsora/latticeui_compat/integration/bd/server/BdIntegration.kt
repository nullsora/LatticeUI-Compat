package com.nullsora.latticeui_compat.integration.bd.server

import com.nullsora.latticeui.api.server.commands.ServerCommands
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlots
import com.nullsora.latticeui.api.server.recipe.ServerRecipeFills
import com.nullsora.latticeui_compat.integration.bd.craft.BdCrafting
import com.nullsora.latticeui_compat.integration.bd.shared.*
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import java.nio.ByteBuffer

internal object BdIntegration {
    fun register(bus: IEventBus) {
        bus.addListener { event: RegisterPayloadHandlersEvent -> registerBdStock(event, BdAccess::unsubscribe) }
        NeoForge.EVENT_BUS.addListener(BdAccess::membership)
        NeoForge.EVENT_BUS.addListener(BdAccess::tick)
        ServerModuleSlots.registerCursorOnly(BD_STORAGE)
        ServerModuleSlots.register(BD_CRAFT) { context ->
            val group = BdCrafting.slots(context)
            val generation = BdAccess.crafting(context.player, context.accessId)?.generation ?: 0L
            group.copy(metadata = ByteBuffer.allocate(8).putLong(generation).array())
        }
        for (module in listOf(BD_STORAGE, BD_CRAFT)) {
            ServerCommands.register(BdCommands.choices(module), BdAccess::choices)
            ServerCommands.register(BdCommands.select(module)) { context, request ->
                BdAccess.select(context, request, module == BD_CRAFT)
            }
        }
        ServerCommands.register(BdCommands.transfer, BdAccess::transfer)
        ServerCommands.register(BdCommands.clear, BdAccess::clear)
        ServerRecipeFills.register(BdCommands.crafting, BdCrafting::resolve)
    }
}
