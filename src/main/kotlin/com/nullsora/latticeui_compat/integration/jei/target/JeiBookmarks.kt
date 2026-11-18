package com.nullsora.latticeui_compat.integration.jei.target

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphics

data class BookmarkStamp(val bindingGeneration: Long, val contentRevision: Long)

enum class BookmarkKind { INGREDIENT, RECIPE }
enum class BookmarkAction { RECIPES, USES, BOOKMARK }
enum class BookmarkMovePosition { BEFORE, AFTER }

/** Metadata only. Object identity is an opaque, non-persistable handle owned by its snapshot. */
class BookmarkEntry internal constructor(
    val kind: BookmarkKind,
    val label: String,
    val visible: Boolean = true,
    val categoryId: String? = null,
    val categoryTitle: String? = null,
    val recipeId: String? = null,
)

/** Native order, including temporarily invisible entries; never a second saved bookmark list. */
class BookmarkSnapshot internal constructor(
    val stamp: BookmarkStamp,
    entries: List<BookmarkEntry>,
) {
    val entries: List<BookmarkEntry> = java.util.Collections.unmodifiableList(ArrayList(entries))
}

sealed interface BookmarkState {
    data class Waiting(val detail: String) : BookmarkState
    data class Ready(val stamp: BookmarkStamp) : BookmarkState
    data class Unavailable(val detail: String) : BookmarkState
}

sealed interface BookmarkRead {
    data class Ready(val snapshot: BookmarkSnapshot) : BookmarkRead
    data class Unavailable(val state: BookmarkState) : BookmarkRead
}

/**
 * Client-thread bookmark Interface, independent of the query probe and host implementation.
 * Reading observes the native ordered list. Unchanged reads keep the same content revision
 * so a drag can span frames. Binding retirement/reload invalidates every old entry and snapshot.
 * Consumers keep only presentation state and cancel hover/capture on stale or failed calls.
 * No native runtime, bookmark, recipe, ingredient or renderer reference escapes through entries.
 */
interface JeiBookmarks : AutoCloseable {
    fun state(): BookmarkState
    /** Observe the authoritative native list at a frame or input boundary. */
    fun read(): BookmarkRead
    /** Checks the observed snapshot and live binding, without rescanning the list for each cell. */
    fun isCurrent(snapshot: BookmarkSnapshot): Boolean

    fun dimensions(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<IngredientDimensions>
    fun render(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit>

    /** Typed native material tooltip; finite category/identity tooltip for recipes, no preview/transfer. */
    fun tooltip(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit>

    /** Original keyboard/scancode-derived or mouse key; JEI observes real current modifiers. */
    fun actionForKey(key: InputConstants.Key): EntryCallResult<BookmarkAction?>

    /** Native key removes this entry, not its display ingredient. Completed is not a disk-write receipt. */
    fun remove(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<Boolean>

    /**
     * Page action only, invoked inside the caller's valid native-page scope. Recipe entries
     * open their exact category/recipe for either query action, not an output-ingredient search.
     * Completed means the JEI call returned, not that a screen opened or a host remains valid.
     */
    fun open(snapshot: BookmarkSnapshot, entry: BookmarkEntry, action: NativeQueryAction): EntryCallResult<Unit>

    /**
     * Re-read native order before mutation. A stale snapshot or missing source/anchor is rejected;
     * the final native index is computed here, never supplied by the UI or reused from a page.
     * Completion means the native call returned; JEI does not expose a durable-save receipt here.
     */
    fun move(snapshot: BookmarkSnapshot, source: BookmarkEntry, anchor: BookmarkEntry, position: BookmarkMovePosition): EntryCallResult<Unit>

    override fun close()
}
