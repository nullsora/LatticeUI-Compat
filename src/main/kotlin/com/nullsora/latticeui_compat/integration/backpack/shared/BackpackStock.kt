package com.nullsora.latticeui_compat.integration.backpack.shared

import com.nullsora.latticeui.shared.carried.MAX_CARRIED_EXTENSION_SLOTS
import net.minecraft.resources.ResourceLocation
import java.nio.ByteBuffer

internal const val BACKPACK_MODULE_ID = "latticeui_compat:carried_backpack"
internal const val BACKPACK_VIEWPORT = "scrolling"
internal val BACKPACK_FAMILY = ResourceLocation.parse("latticeui_compat:sophisticated_backpack")
internal val BACKPACK_PRESENTATION = ResourceLocation.parse(BACKPACK_MODULE_ID)

internal fun storageKey(index: Int) = "storage/$index"
internal fun upgradeKey(index: Int) = "upgrade/$index"

/** Dimensions and control state only; contents and permissions travel with the host's real slots. */
internal data class BackpackStock(
    val columns: Int,
    val columnsTaken: Int,
    val rows: Int,
    val upgrades: List<UpgradeState>,
) {
    data class UpgradeState(val canDisable: Boolean, val enabled: Boolean)

    fun encode(): ByteArray = ByteBuffer.allocate(HEADER + upgrades.size).apply {
        put(FORMAT)
        put(columns.toByte())
        put(columnsTaken.toByte())
        putShort(rows.toShort())
        upgrades.forEach { upgrade ->
            val flags = (if (upgrade.canDisable) TOGGLE else 0) or (if (upgrade.enabled) ENABLED else 0)
            put(flags.toByte())
        }
    }.array()

    companion object {
        private const val FORMAT: Byte = 1
        private const val HEADER = 5
        private const val TOGGLE = 1
        private const val ENABLED = 2

        fun decode(bytes: ByteArray): BackpackStock? {
            if (bytes.size !in HEADER..HEADER + MAX_CARRIED_EXTENSION_SLOTS) return null
            val data = ByteBuffer.wrap(bytes)
            if (data.get() != FORMAT) return null
            val columns = data.get().toInt()
            val columnsTaken = data.get().toInt()
            val rows = data.short.toInt()
            if (columns !in 1..12 || columnsTaken !in 0..12 || columns + columnsTaken !in setOf(9, 12) ||
                rows !in 1..MAX_CARRIED_EXTENSION_SLOTS) return null
            val upgrades = buildList {
                while (data.hasRemaining()) {
                    val flags = data.get().toInt()
                    if (flags !in 0..3) return null
                    add(UpgradeState(flags and TOGGLE != 0, flags and ENABLED != 0))
                }
            }
            return BackpackStock(columns, columnsTaken, rows, upgrades)
        }
    }
}
