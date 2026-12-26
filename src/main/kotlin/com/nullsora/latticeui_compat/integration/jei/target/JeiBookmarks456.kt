package com.nullsora.latticeui_compat.integration.jei.target

import com.mojang.blaze3d.platform.InputConstants
import mezz.jei.api.runtime.IJeiRuntime
import mezz.jei.api.runtime.IBookmarkOverlay
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.gui.bookmarks.IBookmark
import mezz.jei.gui.bookmarks.BookmarkList
import mezz.jei.gui.bookmarks.IngredientBookmark
import mezz.jei.gui.bookmarks.RecipeBookmark
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay
import mezz.jei.gui.overlay.elements.IElement
import mezz.jei.gui.overlay.elements.IngredientBookmarkElement
import mezz.jei.gui.overlay.elements.RecipeBookmarkElement
import net.minecraft.client.gui.GuiGraphics
import java.util.IdentityHashMap

/** The .456 native list protocol is shared by .484. The runtime facade owns client lifetime. */
internal class JeiBookmarks456(runtime: IJeiRuntime, private val bindingGeneration: Long) : JeiBookmarks {
    private var runtime: IJeiRuntime? = runtime
    private var current: BookmarkSnapshot? = null
    private var nativeEntries: List<IBookmark> = emptyList()
    private var revision = 0L
    private var nativeList: BookmarkList? = null
    private val nativeElements = IdentityHashMap<IBookmark, IElement<*>>()
    private val entryIndices = IdentityHashMap<BookmarkEntry, Int>()

    override fun state(): BookmarkState = when (val result = read()) {
        is BookmarkRead.Ready -> BookmarkState.Ready(result.snapshot.stamp)
        is BookmarkRead.Unavailable -> result.state
    }
    override fun read(): BookmarkRead {
        val runtime = runtime ?: return BookmarkRead.Unavailable(BookmarkState.Unavailable("Bookmark binding was retired"))
        if (runtime.javaClass.name != "mezz.jei.library.runtime.JeiRuntime") {
            return BookmarkRead.Unavailable(BookmarkState.Unavailable("Unknown JEI runtime"))
        }
        val overlay: IBookmarkOverlay? = runtime.bookmarkOverlay
        if (overlay?.javaClass != BookmarkOverlay::class.java) {
            return BookmarkRead.Unavailable(BookmarkState.Unavailable("Unknown native bookmark overlay"))
        }
        val list = (overlay as BookmarkOverlay).bookmarkList
        if (list.javaClass != BookmarkList::class.java || (nativeList != null && nativeList !== list)) {
            return BookmarkRead.Unavailable(BookmarkState.Unavailable("Unknown or replaced native bookmark list"))
        }
        nativeList = list
        val elements = list.elements
        val previous = current
        // Unchanged reads only compare the last validated native identities and visibility.
        // Do not re-project bookmarks or repeat type/membership probes for every rendered cell.
        if (previous != null && elements.size == nativeEntries.size && elements.indices.all {
            elements[it] === nativeElements[nativeEntries[it]] && nativeEntries[it].isVisible == previous.entries[it].visible
        }) return BookmarkRead.Ready(previous)

        val bookmarks = probeElements(list, elements)
        val visible = bookmarks.map { it.isVisible }
        val entries = bookmarks.mapIndexed { index, bookmark ->
            when (bookmark) {
                is IngredientBookmark<*> -> BookmarkEntry(BookmarkKind.INGREDIENT, label(runtime, bookmark.ingredient), visible[index])
                is RecipeBookmark<*, *> -> recipeEntry(bookmark, visible[index])
                else -> error("Unknown native bookmark type: ${bookmark.javaClass.name}")
            }
        }
        if (this.runtime !== runtime) {
            return BookmarkRead.Unavailable(BookmarkState.Unavailable("Bookmark binding was retired during metadata collection"))
        }
        val latest = list.elements
        if (current !== previous || runtime.bookmarkOverlay !== overlay || overlay.bookmarkList !== list ||
            latest.size != elements.size || latest.indices.any { latest[it] !== elements[it] || bookmarks[it].isVisible != visible[it] }) {
            return BookmarkRead.Unavailable(BookmarkState.Waiting("Native bookmark data changed during metadata collection"))
        }
        if (previous != null) revision++
        nativeEntries = bookmarks
        nativeElements.clear()
        entryIndices.clear()
        bookmarks.forEachIndexed { index, bookmark ->
            nativeElements[bookmark] = elements[index]
            entryIndices[entries[index]] = index
        }
        val snapshot = BookmarkSnapshot(BookmarkStamp(bindingGeneration, revision), entries)
        current = snapshot
        return BookmarkRead.Ready(snapshot)
    }

