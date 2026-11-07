package com.nullsora.latticeui_compat.integration.curios.shared

import com.nullsora.latticeui.api.commands.CommandCodecs
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.LayoutKind

/** Common bounded semantic declarations. No target classes, client classes or inventory payloads. */
object CuriosCommands {
    private val index = CommandCodecs.int(0, Int.MAX_VALUE)
    private val identifier = CommandCodecs.text(256)
    private val revision = CommandCodecs.long(1, Long.MAX_VALUE)
    private val flag = CommandCodecs.boolean
    private val pageAndMode = CommandCodecs.pair(index, flag)
    private val read = pageAndMode.map({ ReadCuriosControls(it.first, it.second) }, { it.page to it.cosmetic })

    private val slot = CommandCodecs.pair(
        CommandCodecs.pair(identifier, index),
        CommandCodecs.pair(CommandCodecs.pair(flag, flag), CommandCodecs.pair(flag, flag)),
    )
    private val header = CommandCodecs.pair(
        CommandCodecs.pair(revision, CommandCodecs.pair(index, CommandCodecs.int(1, Int.MAX_VALUE))),
        CommandCodecs.pair(index, CommandCodecs.pair(CommandCodecs.int(0, 8), CommandCodecs.pair(flag, flag))),
    )
    val snapshot = CommandCodecs.pair(header, CommandCodecs.list(slot, 48)).map(
        { (head, rows) ->
            val decoded = rows.groupBy { it.first.first }.map { (id, values) ->
                CuriosControlGroup(id, values.map { (address, bits) ->
                    CuriosSlotControl(bits.first.first, address.second, bits.first.second, bits.second.first, bits.second.second)
                })
            }
            checked(CuriosControlsSnapshot(head.first.first, decoded, head.first.second.first, head.first.second.second,
                head.second.first, head.second.second.first, head.second.second.second.first, head.second.second.second.second))
        },
        { value ->
            checked(value) // Bound count before flatMap allocates, including server-authored DTOs.
            val head = (value.revision to (value.page to value.pages)) to
                (value.totalSlots to (value.columns to (value.hasCosmetics to value.cosmetic)))
            head to value.groups.flatMap { group -> group.slots.map { row ->
                (group.identifier to row.index) to ((row.rendering to row.active) to (row.cosmetic to row.toggleAllowed))
            } }
        },
    )
    private val set = CommandCodecs.pair(
        CommandCodecs.pair(CommandCodecs.pair(identifier, index), CommandCodecs.pair(revision, flag)), pageAndMode,
    ).map(
        { (target, page) -> SetCuriosRendering(target.first.first, target.first.second, target.second.first, target.second.second, page.first, page.second) },
        { value -> ((value.identifier to value.index) to (value.expectedRevision to value.rendering)) to (value.page to value.cosmetic) },
    )
    private val hosts = setOf(LayoutKind.BACKPACK, LayoutKind.SHARED_OVERLAY)
    val READ = CommandDefinition("latticeui_compat:curios_read_controls", "latticeui_compat:curios_equipment", 1, read, snapshot, hosts)
    val SET_RENDERING = CommandDefinition("latticeui_compat:curios_set_rendering", "latticeui_compat:curios_equipment", 1, set, snapshot, hosts)

    private fun checked(value: CuriosControlsSnapshot): CuriosControlsSnapshot {
        require(value.revision > 0 && value.pages > 0 && value.page in 0 until value.pages && value.totalSlots >= 0)
        require(value.groups.size <= 48)
        val groups = HashSet<String>()
        val addresses = HashSet<Pair<String, Int>>()
        var rows = 0
        for (group in value.groups) {
            require(groups.add(group.identifier) && group.slots.isNotEmpty())
            require(group.slots.size <= 48 - rows)
            rows += group.slots.size
            for (slot in group.slots) {
                require(slot.index >= 0 && addresses.add(group.identifier to slot.index))
                require(!slot.cosmetic || value.cosmetic && value.hasCosmetics)
            }
        }
        require(value.totalSlots >= rows)
        require(if (rows == 0) value.columns in 0..1 else value.columns in 1..minOf(8, rows))
        return value
    }
}
