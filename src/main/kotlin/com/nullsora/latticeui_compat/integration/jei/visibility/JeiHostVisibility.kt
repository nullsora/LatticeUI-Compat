package com.nullsora.latticeui_compat.integration.jei.visibility

import com.nullsora.latticeui.api.LayoutKind
import net.minecraft.client.gui.screens.Screen

internal data class JeiVisibilitySettings(val backpack: Boolean = false, val sharedOverlay: Boolean = false)

/** The native sidebar boundary, not a second input dispatcher or a JEI preference writer. */
internal interface NativeJeiSidebar {
    fun cancelInput()
    fun clearTransient()
    fun refresh(screen: Screen?, hidden: Boolean)
}

/** Reads an already attached presentation; never infers a host from Screen class or geometry. */
internal class JeiHostVisibility(
    private val presentation: (Screen) -> LayoutKind?,
    private val settings: () -> JeiVisibilitySettings,
    private val sidebar: NativeJeiSidebar,
) {
    private var owner: Screen? = null
    private var kind: LayoutKind? = null
    private var hidden = false
    private var transitioning = false
    private var failed = false

    class Frame internal constructor(val screen: Screen, val hidden: Boolean)
    fun beginFrame(screen: Screen) = Frame(screen, synchronize(screen))
    fun <T> getterProperties(screen: Screen?, original: T?): T? =
        if (synchronize(screen) && isHidden(screen)) null else original
    fun <T> frameProperties(frame: Frame, original: T?): T? = if (frame.hidden) null else original
    /** Reconcile the caches, not the input owner. A stale frame cannot start a new transition. */
    fun endFrame(frame: Frame, current: Screen?, enabled: Boolean = true, retry: Boolean = false): Boolean {
        val wanted = enabled && isHidden(current)
        if (retry || frame.hidden != wanted) sidebar.refresh(current, wanted)
        return wanted
    }

    private fun requested(kind: LayoutKind?): Boolean = when (kind) {
        LayoutKind.BACKPACK -> settings().backpack
        LayoutKind.SHARED_OVERLAY -> settings().sharedOverlay
        null -> false
    }

    fun isHidden(screen: Screen?): Boolean = !failed && !transitioning && hidden && owner === screen &&
        screen != null && presentation(screen) == kind && requested(kind)

    /** .484 runs the saved selection after setScreen, possibly before a fresh sidebar frame. */
    fun allowParentSelection(installed: Screen?): Boolean =
        failed || transitioning || installed == null || !requested(presentation(installed))

    /** Native JEI already cancelled its controller. Never cancel a successor's input again. */
    fun nativeScreenChanged() {
        if (transitioning) return
        val hadOwner = owner != null && hidden
        owner = null
        kind = null
        hidden = false
        if (hadOwner) sidebar.clearTransient()
    }

    fun synchronize(screen: Screen?): Boolean {
        if (failed || transitioning) return false
        val nextKind = screen?.let(presentation)
        val nextOwner = screen.takeIf { nextKind != null }
        val nextHidden = requested(nextKind)
        val changedOwner = nextOwner !== owner || nextKind != kind
        if (!changedOwner && hidden == nextHidden) return hidden
        val wasHidden = hidden
        // A merely observed, visible host has not taken ownership of the native sidebars. In
        // particular default-off must not cancel JEI input or force a layout refresh on retirement.
        val cancel = (changedOwner && owner != null && hidden) || (nextHidden && (!hidden || changedOwner))
        owner = nextOwner
        kind = nextKind
        hidden = nextHidden
        transitioning = true
        try {
            if (cancel) {
                try { sidebar.cancelInput() } finally { sidebar.clearTransient() }
            }
            // cancel()/stopDrag() can call arbitrary native listeners and navigate synchronously.
            if (nextOwner != null && presentation(nextOwner) != nextKind) {
                owner = null
                kind = null
                hidden = false
            } else hidden = requested(kind)
            if (wasHidden || nextHidden) sidebar.refresh(screen, hidden)
            if (hidden && (screen == null || presentation(screen) != kind || !requested(kind))) {
                owner = null
                kind = null
                hidden = false
                sidebar.refresh(screen, false)
            }
        } catch (failure: Throwable) {
            failed = true
            owner = null
            kind = null
            hidden = false
            throw failure
        } finally {
            transitioning = false
        }
        return hidden
    }
}
