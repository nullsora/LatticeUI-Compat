package com.nullsora.latticeui_compat.integration.curios.client

import com.nullsora.latticeui_compat.integration.curios.CuriosDisplayPage
import com.nullsora.latticeui_compat.integration.curios.CuriosNativeDisplay
import net.minecraft.client.Minecraft

/** Client-only native read seam; no methods can insert, extract or toggle game state. */
fun interface CuriosClientView {
    fun read(page: Int, cosmetic: Boolean): CuriosDisplayPage?
}

/** Client-only selection of the already synchronized native player state. */
object NativeCuriosClientView : CuriosClientView {
    override fun read(page: Int, cosmetic: Boolean): CuriosDisplayPage? =
        Minecraft.getInstance().player?.let { CuriosNativeDisplay.read(it, page, cosmetic) }
}
