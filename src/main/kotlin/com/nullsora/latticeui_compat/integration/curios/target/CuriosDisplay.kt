package com.nullsora.latticeui_compat.integration.curios.target

import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.common.CuriosConfig

/** Borrowed native synchronized display data, never a Slot or an editable inventory copy. */
data class CuriosDisplayRow(
    val identifier: String,
    val index: Int,
    val cosmetic: Boolean,
    val rendering: Boolean,
    val active: Boolean,
    val toggleAllowed: Boolean,
    val stack: ItemStack,
)

data class CuriosDisplayPage(
    val page: Int,
    val pages: Int,
    val totalSlots: Int,
    val columns: Int,
    val hasCosmetics: Boolean,
    val rows: List<CuriosDisplayRow>,
)

/** One read-only projection implementation for the client binding, production server controls
 * and real-player tests. Each caller reads its own side's current Curios data. */
object CuriosNativeDisplay {
    fun read(player: Player, page: Int = 0, cosmetic: Boolean = false): CuriosDisplayPage? {
        if (player.isRemoved || !player.isAlive) return null
        val inventory = CuriosApi.getCuriosInventory(player).orElse(null) ?: return null
        val visible = inventory.curios.entries.filter { it.value.isVisible }
        val totalSlots = visible.sumOf { (_, group) ->
            (if (cosmetic && group.hasCosmetic()) group.cosmeticStacks else group.stacks).slots
        }
        val pageSize = CuriosConfig.SERVER.maxSlotsPerPage.get().coerceIn(1, 48)
        val pages = if (totalSlots == 0) 1 else (totalSlots - 1) / pageSize + 1
        val currentPage = page.coerceIn(0, pages - 1)
        var skip = currentPage * pageSize
        var remaining = pageSize
        val rows = ArrayList<CuriosDisplayRow>(minOf(pageSize, totalSlots))
        for ((identifier, group) in visible) {
            if (remaining == 0) break
            val cosmeticGroup = cosmetic && group.hasCosmetic()
            val stacks = if (cosmeticGroup) group.cosmeticStacks else group.stacks
            if (skip >= stacks.slots) {
                skip -= stacks.slots
                continue
            }
            val count = minOf(stacks.slots - skip, remaining)
            val renders = group.renders
            val activeStates = group.activeStates
            val toggleAllowed = group.canToggleRendering()
            for (index in skip until skip + count) {
                // A partially synchronized target is unavailable, not repaired or filled
                // with invented control flags. Borrow stacks only for this actual page.
                val rendering = renders.getOrNull(index) ?: return null
                val active = activeStates.getOrNull(index) ?: return null
                rows += CuriosDisplayRow(identifier, index, cosmeticGroup, rendering, active, toggleAllowed,
                    stacks.getStackInSlot(index))
            }
            remaining -= count
            skip = 0
        }
        val minimumColumns = CuriosConfig.SERVER.minimumColumns.get().coerceIn(1, 8)
        val columns = ((rows.size + 7) / 8).coerceIn(minOf(rows.size, minimumColumns), 8)
        return CuriosDisplayPage(currentPage, pages, totalSlots, columns, visible.any { it.value.hasCosmetic() }, rows)
    }
}
