package com.nullsora.latticeui_compat.integration.backpack.shared

import com.nullsora.latticeui.api.LayoutKind
import com.nullsora.latticeui.api.commands.CommandCodecs
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.shared.carried.MAX_CARRIED_EXTENSION_SLOTS

internal data class BackpackPage(val token: Long, val generation: Long)
internal data class ToggleBackpackUpgrade(val page: BackpackPage, val index: Int, val enable: Boolean)

internal object BackpackCommands {
    private val positive = CommandCodecs.long(1, Long.MAX_VALUE)
    private val page = CommandCodecs.pair(positive, positive).map(
        { (token, generation) -> BackpackPage(token, generation) }, { it.token to it.generation },
    )
    private val done = CommandCodecs.boolean.map({ require(it); Unit }, { true })
    private val hosts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY)

    val SORT = CommandDefinition("latticeui_compat:backpack_sort", BACKPACK_MODULE_ID, 1, page, done, hosts)
    val OPEN = CommandDefinition("latticeui_compat:backpack_native", BACKPACK_MODULE_ID, 1, page, done, hosts)
    val TOGGLE = CommandDefinition("latticeui_compat:backpack_toggle_upgrade", BACKPACK_MODULE_ID, 1,
        CommandCodecs.pair(page, CommandCodecs.pair(
            CommandCodecs.int(0, MAX_CARRIED_EXTENSION_SLOTS - 1), CommandCodecs.boolean,
        )).map(
            { (target, control) -> ToggleBackpackUpgrade(target, control.first, control.second) },
            { it.page to (it.index to it.enable) },
        ), done, hosts,
    )
}