    private fun probeElements(list: BookmarkList, elements: List<IElement<*>>): List<IBookmark> {
        val seen = java.util.Collections.newSetFromMap(IdentityHashMap<IBookmark, Boolean>())
        return elements.map { element ->
            check(element.javaClass == IngredientBookmarkElement::class.java || element.javaClass == RecipeBookmarkElement::class.java) {
                "Unknown native bookmark element: ${element.javaClass.name}"
            }
            val bookmark = element.bookmark.orElseThrow { IllegalStateException("Native bookmark element has no bookmark") }
            val expected = if (element.javaClass == IngredientBookmarkElement::class.java) IngredientBookmark::class.java else RecipeBookmark::class.java
            check(bookmark.javaClass == expected && bookmark.element === element && list.contains(bookmark) && seen.add(bookmark)) {
                "Native bookmark element does not belong to its authoritative list"
            }
            check(nativeElements[bookmark]?.let { it === element } != false) { "Native bookmark element was replaced" }
            bookmark
        }
    }

    private fun <T> label(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>): String =
        runtime.ingredientManager.getIngredientHelper(ingredient.type).getDisplayName(ingredient.ingredient)

    private fun <R, I> recipeEntry(bookmark: RecipeBookmark<R, I>, visible: Boolean): BookmarkEntry {
        val category = bookmark.recipeCategory
        val title = category.title.string
        return BookmarkEntry(BookmarkKind.RECIPE, title, visible, category.recipeType.uid.toString(), title,
            category.getRegistryName(bookmark.recipe)?.toString() ?: error("Native recipe bookmark has no recipe identity"))
    }
    override fun isCurrent(snapshot: BookmarkSnapshot) = snapshot === current

    private fun verifyNative(snapshot: BookmarkSnapshot): Boolean =
        isCurrent(snapshot) && (read() as? BookmarkRead.Ready)?.snapshot === snapshot

