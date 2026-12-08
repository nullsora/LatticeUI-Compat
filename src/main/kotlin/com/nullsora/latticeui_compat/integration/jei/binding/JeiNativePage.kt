package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.ModuleClientContext
import com.nullsora.latticeui.api.client.ModuleInvalidation
import com.nullsora.latticeui.api.client.PageOpenRejection
import com.nullsora.latticeui.api.client.PageOpenResult

/** Holds one typed target across the host's synchronous input cancellation and page transition. */
internal class JeiNativePage(
    private val context: ModuleClientContext,
    private val presentationRevision: () -> Long,
) {
    private class Opening(var claimed: Boolean = false)
    private var opening: Opening? = null

    fun retainsSnapshot(reason: ModuleInvalidation): Boolean =
        reason == ModuleInvalidation.GEOMETRY_CHANGED ||
            reason == ModuleInvalidation.INPUT_CANCELLED && opening != null

    fun open(isCurrent: () -> Boolean, show: () -> Unit): PageOpenResult {
        if (opening != null) return PageOpenResult.Rejected(PageOpenRejection.HOST_BUSY)
        val request = Opening()
        opening = request
        return try {
            context.openNativePage(Runnable {
                if (opening !== request || request.claimed) return@Runnable
                request.claimed = true
                // Normal input retirement already ran. A later invalidation during the target
                // probe is different: the previously qualified target must not open a page.
                val revision = presentationRevision()
                if (isCurrent() && presentationRevision() == revision) show()
            })
        } finally {
            opening = null
        }
    }
}
