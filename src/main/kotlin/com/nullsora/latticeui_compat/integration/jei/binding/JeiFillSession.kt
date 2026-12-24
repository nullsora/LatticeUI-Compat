package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.recipe.RecipeFillPreview
import com.nullsora.latticeui.api.commands.recipe.RecipeFillReport

/** A captured target, never a lookup of the current/default target after the preview. */
internal class FillCandidate(
    val label: String,
    val valid: () -> Boolean,
    val preview: ((CommandFinal<RecipeFillPreview>) -> Unit) -> CommandSubmission,
    val fill: (RecipeFillPreview, (CommandFinal<RecipeFillReport>) -> Unit) -> CommandSubmission,
)

internal sealed interface FillStage {
    data object Returning : FillStage
    data class Choose(val candidates: List<FillCandidate>) : FillStage
    data object Previewing : FillStage
    data class Ready(val value: RecipeFillPreview) : FillStage
    data object Filling : FillStage
    data class Done(val report: RecipeFillReport) : FillStage
    data class Failure(val message: String) : FillStage
}

/** Single-use. A stale selection, timeout or rejected request never chooses a fallback. */
internal class JeiFillSession {
    var stage: FillStage = FillStage.Returning
        private set
    private var selected: FillCandidate? = null
    val finished get() = stage is FillStage.Done || stage is FillStage.Failure
    private var ticks = 0

    // Core checks this before settling focus, ahead of our result callback. A timed-out
    // prompt no longer owns the target even if the same grid and network are still live.
    fun selection(valid: () -> Boolean): () -> Boolean = { !finished && valid() }

    fun tick(ready: Boolean, candidates: () -> List<FillCandidate>) {
        when (val current = stage) {
            FillStage.Returning -> {
                if (++ticks > 200) { stage = FillStage.Failure("unavailable"); return }
                if (!ready) return
                // Capture already checks expansion (including the built-in grid). A qualified
                // host with no such grid is distinct from a transport catalog still warming.
                val expanded = candidates()
                if (expanded.isEmpty()) { stage = FillStage.Failure("restore"); return }
                val targets = expanded.filter { it.valid() }
                if (targets.isEmpty()) return
                stage = FillStage.Choose(targets)
                if (targets.size == 1) choose(targets.single())
            }
            is FillStage.Choose -> if (current.candidates.any { !it.valid() }) stage = FillStage.Failure("stale")
            // The receipt runs inside the host queue. Only the next live overlay tick
            // can submit: Escape, a screen change or a stale network cancels the handoff.
            is FillStage.Ready -> {
                val target = selected
                if (!ready || target == null || !target.valid()) stage = FillStage.Failure("stale")
                else fill(target, current.value)
            }
            FillStage.Previewing, FillStage.Filling -> {
                if (++ticks > 400 || selected?.valid() != true) {
                    stage = FillStage.Failure(if (current == FillStage.Filling) "uncertain" else "stale")
                }
            }
            is FillStage.Failure, is FillStage.Done -> Unit
        }
    }

    fun choose(candidate: FillCandidate) {
        val choice = stage as? FillStage.Choose ?: return
        if (candidate !in choice.candidates) return
        if (choice.candidates.any { !it.valid() }) { stage = FillStage.Failure("stale"); return }
        selected = candidate
        ticks = 0
        stage = FillStage.Previewing
        val submission = candidate.preview { reply ->
            if (stage == FillStage.Previewing) stage = when {
                !candidate.valid() -> FillStage.Failure("stale")
                reply !is CommandFinal.Completed -> FillStage.Failure("rejected")
                reply.reply.ticket == null -> FillStage.Done(reply.reply.report)
                else -> FillStage.Ready(reply.reply)
            }
        }
        if (submission is CommandSubmission.LocalRejected) stage = FillStage.Failure("rejected")
    }

    private fun fill(candidate: FillCandidate, preview: RecipeFillPreview) {
        ticks = 0
        stage = FillStage.Filling
        val submission = candidate.fill(preview) { reply ->
            if (stage == FillStage.Filling) stage = when (reply) {
                is CommandFinal.Completed -> FillStage.Done(reply.reply)
                is CommandFinal.Rejected -> FillStage.Failure(if (reply.mayHaveApplied) "uncertain" else "rejected")
            }
        }
        if (submission is CommandSubmission.LocalRejected) stage = FillStage.Failure("rejected")
    }
}
