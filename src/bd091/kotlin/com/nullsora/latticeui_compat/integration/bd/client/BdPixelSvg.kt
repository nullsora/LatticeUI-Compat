package com.nullsora.latticeui_compat.integration.bd.client

import java.io.InputStream

/** Compixel's VectorIcon parser builds a DOM and Compose paths. Accept only the shipped
 * 24-unit pixel format instead: no XML processing, styles, references or arbitrary canvas sizes. */
internal object BdPixelSvg {
    private const val LIMIT = 4096
    private const val SIZE = 12
    private val document = Regex(
        """<svg xmlns="http://www\.w3\.org/2000/svg" viewBox="0 0 24 24" width="24" height="24" shape-rendering="crispEdges">\s*""" +
            """<path fill="currentColor" d="([MHhVvZz0-9 ,\s-]+)"\s*/>\s*</svg>"""
    )
    private val move = Regex("""M\s*(\d{1,2})[,\s]+(\d{1,2})""")
    private val line = Regex("""([HhVv])\s*(-?\d{1,2})""")

    fun read(input: InputStream): BdGlyph {
        val bytes = input.readNBytes(LIMIT + 1)
        require(bytes.size <= LIMIT)
        val path = requireNotNull(document.matchEntire(bytes.toString(Charsets.US_ASCII).trim())).groupValues[1].trim()
        // Non-zero winding at the centers of 2x2 source pixels. Overlapping strokes
        // (notably the workbench grid) must not be drawn twice with translucent ink.
        val winding = Array(SIZE) { IntArray(SIZE) }
        var pos = 0
        fun advance(token: MatchResult) {
            pos = token.range.last + 1
            while (pos < path.length && path[pos].isWhitespace()) pos++
        }
        while (pos < path.length) {
            val start = requireNotNull(move.matchAt(path, pos))
            val startX = start.groupValues[1].toInt()
            val startY = start.groupValues[2].toInt()
            require(startX <= 24 && startY <= 24)
            advance(start)
            var x = startX
            var y = startY
            fun edge(toX: Int, toY: Int) {
                require(toX in 0..24 && toY in 0..24 && (x == toX || y == toY))
                if (y != toY) {
                    val delta = if (y < toY) 1 else -1
                    for (row in minOf(y, toY) / 2 until maxOf(y, toY) / 2) {
                        for (col in x / 2 until SIZE) winding[row][col] += delta
                    }
                }
                x = toX
                y = toY
            }
            while (pos < path.length && path[pos] != 'z' && path[pos] != 'Z') {
                val segment = requireNotNull(line.matchAt(path, pos))
                val value = segment.groupValues[2].toInt()
                when (path[pos]) {
                    'h' -> edge(x + value, y)
                    'H' -> edge(value, y)
                    'v' -> edge(x, y + value)
                    'V' -> edge(x, value)
                }
                advance(segment)
            }
            require(pos < path.length)
            edge(startX, startY)
            pos++
            while (pos < path.length && path[pos].isWhitespace()) pos++
        }
        return mask(winding)
    }

    private fun mask(winding: Array<IntArray>): BdGlyph {
        val runs = mutableListOf<Int>()
        var left = SIZE
        var right = 0
        for ((y, row) in winding.withIndex()) {
            var x = 0
            while (x < SIZE) {
                val start = x
                while (x < SIZE && row[x] != 0) x++
                if (x == start) {
                    x++
                    continue
                }
                left = minOf(left, start)
                right = maxOf(right, x)
                runs.addAll(listOf(start, y, x - start, 1))
            }
        }
        require(runs.isNotEmpty())
        val top = runs[1]
        val height = runs[runs.size - 3] + 1 - top
        for (i in runs.indices step 4) {
            runs[i] -= left
            runs[i + 1] -= top
        }
        return BdGlyph(right - left, height, runs.toIntArray())
    }
}
