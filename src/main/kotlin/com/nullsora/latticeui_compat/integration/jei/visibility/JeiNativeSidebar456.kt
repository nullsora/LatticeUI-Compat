package com.nullsora.latticeui_compat.integration.jei.visibility

import mezz.jei.gui.ghost.GhostIngredientDragManager
import mezz.jei.gui.input.ClientInputHandler
import mezz.jei.gui.overlay.bookmarks.BookmarkDragManager
import mezz.jei.gui.overlay.bookmarks.BookmarkPreviewTooltipController
import mezz.jei.api.gui.handlers.IGuiProperties
import mezz.jei.api.runtime.IScreenHelper
import mezz.jei.common.util.ImmutableRect2i
import mezz.jei.gui.events.GuiEventHandler
import mezz.jei.gui.overlay.IngredientListOverlay
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay
import mezz.jei.gui.overlay.bookmarks.history.LookupHistoryOverlay
import mezz.jei.gui.overlay.ingredients.IngredientGridWithNavigation
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import java.util.stream.Collectors

/** Cancellation is not completion. No release, bookmark move, preference or search write is made. */
internal class JeiNativeCancellation(
    private val input: ClientInputHandler,
    private val bookmarks: BookmarkDragManager,
    private val preview: BookmarkPreviewTooltipController,
    private val ghosts: List<GhostIngredientDragManager>,
) {
    private val returning = GhostIngredientDragManager::class.java.getDeclaredField("ghostIngredientsReturning").apply { isAccessible = true }
    fun cancelInput() = input.onGuiChanged()
    fun clearTransient() {
        var failure: Throwable? = null
        fun attempt(action: () -> Unit) {
            try { action() } catch (problem: Throwable) {
                if (problem is VirtualMachineError || problem is ThreadDeath) throw problem
                val previous = failure
                if (previous == null) failure = problem else if (previous !== problem) previous.addSuppressed(problem)
            }
        }
        attempt { bookmarks.stopDrag() }
        attempt { preview.hide() }
        for (ghost in ghosts) attempt {
            try { ghost.stopDrag() } finally { (returning.get(ghost) as MutableList<*>).clear() }
        }
        failure?.let { throw it }
    }
}

/** A bound .456 object graph, checked once. No global runtime, toggle state or filter text access. */
internal class JeiNativeSidebar456(val gui: GuiEventHandler, val input: ClientInputHandler) : NativeJeiSidebar {
    val helper = member(gui, "screenHelper", IScreenHelper::class.java)
    private val right = member(gui, "ingredientListOverlay", IngredientListOverlay::class.java)
    private val left = member(gui, "bookmarkOverlay", BookmarkOverlay::class.java)
    private val cancellation: JeiNativeCancellation

    init {
        fun grid(owner: Any): IngredientGridWithNavigation = member(owner, "contents", IngredientGridWithNavigation::class.java)
        fun ghost(grid: IngredientGridWithNavigation) = member(grid, "ghostIngredientDragManager", GhostIngredientDragManager::class.java)
        val grids = listOf(grid(right), grid(left),
            grid(member(right, "lookupHistoryOverlay", LookupHistoryOverlay::class.java)),
            grid(member(left, "lookupHistoryOverlay", LookupHistoryOverlay::class.java)))
        cancellation = JeiNativeCancellation(input, member(left, "bookmarkDragManager", BookmarkDragManager::class.java),
            member(left, "previewTooltipController", BookmarkPreviewTooltipController::class.java), grids.map(::ghost).distinct())
    }

    override fun cancelInput() = cancellation.cancelInput()
    override fun clearTransient() = cancellation.clearTransient()

    override fun refresh(screen: Screen?, hidden: Boolean) {
        val current = Minecraft.getInstance().screen
        if (hidden && screen === current) apply(null) else restoreVisible(current)
    }

    fun restoreVisible(screen: Screen?) {
        val properties = screen?.let { helper.getGuiProperties(it).orElse(null) }
        val exclusions = screen?.let {
            helper.getGuiExclusionAreas(it).map(::ImmutableRect2i).collect(Collectors.toUnmodifiableSet())
        } ?: emptySet()
        // An old frame can overwrite exclusion areas as well as properties. Restore both together.
        apply(properties, exclusions)
    }

    private fun apply(properties: IGuiProperties?, exclusions: Set<ImmutableRect2i>? = null) {
        var failure: Throwable? = null
        for (updater in listOf({ right.screenPropertiesUpdater }, { left.screenPropertiesUpdater })) {
            try {
                val update = updater().updateGuiProperties(properties)
                if (exclusions != null) update.updateExclusionAreas(exclusions)
                update.forceUpdate()
            } catch (problem: Throwable) {
                if (problem is VirtualMachineError || problem is ThreadDeath) throw problem
                val previous = failure
                if (previous == null) failure = problem else if (previous !== problem) previous.addSuppressed(problem)
            }
        }
        failure?.let { throw it }
    }

    private fun <T> member(owner: Any, name: String, type: Class<T>): T {
        // Expected owner classes are fixed above; do not enumerate an arbitrary third-party object graph.
        val declaring = when (owner) {
            is GuiEventHandler -> GuiEventHandler::class.java
            is IngredientListOverlay -> IngredientListOverlay::class.java
            is BookmarkOverlay -> BookmarkOverlay::class.java
            is LookupHistoryOverlay -> LookupHistoryOverlay::class.java
            is IngredientGridWithNavigation -> IngredientGridWithNavigation::class.java
            else -> error("Unknown native JEI visibility owner")
        }
        return type.cast(declaring.getDeclaredField(name).apply { isAccessible = true }.get(owner))
    }
}
