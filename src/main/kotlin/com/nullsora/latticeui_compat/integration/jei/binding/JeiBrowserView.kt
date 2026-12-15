package com.nullsora.latticeui_compat.integration.jei.binding

import net.minecraft.client.Minecraft

/** Immutable display description, not an ingredient/host authorization token. */
data class JeiBrowserView(
    val query: String = "",
    val caret: Int = 0,
    val anchor: Int = 0,
    val textFocused: Boolean = false,
    val saveError: String? = null,
    val notice: String? = null,
    val page: Int = 0,
    val pages: Int = 1,
    val cells: List<JeiBrowserCell> = emptyList(),
    val textStart: Int = 0,
    val unsaved: Boolean = false,
    val layout: JeiBrowserLayout? = null,
    val navigationPressed: Int? = null,
    val noResults: Boolean = false,
)

data class JeiBrowserCell(val index: Int, val x: Int, val y: Int, val width: Int, val height: Int)

/** Native font/clipboard boundary; no Minecraft lookup until an actual call. */
interface JeiBrowserText {
    fun width(text: String): Int
    fun clipboard(): String
    fun clipboard(text: String)
}

object NativeJeiBrowserText : JeiBrowserText {
    override fun width(text: String): Int = Minecraft.getInstance().font.width(text)
    override fun clipboard(): String = Minecraft.getInstance().keyboardHandler.clipboard
    override fun clipboard(text: String) { Minecraft.getInstance().keyboardHandler.clipboard = text }
}
