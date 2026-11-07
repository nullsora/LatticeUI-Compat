package com.nullsora.latticeui_compat.integration.curios.shared

/** Bounded semantic command data, shared without loading Curios or either side's runtime. */
data class ReadCuriosControls(val page: Int = 0, val cosmetic: Boolean = false)
data class SetCuriosRendering(
    val identifier: String,
    val index: Int,
    val expectedRevision: Long,
    val rendering: Boolean,
    val page: Int = 0,
    val cosmetic: Boolean = false,
)
data class CuriosSlotControl(
    val rendering: Boolean,
    val index: Int = 0,
    val active: Boolean = true,
    val cosmetic: Boolean = false,
    val toggleAllowed: Boolean = true,
)
data class CuriosControlGroup(val identifier: String, val slots: List<CuriosSlotControl>)
data class CuriosControlsSnapshot(
    val revision: Long,
    val groups: List<CuriosControlGroup>,
    val page: Int = 0,
    val pages: Int = 1,
    val totalSlots: Int = groups.sumOf { it.slots.size },
    val columns: Int = 1,
    val hasCosmetics: Boolean = false,
    val cosmetic: Boolean = false,
)
