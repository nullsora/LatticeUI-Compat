package com.nullsora.latticeui_compat.integration.bd.shared

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.commands.CommandCodecs
import com.nullsora.latticeui.api.commands.CommandCodecs.pair
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.recipe.RecipeFillCommands
import net.minecraft.resources.ResourceLocation

internal const val BD_STORAGE = "latticeui_compat:bd_storage"
internal const val BD_CRAFT = "latticeui_compat:bd_crafting"
internal const val BD_MOD = "beyonddimensions"
internal const val COMPIXEL_MOD = "compixel"

internal enum class BdOperation {
    TAKE, TAKE_HALF, QUICK_MOVE, TAKE_ALL, PUT, PUT_MAIN, PUT_HOTBAR, PUT_SAME, FILL, FILL_ALL, DRAIN, DRAIN_ALL
}

internal data class BdSelection(val view: Long, val preference: String)
internal data class BdChoice(val preference: String, val name: String)
internal data class BdBinding(val generation: Long, val name: String)
internal data class BdTransfer(val generation: Long, val handle: Int, val action: BdOperation, val amount: Long)

/** Only server-issued handles cross back from the display. Never accept a client resource key. */
internal object BdCommands {
    private val hosts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY)
    private val number = CommandCodecs.long(1, Long.MAX_VALUE)
    private val index = CommandCodecs.int(0, Int.MAX_VALUE)
    private val preference = CommandCodecs.text(768)
    private val name = CommandCodecs.text(256)
    private val selection = pair(number, preference).map({ BdSelection(it.first, it.second) }, { it.view to it.preference })
    private val binding = pair(number, name).map({ BdBinding(it.first, it.second) }, { it.generation to it.name })
    private val choice = pair(preference, name).map({ BdChoice(it.first, it.second) }, { it.preference to it.name })
    private val operation = CommandCodecs.int(0, BdOperation.entries.lastIndex).map({ BdOperation.entries[it] }, { it.ordinal })

    fun choices(module: String) = CommandDefinition("$module/options", module, 1, index, CommandCodecs.list(choice, 9), hosts)
    fun select(module: String) = CommandDefinition("$module/select", module, 1, selection, binding, hosts, viewBinding = true)
    val clear = CommandDefinition("$BD_CRAFT/clear", BD_CRAFT, 1, number, CommandCodecs.boolean, hosts)
    val transfer = CommandDefinition("$BD_STORAGE/transfer", BD_STORAGE, 1,
        pair(pair(number, index), pair(operation, number)).map({
            BdTransfer(it.first.first, it.first.second, it.second.first, it.second.second)
        }, { (it.generation to it.handle) to (it.action to it.amount) }),
        CommandCodecs.long(0, Long.MAX_VALUE), hosts)
    val crafting = RecipeFillCommands(ResourceLocation.parse(BD_CRAFT), BD_CRAFT, hosts)
}
