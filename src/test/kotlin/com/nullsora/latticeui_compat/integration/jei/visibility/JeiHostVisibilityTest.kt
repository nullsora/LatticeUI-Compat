package com.nullsora.latticeui_compat.integration.jei.visibility

import com.nullsora.latticeui.api.LayoutKind
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

/** Approved read-only host presentation seam; no native Screen weaving or GPU is exercised. */
class JeiHostVisibilityTest {
    private class Page : Screen(Component.empty())

    @Test fun `navigation during cancellation cannot apply the old host hide to a native page`() {
        val host = Page()
        val recipes = Page()
        var current = host
        var options = JeiVisibilitySettings()
        val native = Sidebar().apply { onCancel = { current = recipes } }
        val visibility = JeiHostVisibility({ if (it === current && it === host) LayoutKind.BACKPACK else null }, { options }, native)
        visibility.synchronize(host)
        options = JeiVisibilitySettings(backpack = true)
        assertFalse(visibility.synchronize(host))
        assertFalse(native.hidden, "Cancellation may synchronously navigate or retire the host")
        assertFalse(visibility.synchronize(recipes))
        assertEquals(1, native.cancellations, "Do not cancel fresh input on the new native page")
    }

    @TestFactory fun `independent options and absent disabled retired or other Screens retain native behavior`() =
        listOf(false to false, true to false, false to true, true to true).map { (backpack, shared) ->
            DynamicTest.dynamicTest("backpack=$backpack shared=$shared") {
                val host = Page()
                val other = Page()
                var kind: LayoutKind? = null
                var live = true
                val native = Sidebar()
                val visibility = JeiHostVisibility({ if (it === host && live) kind else null },
                    { JeiVisibilitySettings(backpack, shared) }, native)
                assertFalse(visibility.synchronize(host), "No attached host (even a matching Screen class)")
                assertEquals(0, native.cancellations)
                kind = LayoutKind.BACKPACK
                assertEquals(backpack, visibility.synchronize(host))
                kind = LayoutKind.SHARED_OVERLAY
                assertEquals(shared, visibility.synchronize(host))
                val beforeRetire = native.cancellations
                kind = null // Shared layer disabled while Screen and fallback geometry can survive.
                repeat(3) { assertFalse(visibility.synchronize(host)) }
                assertEquals(beforeRetire + if (shared) 1 else 0, native.cancellations,
                    "Only a hidden sidebar scope is owned; an off setting leaves native input untouched")
                kind = LayoutKind.SHARED_OVERLAY
                assertEquals(shared, visibility.synchronize(host))
                live = false
                assertFalse(visibility.synchronize(host), "Retired/environment-lost host")
                assertFalse(visibility.synchronize(other), "RecipesGui/temporary native page never inherits a parent")
                assertFalse(visibility.synchronize(null))
                if (!backpack && !shared) {
                    assertEquals(0, native.cancellations)
                    assertEquals(0, native.cleared)
                    assertEquals(0, native.refreshes, "Default off must not force native layout/focus updates")
                }
            }
        }

    @Test fun `failing native cancel still retires transients and cannot leave a hidden or retryable scope`() {
        val native = Sidebar().apply { onCancel = { error("external cancel callback") } }
        val visibility = JeiHostVisibility({ LayoutKind.BACKPACK }, { JeiVisibilitySettings(backpack = true) }, native)
        val host = Page()
        assertThrows(IllegalStateException::class.java) { visibility.synchronize(host) }
        assertEquals(1, native.cleared)
        assertFalse(visibility.isHidden(host))
        assertTrue(visibility.allowParentSelection(host), "A failed visibility scope never overrides native focus")
        assertTrue(visibility.allowParentSelection(null))
        repeat(3) { assertFalse(visibility.synchronize(host)) }
        assertEquals(1, native.cancellations)
    }

    @Test fun `an old frame repairs the current host policy without cancelling its new input`() {
        fun replay(oldHidden: Boolean) {
            val old = Page()
            val successor = Page()
            var current = old
            val native = Sidebar()
            val visibility = JeiHostVisibility({ screen ->
                when {
                    screen !== current -> null
                    screen === old -> LayoutKind.BACKPACK
                    else -> LayoutKind.SHARED_OVERLAY
                }
            }, { JeiVisibilitySettings(backpack = oldHidden, sharedOverlay = true) }, native)
            val properties = Any()
            if (oldHidden) assertNull(visibility.getterProperties(old, properties))
            else assertSame(properties, visibility.getterProperties(old, properties))
            val frame = visibility.beginFrame(old)

            // The .456 exclusion callback opens/initializes a successor before the old updater pair runs.
            current = successor
            visibility.nativeScreenChanged()
            assertTrue(visibility.synchronize(successor))
            val cancellations = native.cancellations
            native.onCancel = { error("Fresh successor input must not be cancelled by the old frame") }
            // Both old consumers now write the old frame's frozen slot-2 value over the successor cache.
            native.hidden = visibility.frameProperties(frame, properties) == null
            visibility.endFrame(frame, current)
            assertTrue(native.hidden, "Old hidden=$oldHidden must restore the CURRENT host's hide policy")
            repeat(3) { assertTrue(visibility.synchronize(successor)) }
            assertTrue(native.hidden, "A stale repair must not leave a static decision with visible native caches")
            assertEquals(cancellations, native.cancellations)
        }
        replay(false)
        replay(true)
    }

    private class Sidebar : NativeJeiSidebar {
        var cancellations = 0
        var hidden = false
        var cleared = 0
        var refreshes = 0
        var onCancel: () -> Unit = {}
        override fun cancelInput() { cancellations++; onCancel() }
        override fun clearTransient() { cleared++ }
        override fun refresh(screen: Screen?, hidden: Boolean) { refreshes++; this.hidden = hidden }
    }
}
