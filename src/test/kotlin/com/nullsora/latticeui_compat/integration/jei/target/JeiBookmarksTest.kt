package com.nullsora.latticeui_compat.integration.jei.target

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class JeiBookmarksTest {
    @Test
    fun `snapshot keeps distinct recipe and material metadata stable across unchanged reads`() {
        val bookmarks: JeiBookmarks = JeiBookmarks456(JeiBookmarksNativeFixture.recipeThenMaterial(), bindingGeneration = 7)
        bookmarks.use {
            val first = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf(BookmarkKind.RECIPE, BookmarkKind.INGREDIENT), first.entries.map { entry -> entry.kind },
                "The real recipe bookmark must not collapse into its shared display ingredient")
            assertEquals("Iron ingot", first.entries[1].label)
            assertEquals("Fixture smelting", first.entries[0].categoryTitle)
            assertEquals("fixture:smelting", first.entries[0].categoryId)
            assertEquals("fixture:smelt_iron", first.entries[0].recipeId)
            val second = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertTrue(it.isCurrent(first), "An unchanged native list must not retire a cross-frame drag")
            assertSame(first, second)
            assertEquals(7L, second.stamp.bindingGeneration)
        }
    }

    @Test
    fun `move before and after computes native final position and uses native notification and save`() {
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val first = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertInstanceOf(EntryCallResult.Completed::class.java,
                it.move(first, first.entries[1], first.entries[0], BookmarkMovePosition.BEFORE))
            val moved = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf(BookmarkKind.INGREDIENT, BookmarkKind.RECIPE), moved.entries.map { entry -> entry.kind })
            assertInstanceOf(EntryCallResult.Completed::class.java,
                it.move(moved, moved.entries[0], moved.entries[1], BookmarkMovePosition.AFTER))
            val restored = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf(BookmarkKind.RECIPE, BookmarkKind.INGREDIENT), restored.entries.map { entry -> entry.kind })
            assertEquals(listOf("changed", "saved", "changed", "saved"), native.events())
            assertEquals(2, native.saves().size, "Native persistence was requested; this does not prove a disk write")
        }
    }

    @Test
    fun `native changes retire old handles and removing a recipe preserves its shared material bookmark`() {
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val old = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            val originals = native.list().elements.map { element -> element.bookmark.orElseThrow() }
            native.list().setFromConfigFile(originals.reversed())
            assertEquals(EntryCallResult.Stale, it.remove(old, old.entries[0]), "Retirement must not depend on a prior UI observation")
            assertFalse(it.isCurrent(old))
            val reordered = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertTrue(reordered.stamp.contentRevision > old.stamp.contentRevision)
            assertInstanceOf(EntryCallResult.Completed::class.java, it.remove(reordered, reordered.entries[1]))
            val remaining = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf(BookmarkKind.INGREDIENT), remaining.entries.map { entry -> entry.kind })
            assertEquals(1, native.saves().size)
            assertTrue(native.pages().isEmpty(), "Bookmark removal is not page navigation")
        }
    }

    @Test
    fun `recipe page actions retain the exact native recipe and category for either query key`() {
        val native = JeiBookmarksNativeFixture.data()
        val original = native.list().elements[0].bookmark.orElseThrow() as mezz.jei.gui.bookmarks.RecipeBookmark<*, *>
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val snapshot = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            for (action in NativeQueryAction.entries) {
                assertInstanceOf(EntryCallResult.Completed::class.java, it.open(snapshot, snapshot.entries[0], action))
            }
            assertEquals(2, native.pages().size)
            native.pages().forEach { page ->
                assertSame(original.recipeCategory, page.category())
                assertEquals(1, page.recipes().size)
                assertSame(original.recipe, page.recipes()[0])
            }
            assertTrue(native.saves().isEmpty())
        }
    }

    @Test
    fun `bookmark action matching observes current native bindings and modifiers without navigating`() {
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            fun key(code: Int) = com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(code)
            assertEquals(EntryCallResult.Completed(BookmarkAction.BOOKMARK), it.actionForKey(key(66)))
            native.keys().bookmark = 75
            assertEquals(EntryCallResult.Completed<BookmarkAction?>(null), it.actionForKey(key(66)))
            assertEquals(EntryCallResult.Completed(BookmarkAction.BOOKMARK), it.actionForKey(key(75)))
            native.keys().modifiersActive = false
            assertEquals(EntryCallResult.Completed<BookmarkAction?>(null), it.actionForKey(key(75)))
            assertTrue(native.pages().isEmpty())
            assertTrue(native.saves().isEmpty())
        }
    }

    @Test
    fun `typed rendering uses native dimensions and bounded recipe badge without leaking the host layer`() {
        val native = JeiBookmarksNativeFixture.data()
        val gui = JeiBookmarksNativeFixture.headlessGraphics()
        gui.pose().translate(0.0, 0.0, 7.0)
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val snapshot = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            snapshot.entries.forEach { entry ->
                assertEquals(EntryCallResult.Completed(IngredientDimensions(24, 18)), it.dimensions(snapshot, entry))
            }
            assertInstanceOf(EntryCallResult.Completed::class.java, it.render(snapshot, snapshot.entries[1], gui, 17, 23))
            assertEquals(listOf(JeiBookmarksNativeFixture.DrawCall("Iron ingot", 17, 23)), native.draws())
            assertInstanceOf(EntryCallResult.Completed::class.java, it.render(snapshot, snapshot.entries[0], gui, 17, 23))
            assertEquals(listOf(JeiBookmarksNativeFixture.IconCall(33f, 33f, 7f, .5f, .5f)), native.icons())
            assertEquals(7f, gui.pose().last().pose().m32())
            assertEquals(1f, gui.pose().last().pose().m00())
            native.list().setFromConfigFile(emptyList())
            it.read() // The UI observes once before rendering the page, not before every entry.
            assertEquals(EntryCallResult.Stale, it.render(snapshot, snapshot.entries[1], gui, 70, 80))
            assertEquals(2, native.draws().size, "Recording the SDK call is not GPU/pixel evidence")
        }
    }

    @Test
    fun `public typed additions and removal use native position preference and preserve a shared display recipe`() {
        val native = JeiBookmarksNativeFixture.data()
        val material = native.list().elements[1].typedIngredient
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val before = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            val copper = JeiBookmarksNativeFixture.newMaterial(native.runtime(), "Copper ingot")
            assertTrue(JeiTypedEntries.toggleBookmark(native.runtime(), copper))
            val front = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertFalse(it.isCurrent(before))
            assertEquals(listOf("Copper ingot", "Fixture smelting", "Iron ingot"), front.entries.map { entry -> entry.label })
            native.config().front = false
            val tin = JeiBookmarksNativeFixture.newMaterial(native.runtime(), "Tin ingot")
            assertTrue(JeiTypedEntries.toggleBookmark(native.runtime(), tin))
            val end = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf("Copper ingot", "Fixture smelting", "Iron ingot", "Tin ingot"), end.entries.map { entry -> entry.label })
            assertTrue(JeiTypedEntries.toggleBookmark(native.runtime(), material))
            val removed = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertEquals(listOf("Copper ingot", "Fixture smelting", "Tin ingot"), removed.entries.map { entry -> entry.label })
            assertEquals(List(3) { listOf("changed", "saved") }.flatten(), native.events())
            assertTrue(native.pages().isEmpty())
        }
    }

    @Test
    fun `material tooltip uses the original typed rich renderer with current context and flags`() {
        val native = JeiBookmarksNativeFixture.data()
        val material = native.list().elements[1].typedIngredient
        val tooltip = mezz.jei.common.gui.JeiTooltip()
        val context = net.minecraft.world.item.Item.TooltipContext.EMPTY
        val flag = net.minecraft.world.item.TooltipFlag.ADVANCED
        JeiTypedEntries.tooltip(native.runtime(), material, tooltip, context, null, flag)
        assertEquals(2, tooltip.lines.size, "Native text and rich component must both survive")
        assertEquals("Native Iron ingot", tooltip.lines.first().left().orElseThrow().string)
        assertEquals(JeiBookmarksNativeFixture.RichMarker("Iron ingot"), tooltip.lines[1].right().orElseThrow())
        assertEquals(1, native.tooltips().size)
        assertSame(context, native.tooltips()[0].context())
        assertSame(flag, native.tooltips()[0].flag())
        assertEquals("Iron ingot", native.tooltips()[0].ingredient())
    }

    @Test
    fun `material page actions preserve the typed value and use native output or input focuses`() {
        val native = JeiBookmarksNativeFixture.data()
        val original = native.list().elements[1].typedIngredient
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val snapshot = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            for (action in NativeQueryAction.entries) {
                assertInstanceOf(EntryCallResult.Completed::class.java, it.open(snapshot, snapshot.entries[1], action))
            }
            assertEquals(listOf(mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT, mezz.jei.api.recipe.RecipeIngredientRole.INPUT),
                native.focuses().map { focus -> focus.role })
            native.focuses().forEach { focus ->
                assertSame(original.type, focus.typedValue.type)
                assertSame(original.ingredient, focus.typedValue.ingredient)
            }
            assertTrue(native.saves().isEmpty())
            assertTrue(native.pages().isEmpty(), "Material actions must not invent a concrete recipe")
        }
    }

    @Test
    fun `visibility and deleted source or anchor retire drag capabilities before native mutation`() {
        val native = JeiBookmarksNativeFixture.data()
        val bookmarks: JeiBookmarks = JeiBookmarks456(native.runtime(), bindingGeneration = 1)
        bookmarks.use {
            val original = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            val nativeEntries = native.list().elements.map { element -> element.bookmark.orElseThrow() }
            nativeEntries[0].isVisible = false
            assertEquals(EntryCallResult.Stale, it.move(original, original.entries[0], original.entries[1], BookmarkMovePosition.AFTER))
            assertFalse(it.isCurrent(original))
            val hidden = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertFalse(hidden.entries[0].visible)
            assertTrue(hidden.stamp.contentRevision > original.stamp.contentRevision)
            nativeEntries[0].isVisible = true
            val visible = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            assertTrue(visible.entries[0].visible)
            assertFalse(it.isCurrent(hidden))
            native.list().setFromConfigFile(listOf(nativeEntries[1]))
            assertEquals(EntryCallResult.Stale, it.move(visible, visible.entries[0], visible.entries[1], BookmarkMovePosition.AFTER))
            native.list().setFromConfigFile(nativeEntries)
            val restored = assertInstanceOf(BookmarkRead.Ready::class.java, it.read()).snapshot
            native.list().setFromConfigFile(listOf(nativeEntries[0]))
            assertEquals(EntryCallResult.Stale, it.move(restored, restored.entries[0], restored.entries[1], BookmarkMovePosition.BEFORE))
            assertTrue(native.saves().isEmpty(), "No stale drag may request a native save")
            assertTrue(native.pages().isEmpty())
        }
    }
}
