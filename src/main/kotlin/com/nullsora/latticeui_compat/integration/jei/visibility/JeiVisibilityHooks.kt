package com.nullsora.latticeui_compat.integration.jei.visibility

import com.nullsora.latticeui.api.client.ClientHostPresentation
import com.nullsora.latticeui_compat.client.CompatClientConfig
import com.nullsora.latticeui_compat.integration.jei.target.installedJeiVersion
import mezz.jei.api.gui.handlers.IGuiProperties
import mezz.jei.api.runtime.IScreenHelper
import mezz.jei.common.Internal
import mezz.jei.gui.events.GuiEventHandler
import mezz.jei.gui.input.ClientInputHandler
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import java.util.ArrayDeque

/** Only selected client mixins (or the guarded client event subscriber) may link this class. */
object JeiVisibilityHooks {
    private class Bound(val native: JeiNativeSidebar456) {
        val evidence = JeiVisibilityEvidence().apply { observe(JeiVisibilityEvidence.BIND) }
        val visibility = JeiHostVisibility(ClientHostPresentation::activeKind, CompatClientConfig::visibility, native)
        var live = true
        var waitingReported = false
    }
    private class Frame(val bound: Bound, val decision: JeiHostVisibility.Frame)
    private var bound: Bound? = null
    private val frames = ArrayDeque<Frame>()
    private var restoring = false

    @JvmStatic fun bind(gui: GuiEventHandler, input: ClientInputHandler) = guard {
        if (!JeiVisibilityWeave.confirm(installedJeiVersion())) return@guard
        check(Minecraft.getInstance().isSameThread) { "JEI GUI binding is not on the client thread" }
        bound?.let(::retire)
        val next = Bound(JeiNativeSidebar456(gui, input))
        bound = next
        frames.clear()
        Internal.registerRuntimeListenerRemoval(Runnable {
            guard {
                if (bound === next) { retire(next); bound = null; frames.clear() }
            }
        })
    }

    private fun retire(old: Bound) {
        old.live = false
        // If native cleanup already notified us there is no owner left. Otherwise cancel ONLY this
        // old runtime's controller, before a replacement can own any input.
        old.visibility.synchronize(null)
        old.visibility.nativeScreenChanged()
    }

    @JvmStatic fun nativeScreenChanged(input: Any) = guard {
        val current = bound ?: return@guard
        if (current.native.input !== input) return@guard
        current.evidence.observe(JeiVisibilityEvidence.NATIVE_CHANGE)
        current.visibility.nativeScreenChanged()
    }

    /** Wrap only .484's local Runnable, never interfere with navigation or clearHistory. */
    @JvmStatic fun parentSelection(original: Runnable): Runnable {
        val owner = bound ?: return original
        if (!usable(owner)) return original
        return Runnable {
            var allow = true
            guard {
                if (usable(owner)) allow = owner.visibility.allowParentSelection(Minecraft.getInstance().screen)
            }
            if (allow) original.run()
        }
    }

    /** Runs independently of JEI receiving a release or other event cancelled by the LatticeUI host. */
    @JvmStatic fun synchronize() = guard {
        val current = bound ?: return@guard
        if (usable(current)) current.visibility.synchronize(Minecraft.getInstance().screen)
    }

    @JvmStatic fun getter(helper: IScreenHelper, screen: Screen?, original: IGuiProperties?, side: Int): IGuiProperties? {
        var result = original
        guard {
            val current = bound ?: return@guard
            if (!current.live || current.native.helper !== helper) return@guard
            current.evidence.observe(if (side == 0) JeiVisibilityEvidence.RIGHT_GETTER else JeiVisibilityEvidence.LEFT_GETTER)
            if (!restoring && usable(current)) result = current.visibility.getterProperties(screen, original)
        }
        return result
    }

    @JvmStatic fun frameProperties(gui: Any, screen: Screen, original: IGuiProperties?): IGuiProperties? {
        var result = original
        guard {
            val current = bound ?: return@guard
            if (current.native.gui !== gui || !current.live || restoring) return@guard
            // Freeze readiness before observing this call. The returned slot-2 value feeds BOTH sides.
            current.evidence.beginFrame()
            val decision = if (usable(current)) current.visibility.beginFrame(screen) else JeiHostVisibility.Frame(screen, false)
            if (bound !== current || !current.live) return@guard
            frames.addLast(Frame(current, decision))
            current.evidence.observe(JeiVisibilityEvidence.FRAME_PROPERTIES)
            result = current.visibility.frameProperties(decision, original)
        }
        return result
    }

    @JvmStatic fun endFrame(gui: Any, screen: Screen) = guard {
        val frame = frames.peekLast() ?: return@guard
        if (frame.bound.native.gui !== gui || frame.decision.screen !== screen || restoring) return@guard
        frames.removeLast()
        if (bound !== frame.bound || !frame.bound.live) return@guard
        frame.bound.evidence.observe(JeiVisibilityEvidence.FRAME_END)
        if ((!frame.bound.evidence.ready() || !JeiVisibilityWeave.healthy()) && !frame.bound.waitingReported &&
            CompatClientConfig.visibility().let { it.backpack || it.sharedOverlay }) {
            frame.bound.waitingReported = true
            System.getLogger("LatticeUI Compat JEI visibility").log(System.Logger.Level.INFO,
                "Native JEI behavior retained until the complete transformed callback group is observed at a frame boundary")
        }
        // Old frame writes can overwrite a successor in either direction. Repair the current
        // owner's caches without starting another input transition or promoting hook evidence.
        repeat(2) { attempt ->
            val current = Minecraft.getInstance().screen
            val enabled = usable(frame.bound)
            restoring = true
            val applied = try { frame.bound.visibility.endFrame(frame.decision, current, enabled, retry = attempt != 0) }
                finally { restoring = false }
            if (bound !== frame.bound || !frame.bound.live) return@guard
            if (Minecraft.getInstance().screen === current && applied == (usable(frame.bound) && frame.bound.visibility.isHidden(current))) return@guard
        }
        error("Native sidebar ownership changed again during frame recovery")
    }

    private fun usable(current: Bound) = !restoring && current.live && bound === current &&
        JeiVisibilityWeave.healthy() && current.evidence.ready()

    private fun restore(current: Bound) {
        if (restoring) return
        restoring = true
        try { current.native.refresh(Minecraft.getInstance().screen, false) }
        finally { restoring = false }
    }

    private inline fun guard(action: () -> Unit) {
        try { action() } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            JeiVisibilityWeave.fail("Native visibility callback failed: $failure")
            val old = bound
            bound = null
            frames.clear()
            if (old != null) {
                old.live = false
                // The transition already attempted cancellation. Do not replay a failing native
                // listener: restoring pass-through properties is independent of that callback.
                try { restore(old) } catch (restore: Throwable) {
                    if (restore is VirtualMachineError || restore is ThreadDeath) throw restore
                    System.getLogger("LatticeUI Compat JEI visibility").log(System.Logger.Level.WARNING,
                        "Could not restore native JEI sidebar properties", restore)
                }
            }
        }
    }
}
