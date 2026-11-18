package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui_compat.integration.jei.target.*

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.client.ModuleInput
import net.minecraft.client.gui.GuiGraphics

/**
 * Browser scheduling boundary, not a second search engine. Results retain their JEI typed list
 * and stamp. Supplied ports can control an input/tick test without claiming native semantics.
 * Renderer/runtime handles are deliberately absent. Type availability is owned by client setup,
 * independently of whether any expanded browser instance has been created.
 */
interface JeiBrowserQueries {
    fun advanceTick(clientTick: Long)
    fun query(rawText: String): QueryResult
    fun isCurrent(result: QueryResult.Ready): Boolean

    fun dimensions(result: QueryResult.Ready, index: Int): EntryCallResult<IngredientDimensions> = EntryCallResult.Stale

    /** Preserve the original key/scan/modifiers at this boundary; never infer R/U in the browser. */
    fun actionForInput(input: ModuleInput.KeyPressed): EntryCallResult<NativeQueryAction?> = EntryCallResult.Stale
    fun actionForMouse(input: ModuleInput.PointerPressed): EntryCallResult<NativeQueryAction?> = EntryCallResult.Stale
    fun bookmarkForInput(input: ModuleInput.KeyPressed): EntryCallResult<Boolean> = EntryCallResult.Stale
    fun bookmarkForMouse(input: ModuleInput.PointerPressed): EntryCallResult<Boolean> = EntryCallResult.Stale
    fun toggleBookmark(result: QueryResult.Ready, index: Int): EntryCallResult<Boolean> = EntryCallResult.Stale

    /** Only inside ModuleClientContext.openNativePage; Completed is not page-return evidence. */
    fun open(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> = EntryCallResult.Stale
    fun render(result: QueryResult.Ready, index: Int, gui: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit> = EntryCallResult.Stale
    fun tooltip(result: QueryResult.Ready, index: Int, gui: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit> = EntryCallResult.Stale
}

/** No work at initialization/registration; all real queries still go through the fixed bridge. */
object RuntimeJeiBrowserQueries : JeiBrowserQueries {
    override fun advanceTick(clientTick: Long) = JeiQueries.advanceTick(clientTick)
    override fun query(rawText: String): QueryResult = JeiQueries.query(rawText)
    override fun isCurrent(result: QueryResult.Ready): Boolean = JeiQueries.isCurrent(result)
    override fun dimensions(result: QueryResult.Ready, index: Int): EntryCallResult<IngredientDimensions> = JeiQueries.dimensions(result, index)

    override fun actionForInput(input: ModuleInput.KeyPressed): EntryCallResult<NativeQueryAction?> =
        // The fixed public JEI API takes a Key and checks current modifiers itself. There is no
        // invented (key, scan, modifiers) JEI overload or synthetic global keyboard-state change.
        JeiQueries.actionForKey(InputConstants.getKey(input.keyCode, input.scanCode))

    override fun actionForMouse(input: ModuleInput.PointerPressed): EntryCallResult<NativeQueryAction?> =
        JeiQueries.actionForKey(InputConstants.Type.MOUSE.getOrCreate(input.button))

    override fun bookmarkForInput(input: ModuleInput.KeyPressed): EntryCallResult<Boolean> =
        JeiQueries.bookmarkActionForKey(InputConstants.getKey(input.keyCode, input.scanCode))
    override fun bookmarkForMouse(input: ModuleInput.PointerPressed): EntryCallResult<Boolean> =
        JeiQueries.bookmarkActionForKey(InputConstants.Type.MOUSE.getOrCreate(input.button))
    override fun toggleBookmark(result: QueryResult.Ready, index: Int): EntryCallResult<Boolean> = JeiQueries.toggleBookmark(result, index)

    override fun open(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> =
        JeiQueries.show(result, index, action)
    override fun render(result: QueryResult.Ready, index: Int, gui: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit> = JeiQueries.render(result, index, gui, x, y)
    override fun tooltip(result: QueryResult.Ready, index: Int, gui: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit> = JeiQueries.drawTooltip(result, index, gui, screenX, screenY)
}
