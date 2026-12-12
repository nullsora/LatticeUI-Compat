package com.nullsora.latticeui_compat.integration.curios.shared

import com.nullsora.latticeui.api.server.inventory.ServerModuleSlots
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

internal const val ACCESSORIES_ID = "latticeui_compat:curios_accessories"
internal const val MAX_CURIO_STRIP_SLOTS = 32
internal const val MAX_CURIO_TAIL_SLOTS = ServerModuleSlots.MAX_SLOTS_PER_GROUP - MAX_CURIO_STRIP_SLOTS

internal data class CuriosAddress(val identifier: String, val index: Int, val cosmetic: Boolean) {
    val key: String
        get() {
            val prefix = "${if (cosmetic) 'c' else 'f'}:$index:"
            return prefix + identifierKey(identifier, 128 - prefix.length)
        }

    companion object {
        private val LITERAL = Regex("[A-Za-z0-9_.:/-]+")
        private val HASH = Regex("[a-f0-9]{64}")

        fun identifierKey(identifier: String, maximum: Int): String {
            val literal = "i:$identifier"
            if (literal.length <= maximum && LITERAL.matches(identifier)) return literal
            val hash = MessageDigest.getInstance("SHA-256").digest(identifier.toByteArray(Charsets.UTF_8))
            return "h:" + HexFormat.of().formatHex(hash)
        }

        fun isIdentifierKey(key: String): Boolean = when {
            key.startsWith("i:") -> LITERAL.matches(key.substring(2))
            key.startsWith("h:") -> HASH.matches(key.substring(2))
            else -> false
        }

        fun identifierFromKey(key: String, maximum: Int, identifiers: () -> Iterable<String>): String? = when {
            key.startsWith("i:") && isIdentifierKey(key) && key.length <= maximum -> key.substring(2)
            key.startsWith("h:") && isIdentifierKey(key) ->
                identifiers().singleOrNull { identifierKey(it, maximum) == key }
            else -> null
        }

        fun fromKey(key: String, nativeIdentifiers: () -> Iterable<String>): CuriosAddress? {
            val parts = key.split(':', limit = 4)
            if (parts.size != 4 || parts[0] !in setOf("f", "c")) return null
            val index = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val cosmetic = parts[0] == "c"
            return when (parts[2]) {
                "i" -> CuriosAddress(parts[3], index, cosmetic).takeIf { it.key == key }
                "h" -> nativeIdentifiers().firstNotNullOfOrNull { id ->
                    CuriosAddress(id, index, cosmetic).takeIf { it.key == key }
                }
                else -> null
            }
        }
    }
}

internal data class CuriosViewRequest(val tailStart: Int = MAX_CURIO_STRIP_SLOTS, val cosmetic: Boolean = false)
internal data class CuriosCellFlags(val active: Boolean, val rendering: Boolean, val toggleAllowed: Boolean)

/** Display flags for the fixed prefix followed by a bounded window of the remaining real slots.
 * No item, position authority, or client-selected generation lives in this metadata. */
internal data class CuriosStock(
    val selected: CuriosViewRequest,
    val total: Int,
    val hasCosmetics: Boolean,
    val cells: List<CuriosCellFlags>,
) {
    fun stockIndex(logicalIndex: Int): Int? {
        if (logicalIndex !in 0 until total) return null
        if (logicalIndex < MAX_CURIO_STRIP_SLOTS) return logicalIndex
        val tailOffset = logicalIndex - selected.tailStart
        return tailOffset.takeIf { it in 0 until (cells.size - MAX_CURIO_STRIP_SLOTS) }
            ?.plus(MAX_CURIO_STRIP_SLOTS)
    }

    fun windowStart(logicalIndex: Int): Int = windowStart(total, logicalIndex)

    fun encode(): ByteArray = ByteBuffer.allocate(HEADER_SIZE + cells.size).apply {
        put(FORMAT)
        putInt(selected.tailStart)
        putInt(total)
        put(((if (selected.cosmetic) COSMETIC else 0) or (if (hasCosmetics) HAS_COSMETICS else 0)).toByte())
        cells.forEach { flags ->
            put(((if (flags.active) ACTIVE else 0) or (if (flags.rendering) RENDERING else 0) or
                (if (flags.toggleAllowed) TOGGLE else 0)).toByte())
        }
    }.array()

    companion object {
        private const val FORMAT: Byte = 2
        private const val HEADER_SIZE = 10
        private const val COSMETIC = 1
        private const val HAS_COSMETICS = 2
        private const val ACTIVE = 1
        private const val RENDERING = 2
        private const val TOGGLE = 4

        fun windowStart(total: Int, logicalIndex: Int): Int =
            logicalIndex.coerceIn(MAX_CURIO_STRIP_SLOTS, maxOf(MAX_CURIO_STRIP_SLOTS, total - MAX_CURIO_TAIL_SLOTS))

        fun decode(bytes: ByteArray, slotCount: Int): CuriosStock? {
            if (slotCount !in 0..ServerModuleSlots.MAX_SLOTS_PER_GROUP || bytes.size != HEADER_SIZE + slotCount) return null
            val data = ByteBuffer.wrap(bytes)
            if (data.get() != FORMAT) return null
            val tailStart = data.int
            val total = data.int
            val flags = data.get().toInt()
            if (total < 0 || tailStart != windowStart(total, tailStart) ||
                slotCount != minOf(total, ServerModuleSlots.MAX_SLOTS_PER_GROUP) || flags !in 0..3) return null
            val cosmetic = flags and COSMETIC != 0
            val hasCosmetics = flags and HAS_COSMETICS != 0
            if (cosmetic && !hasCosmetics || hasCosmetics && total == 0) return null
            val cells = ArrayList<CuriosCellFlags>(slotCount)
            repeat(slotCount) {
                val bits = data.get().toInt()
                if (bits !in 0..7) return null
                cells += CuriosCellFlags(bits and ACTIVE != 0, bits and RENDERING != 0, bits and TOGGLE != 0)
            }
            return CuriosStock(CuriosViewRequest(tailStart, cosmetic), total, hasCosmetics, cells)
        }
    }
}
