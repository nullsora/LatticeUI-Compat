package com.nullsora.latticeui_compat.integration.curios.shared

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

internal const val ACCESSORIES_ID = "latticeui_compat:curios_accessories"
internal const val MAX_PAGE_SLOTS = 48

internal data class CuriosAddress(val identifier: String, val index: Int, val cosmetic: Boolean) {
    val key: String
        get() {
            val prefix = "${if (cosmetic) 'c' else 'f'}:$index:"
            val literal = "i:$identifier"
            if (literal.length + prefix.length <= 128 && LITERAL.matches(identifier)) return prefix + literal
            val hash = MessageDigest.getInstance("SHA-256").digest(identifier.toByteArray(Charsets.UTF_8))
            return prefix + "h:" + HexFormat.of().formatHex(hash)
        }

    companion object {
        private val LITERAL = Regex("[A-Za-z0-9_.:/-]+")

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

internal data class CuriosPageRequest(val page: Int = 0, val cosmetic: Boolean = false)
internal data class CuriosCellFlags(val active: Boolean, val rendering: Boolean, val toggleAllowed: Boolean)

/** The dynamic stock carries these display flags atomically alongside ordered true slot keys.
 * No item, position authority, or client-selected generation lives in this metadata. */
internal data class CuriosPage(
    val selected: CuriosPageRequest,
    val pages: Int,
    val columns: Int,
    val hasCosmetics: Boolean,
    val cells: List<CuriosCellFlags>,
) {
    fun encode(): ByteArray = ByteBuffer.allocate(HEADER_SIZE + cells.size).apply {
        put(FORMAT)
        putInt(selected.page)
        putInt(pages)
        put(columns.toByte())
        put(((if (selected.cosmetic) COSMETIC else 0) or (if (hasCosmetics) HAS_COSMETICS else 0)).toByte())
        cells.forEach { flags ->
            put(((if (flags.active) ACTIVE else 0) or (if (flags.rendering) RENDERING else 0) or
                (if (flags.toggleAllowed) TOGGLE else 0)).toByte())
        }
    }.array()

    companion object {
        private const val FORMAT: Byte = 1
        private const val HEADER_SIZE = 11
        private const val COSMETIC = 1
        private const val HAS_COSMETICS = 2
        private const val ACTIVE = 1
        private const val RENDERING = 2
        private const val TOGGLE = 4

        fun decode(bytes: ByteArray, slotCount: Int): CuriosPage? {
            if (slotCount !in 0..MAX_PAGE_SLOTS || bytes.size != HEADER_SIZE + slotCount) return null
            val data = ByteBuffer.wrap(bytes)
            if (data.get() != FORMAT) return null
            val page = data.int
            val pages = data.int
            val columns = data.get().toInt()
            val flags = data.get().toInt()
            if (pages <= 0 || page !in 0 until pages || flags !in 0..3) return null
            val cosmetic = flags and COSMETIC != 0
            val hasCosmetics = flags and HAS_COSMETICS != 0
            if (cosmetic && !hasCosmetics) return null
            if (slotCount == 0 && (columns != 0 || page != 0 || pages != 1)) return null
            if (slotCount > 0 && (columns !in 1..minOf(8, slotCount) || slotCount > columns * 8)) return null
            val cells = ArrayList<CuriosCellFlags>(slotCount)
            repeat(slotCount) {
                val bits = data.get().toInt()
                if (bits !in 0..7) return null
                cells += CuriosCellFlags(bits and ACTIVE != 0, bits and RENDERING != 0, bits and TOGGLE != 0)
            }
            return CuriosPage(CuriosPageRequest(page, cosmetic), pages, columns, hasCosmetics, cells)
        }
    }
}