    override fun dimensions(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<IngredientDimensions> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!isCurrent(snapshot)) return EntryCallResult.Stale
        val index = entryIndices[entry] ?: return EntryCallResult.Stale
        val size = JeiTypedEntries.dimensions(runtime, nativeEntries[index].element.typedIngredient)
        check(size.width > 0 && size.height > 0) { "Native renderer dimensions must be positive" }
        return if (isCurrent(snapshot)) EntryCallResult.Completed(size) else EntryCallResult.Stale
    }
    override fun render(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!isCurrent(snapshot)) return EntryCallResult.Stale
        val index = entryIndices[entry] ?: return EntryCallResult.Stale
        val bookmark = nativeEntries[index]
        JeiTypedEntries.render(runtime, bookmark.element.typedIngredient, gui, x, y)
        if (this.runtime !== runtime || !isCurrent(snapshot)) return EntryCallResult.Stale
        if (bookmark is RecipeBookmark<*, *>) drawRecipeBadge(runtime, bookmark, gui, x, y)
        return if (isCurrent(snapshot)) EntryCallResult.Completed(Unit) else EntryCallResult.Stale
    }

    private fun drawRecipeBadge(runtime: IJeiRuntime, bookmark: RecipeBookmark<*, *>, gui: GuiGraphics, x: Int, y: Int) {
        val size = JeiTypedEntries.dimensions(runtime, bookmark.displayIngredient)
        val side = minOf(8, size.width, size.height)
        check(side > 0) { "Native renderer dimensions must be positive" }
        val left = x + size.width - side
        val top = y + size.height - side
        val icon = bookmark.recipeCategory.icon
        if (icon == null) {
            // Recipe marker when the category has no icon; identity remains in the finite tooltip.
            gui.fill(left, top, left + side, top + side, 0xFF404040.toInt())
            if (side > 2) gui.fill(left + 1, top + 1, left + side - 1, top + side - 1, 0xFFE0C878.toInt())
            return
        }
        check(icon.width > 0 && icon.height > 0) { "Native category icon dimensions must be positive" }
        val pose = gui.pose()
        pose.pushPose()
        try {
            pose.translate(left.toDouble(), top.toDouble(), 0.0)
            pose.scale(side.toFloat() / icon.width, side.toFloat() / icon.height, 1f)
            icon.draw(gui, 0, 0)
        } finally {
            pose.popPose()
        }
    }
    override fun tooltip(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!verifyNative(snapshot)) return EntryCallResult.Stale
        val index = entryIndices[entry] ?: return EntryCallResult.Stale
        when (val bookmark = nativeEntries[index]) {
            is RecipeBookmark<*, *> -> JeiTypedEntries.recipeTooltip(entry).draw(gui, screenX, screenY)
            is IngredientBookmark<*> -> if (!JeiTypedEntries.drawTooltip(runtime, bookmark.ingredient, gui, screenX, screenY) {
                this.runtime === runtime && verifyNative(snapshot)
            }) return EntryCallResult.Stale
        }
        return if (isCurrent(snapshot)) EntryCallResult.Completed(Unit) else EntryCallResult.Stale
    }
    override fun actionForKey(key: InputConstants.Key): EntryCallResult<BookmarkAction?> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (read() !is BookmarkRead.Ready) return EntryCallResult.Stale
        val action = when {
            runtime.keyMappings.showRecipe.isActiveAndMatches(key) -> BookmarkAction.RECIPES
            runtime.keyMappings.showUses.isActiveAndMatches(key) -> BookmarkAction.USES
            JeiTypedEntries.bookmarkActionForKey(runtime, key) -> BookmarkAction.BOOKMARK
            else -> null
        }
        return if (this.runtime === runtime) EntryCallResult.Completed(action) else EntryCallResult.Stale
    }
    override fun remove(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<Boolean> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!verifyNative(snapshot)) return EntryCallResult.Stale
        val index = entryIndices[entry] ?: return EntryCallResult.Stale
        val removed = (runtime.bookmarkOverlay as BookmarkOverlay).bookmarkList.remove(nativeEntries[index])
        read()
        return EntryCallResult.Completed(removed)
    }
    override fun open(snapshot: BookmarkSnapshot, entry: BookmarkEntry, action: NativeQueryAction): EntryCallResult<Unit> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!verifyNative(snapshot)) return EntryCallResult.Stale
        val index = entryIndices[entry] ?: return EntryCallResult.Stale
        when (val bookmark = nativeEntries[index]) {
            is RecipeBookmark<*, *> -> showRecipe(runtime, bookmark)
            is IngredientBookmark<*> -> JeiTypedEntries.show(runtime, bookmark.ingredient, action)
        }
        return if (isCurrent(snapshot)) EntryCallResult.Completed(Unit) else EntryCallResult.Stale
    }

    private fun <R, I> showRecipe(runtime: IJeiRuntime, bookmark: RecipeBookmark<R, I>) {
        runtime.recipesGui.showRecipes(bookmark.recipeCategory, listOf(bookmark.recipe), emptyList())
    }
    override fun move(snapshot: BookmarkSnapshot, source: BookmarkEntry, anchor: BookmarkEntry, position: BookmarkMovePosition): EntryCallResult<Unit> {
        val runtime = runtime ?: return EntryCallResult.Stale
        if (!verifyNative(snapshot)) return EntryCallResult.Stale
        val sourceIndex = entryIndices[source] ?: return EntryCallResult.Stale
        val anchorIndex = entryIndices[anchor] ?: return EntryCallResult.Stale
        if (sourceIndex == anchorIndex) return EntryCallResult.Completed(Unit)
        var destination = anchorIndex + if (position == BookmarkMovePosition.AFTER) 1 else 0
        if (sourceIndex < destination) destination--
        (runtime.bookmarkOverlay as BookmarkOverlay).bookmarkList.moveBookmark(nativeEntries[sourceIndex], destination)
        read()
        return EntryCallResult.Completed(Unit)
    }
    override fun close() {
        runtime = null
        current = null
        nativeEntries = emptyList()
        nativeList = null
        nativeElements.clear()
        entryIndices.clear()
        revision++
    }
}
