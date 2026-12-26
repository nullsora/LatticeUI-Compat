package com.nullsora.latticeui_compat.integration.jei.binding

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.client.commands.CommandRequestId
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.commands.recipe.RecipeFillAmount
import com.nullsora.latticeui.api.commands.recipe.RecipeFillPreview
import com.nullsora.latticeui.api.commands.recipe.RecipeFillReport
import com.nullsora.latticeui.api.commands.recipe.RecipeFillStatus
import mezz.jei.common.input.InputPhase
import mezz.jei.common.input.UserInput
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.lwjgl.glfw.GLFW
import java.util.UUID

class JeiFillSessionTest {
    @Test fun `keyboard presses retain native Shift and a mouse simulation never consults held keys`() {
        val opened = mutableListOf<RecipeFillAmount>()
        var reads = 0
        val button = JeiFillButton(true, { true }, { reads++; false }, opened::add)
        val enter = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_ENTER)
        val probe = UserInput.fromVanilla(4.0, 5.0, 0, InputPhase.PRESS).orElseThrow()
        assertEquals(0, probe.modifiers)
        assertTrue(button.onPress(probe))
        assertEquals(0, reads)
        assertTrue(opened.isEmpty())
        assertTrue(button.onPress(UserInput(enter, 4.0, 5.0, GLFW.GLFW_MOD_SHIFT, InputPhase.PRESS)))
        assertEquals(0, reads, "The keyboard modifier must suffice without GLFW state")
        assertTrue(button.onPress(UserInput(enter, 4.0, 5.0, GLFW.GLFW_MOD_CONTROL, InputPhase.PRESS)))
        assertEquals(listOf(RecipeFillAmount.MAXIMUM, RecipeFillAmount.SINGLE), opened)
    }

    @Test fun `JEI mouse probe is inert and release reads held Shift and rechecks the page`() {
        var live = true
        var shift = false
        val opened = mutableListOf<RecipeFillAmount>()
        val button = JeiFillButton(true, { live }, { shift }, opened::add)
        val probe = UserInput.fromVanilla(4.0, 5.0, 0, InputPhase.PRESS).orElseThrow()
        val click = UserInput.fromVanilla(4.0, 5.0, 0, InputPhase.RELEASE).orElseThrow()
        assertTrue(button.onPress(probe))
        assertTrue(opened.isEmpty())
        assertTrue(button.onPress(click))
        shift = true
        assertTrue(button.onPress(probe))
        assertTrue(button.onPress(click))
        assertTrue(button.onPress(probe))
        live = false
        assertFalse(button.onPress(click))
        assertFalse(JeiFillButton(false, { true }, { false }, opened::add).onPress(click))
        assertEquals(listOf(RecipeFillAmount.SINGLE, RecipeFillAmount.MAXIMUM), opened)
    }

    private val complete = RecipeFillReport(RecipeFillStatus.COMPLETE, 4, 2, 2)
    private val partial = RecipeFillReport(RecipeFillStatus.PARTIAL, 0, 1, 2)
    private val preview = RecipeFillPreview(complete, UUID.randomUUID())

    private class Target(name: String) {
        var live = true
        val previews = mutableListOf<(CommandFinal<RecipeFillPreview>) -> Unit>()
        val requests = mutableListOf<RecipeFillPreview>()
        val replies = mutableListOf<(CommandFinal<RecipeFillReport>) -> Unit>()
        val candidate = FillCandidate(name, { live }, {
            previews += it
            CommandSubmission.Queued(CommandRequestId())
        }, { preview, result ->
            requests += preview
            replies += result
            CommandSubmission.Queued(CommandRequestId())
        })
    }

    @Test fun `single grid automatically fills once on the next live tick using the exact preview ticket`() {
        val session = JeiFillSession()
        val target = Target("2x2")
        session.tick(false) { error("a parent screen is not a qualified host") }
        target.live = false
        session.tick(true) { listOf(target.candidate) }
        assertEquals(FillStage.Returning, session.stage)
        target.live = true
        session.tick(true) { listOf(target.candidate) }
        assertEquals(FillStage.Previewing, session.stage)
        session.tick(false) { error("still waiting for preview") }
        assertTrue(target.requests.isEmpty())
        target.previews.single()(CommandFinal.Completed(preview))
        assertEquals(FillStage.Ready(preview), session.stage)
        assertTrue(target.requests.isEmpty())
        repeat(2) { session.tick(true) { error("never reacquire a target") } }
        assertSame(preview, target.requests.single())
        assertEquals(FillStage.Filling, session.stage)
        target.replies.single()(CommandFinal.Completed(partial))
        assertEquals(FillStage.Done(partial), session.stage, "show actual stock outcome, not the earlier estimate")
        assertTrue(session.finished)
    }

    @Test fun `no expanded matching grid prompts restoration without waiting for the command timeout`() {
        val session = JeiFillSession()
        session.tick(false) { error("restoring host") }
        session.tick(true) { emptyList() }
        assertEquals(FillStage.Failure("restore"), session.stage)
        session.tick(true) { error("restoring a grid later must not retry the previous fill") }
    }

    @Test fun `a changed pair of expanded grids cancels even a click before the following tick`() {
        val session = JeiFillSession()
        val inventory = Target("2x2")
        val bd = Target("3x3")
        session.tick(true) { listOf(inventory.candidate, bd.candidate) }
        inventory.live = false
        session.choose(bd.candidate)
        assertEquals(FillStage.Failure("stale"), session.stage)
        assertTrue(inventory.previews.isEmpty() && bd.previews.isEmpty())
    }

    @Test fun `selecting a grid is the last user action even for partial fill and a busy successor cannot reuse the ticket`() {
        for (ready in listOf(true, false)) {
            val session = JeiFillSession()
            val inventory = Target("2x2")
            val bd = Target("3x3")
            session.tick(true) { listOf(inventory.candidate, bd.candidate) }
            assertTrue(inventory.previews.isEmpty() && bd.previews.isEmpty())
            session.choose(bd.candidate)
            session.choose(inventory.candidate)
            val ticket = RecipeFillPreview(partial, UUID.randomUUID())
            bd.previews.single()(CommandFinal.Completed(ticket))
            session.tick(ready) { error("the original target is frozen") }
            session.tick(true) { error("never retry") }
            assertTrue(inventory.previews.isEmpty())
            if (ready) {
                assertSame(ticket, bd.requests.single())
                assertEquals(FillStage.Filling, session.stage)
            } else {
                assertTrue(bd.requests.isEmpty())
                assertEquals(FillStage.Failure("stale"), session.stage)
            }
        }
    }

    @Test fun `dual grid requires explicit choice and an expired network never falls back or consumes an old preview`() {
        for (retireBeforeReply in listOf(false, true)) {
            val session = JeiFillSession()
            val inventory = Target("2x2")
            val selected = Target("3x3")
            val replacement = Target("3x3")
            session.tick(true) { listOf(inventory.candidate, selected.candidate) }
            session.choose(replacement.candidate)
            assertTrue(session.stage is FillStage.Choose)
            assertTrue(selected.previews.isEmpty())
            session.choose(selected.candidate)
            if (retireBeforeReply) selected.live = false
            selected.previews.single()(CommandFinal.Completed(preview))
            selected.live = false
            session.tick(true) { error("must not re-resolve the user's target") }
            assertEquals(FillStage.Failure("stale"), session.stage)
            assertTrue(inventory.previews.isEmpty() && selected.requests.isEmpty() && replacement.previews.isEmpty())
        }
    }

    @Test fun `missing materials are not actionable and a lost outcome is not reported as a safe rejection`() {
        val missing = RecipeFillPreview(RecipeFillReport(RecipeFillStatus.MISSING_MATERIALS, 0, 0, 2), null)
        for (estimate in listOf(missing, preview)) {
            val session = JeiFillSession()
            val target = Target("3x3")
            session.tick(true) { listOf(target.candidate) }
            target.previews.single()(CommandFinal.Completed(estimate))
            session.tick(true) { error("no fallback target") }
            if (estimate.ticket == null) {
                assertTrue(target.requests.isEmpty())
                assertEquals(FillStage.Done(missing.report), session.stage)
                assertTrue(session.finished)
            } else {
                target.replies.single()(CommandFinal.Rejected(CommandRejection.REFRESH_REQUIRED, true))
                assertEquals(FillStage.Failure("uncertain"), session.stage)
                session.tick(true) { error("no retries after possible writes") }
                assertEquals(1, target.requests.size)
            }
        }
    }

    @Test fun `an expired fill withdraws the core focus guard before a late success on a still expanded grid`() {
        val session = JeiFillSession()
        val target = Target("2x2")
        val selected = session.selection { target.live }
        session.tick(true) { listOf(target.candidate) }
        target.previews.single()(CommandFinal.Completed(preview))
        session.tick(true) { error("the original target is frozen") }
        assertTrue(selected())
        repeat(401) { session.tick(false) { error("no fallback target") } }
        assertEquals(FillStage.Failure("uncertain"), session.stage)
        assertFalse(selected(), "Core settles focus before invoking the fill callback")
        target.replies.single()(CommandFinal.Completed(complete))
        assertEquals(FillStage.Failure("uncertain"), session.stage)
        assertEquals(1, target.requests.size)
    }

    @Test fun `local rejection and a timed out preview are terminal even if a late response arrives`() {
        val local = JeiFillSession()
        local.tick(true) { listOf(FillCandidate("grid", { true }, {
            CommandSubmission.LocalRejected(CommandRejection.HOST_BUSY)
        }, { _, _ -> error("no executable preview") })) }
        assertEquals(FillStage.Failure("rejected"), local.stage)
        val delayed = JeiFillSession()
        val target = Target("grid")
        delayed.tick(true) { listOf(target.candidate) }
        repeat(401) { delayed.tick(false) { error("never retry") } }
        target.previews.single()(CommandFinal.Completed(preview))
        delayed.tick(true) { error("no retry after timeout") }
        assertEquals(FillStage.Failure("stale"), delayed.stage)
        assertTrue(target.requests.isEmpty())
    }
}
