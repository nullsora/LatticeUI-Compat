package com.nullsora.latticeui_compat.integration.curios.shared

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.commands.CommandCodecs
import com.nullsora.latticeui.api.commands.CommandDefinition

internal data class SelectCuriosView(val generation: Long, val selection: CuriosViewRequest)
internal data class SetCuriosRendering(val generation: Long, val key: String, val rendering: Boolean)

/** Only controls use commands; all item interactions go through host Slots and cursor. */
internal object CuriosCommands {
    private val generation = CommandCodecs.long(1, Long.MAX_VALUE)
    private val flag = CommandCodecs.boolean
    private val hosts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY)
    private val done = flag.map({ require(it); Unit }, { true })

    val SELECT_VIEW = CommandDefinition("latticeui_compat:curios_select_view", ACCESSORIES_ID, 1,
        CommandCodecs.pair(generation, CommandCodecs.pair(CommandCodecs.int(MAX_CURIO_STRIP_SLOTS, Int.MAX_VALUE), flag)).map(
            { (generation, view) -> SelectCuriosView(generation, CuriosViewRequest(view.first, view.second)) },
            { it.generation to (it.selection.tailStart to it.selection.cosmetic) },
        ), done, hosts,
    )

    val SET_RENDERING = CommandDefinition("latticeui_compat:curios_accessories_rendering", ACCESSORIES_ID, 1,
        CommandCodecs.pair(generation, CommandCodecs.pair(CommandCodecs.text(128), flag)).map(
            { (generation, slot) -> SetCuriosRendering(generation, slot.first, slot.second) },
            { it.generation to (it.key to it.rendering) },
        ), done, hosts,
    )
}
