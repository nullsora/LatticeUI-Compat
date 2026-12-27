package com.nullsora.latticeui_compat.integration.bd.client

import com.nullsora.latticeui.api.client.ModuleFrameTint
import com.nullsora.latticeui_compat.integration.bd.shared.BdVersion

/** No Compose, scheme or upstream icon types cross the version boundary. */
interface BdClientArt {
    fun colors(): BdFrameColors
    fun glyph(icon: BdIcon): BdGlyph
    fun resourcesReloaded()
}

internal fun loadBdClientArt(version: BdVersion): BdClientArt {
    val name = when (version) {
        BdVersion.V080 -> "com.nullsora.latticeui_compat.integration.bd.client.Bd080Art"
        BdVersion.V091 -> "com.nullsora.latticeui_compat.integration.bd.client.Bd091Art"
    }
    return Class.forName(name).asSubclass(BdClientArt::class.java).getConstructor().newInstance()
}

class BdFrameColors(
    val outline: Int, val light: Int, val dark: Int,
    val window: Int, val screen: Int, val sunken: Int, val surface: Int,
    val text: Int, val muted: Int, val accent: Int, val bright: Int, val online: Int,
    val activeEdge: Int, val hoverEdge: Int,
    val slot: Int, val shadow: Int, val highlight: Int, val marker: Int,
    val amountColor: Int, val amountShadow: Int,
)

enum class BdIcon(val fallback: String) {
    Main("S"), Crafting("#"), Switch("~"), Close("x"), Info("i"),
    Search("?"), Funnel("F"), Pencil("#"), ToStorage("+"),
    ArrowUp("^"), ArrowDown("v"), ArrowRight(">"),
    ChevronLeft("<"), ChevronRight(">"), ChevronDown("v"),
}

/** Disjoint (x, y, width, height) GUI-pixel rectangles. Empty runs select the text fallback. */
class BdGlyph(val width: Int, val height: Int, val runs: IntArray)

internal class BdTheme(val art: BdClientArt) {
    val frameTint = ModuleFrameTint()
    lateinit var colors: BdFrameColors
        private set

    fun refresh() {
        colors = art.colors()
        frameTint.argb = colors.window
    }
}
