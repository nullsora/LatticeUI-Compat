package com.nullsora.latticeui_compat.integration.curios

import com.mojang.logging.LogUtils
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.PacketDistributor
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.network.server.sync.SPacketSyncRender
import java.lang.ref.WeakReference
import java.util.WeakHashMap

data class ReadCuriosControls(val page: Int = 0, val cosmetic: Boolean = false)
data class SetCuriosRendering(
    val identifier: String,
    val index: Int,
    val expectedRevision: Long,
    val rendering: Boolean,
    val page: Int = 0,
    val cosmetic: Boolean = false,
)
data class CuriosSlotControl(
    val rendering: Boolean,
    val index: Int = 0,
    val active: Boolean = true,
    val cosmetic: Boolean = false,
    val toggleAllowed: Boolean = true,
)
data class CuriosControlGroup(val identifier: String, val slots: List<CuriosSlotControl>)
data class CuriosControlsSnapshot(
    val revision: Long,
    val groups: List<CuriosControlGroup>,
    val page: Int = 0,
    val pages: Int = 1,
    val totalSlots: Int = groups.sumOf { it.slots.size },
    val columns: Int = 1,
    val hasCosmetics: Boolean = false,
    val cosmetic: Boolean = false,
)

/** Target semantics only; the core owns host authorization, ordering and final delivery. */
internal object CuriosControls {
    /** Real targets can change without changing their values. Weak references prevent a
     * handler's owner link from retaining the player key through this map's value. */
    private class GroupIdentity(handler: ICurioStacksHandler) {
        private val group = WeakReference(handler)
        private val stacks = WeakReference(handler.stacks)
        private val cosmeticStacks = WeakReference(handler.cosmeticStacks)
        private val renders = WeakReference(handler.renders)
        private val activeStates = WeakReference(handler.activeStates)

        fun sameAs(other: GroupIdentity): Boolean = same(group, other.group) &&
            same(stacks, other.stacks) && same(cosmeticStacks, other.cosmeticStacks) && same(renders, other.renders) &&
            same(activeStates, other.activeStates)

        private fun same(left: WeakReference<*>, right: WeakReference<*>): Boolean =
            left.get()?.let { it === right.get() } == true
    }

    private data class GroupState(
        val identifier: String, val visible: Boolean, val slots: Int, val cosmeticSlots: Int,
        val hasCosmetic: Boolean, val toggleAllowed: Boolean, val renders: List<Boolean>, val active: List<Boolean>,
    )
    private data class Observation(val revision: Long, val groups: List<GroupState>, val targets: List<GroupIdentity>)
    private val observed = WeakHashMap<ServerPlayer, Observation>()
    private var nextRevision = 0L

    internal fun invalidate(player: ServerPlayer) {
        check(player.server.isSameThread)
        observed.remove(player)
    }

    fun read(player: ServerPlayer, page: Int = 0, cosmetic: Boolean = false): CommandFinal<CuriosControlsSnapshot> {
        if (!player.server.isSameThread) return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        if (player.isRemoved || !player.isAlive) {
            observed.remove(player)
            return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        }
        val inventory = CuriosApi.getCuriosInventory(player).orElse(null)
        if (inventory == null) {
            observed.remove(player)
            return CommandFinal.Rejected(CommandRejection.TARGET_MISSING)
        }
        // Observe both native views and every group, not the selected page/mode. Values
        // contain no player/handler back-reference; actual target identities remain weak.
        val groups = ArrayList<GroupState>()
        val targets = ArrayList<GroupIdentity>()
        for ((identifier, group) in inventory.curios) {
            val slots = group.stacks.slots
            val cosmeticSlots = group.cosmeticStacks.slots
            val hasCosmetic = group.hasCosmetic()
            val renders = group.renders.toList()
            val active = group.activeStates.toList()
            val required = maxOf(slots, if (hasCosmetic) cosmeticSlots else 0)
            if (group.slots != slots || renders.size < required || active.size < required) {
                observed.remove(player)
                return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
            }
            groups += GroupState(identifier, group.isVisible, slots, cosmeticSlots, hasCosmetic,
                group.canToggleRendering(), renders, active)
            targets += GroupIdentity(group)
        }
        val projection = CuriosNativeDisplay.read(player, page, cosmetic)
        if (projection == null) {
            observed.remove(player)
            return CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
        }
        val previous = observed[player]
        val revision = if (previous != null && previous.groups == groups && previous.targets.size == targets.size &&
            targets.indices.all { previous.targets[it].sameAs(targets[it]) }) {
            previous.revision
        } else ++nextRevision
        observed[player] = Observation(revision, groups, targets)
        val pageGroups = projection.rows.groupBy { it.identifier }.map { (identifier, rows) ->
            CuriosControlGroup(identifier, rows.map { row ->
                CuriosSlotControl(row.rendering, row.index, row.active, row.cosmetic, row.toggleAllowed)
            })
        }
        return CommandFinal.Completed(CuriosControlsSnapshot(revision, pageGroups, projection.page, projection.pages,
            projection.totalSlots, projection.columns, projection.hasCosmetics, cosmetic))
    }

    fun setRendering(player: ServerPlayer, request: SetCuriosRendering): CommandFinal<CuriosControlsSnapshot> {
        try {
            val current = read(player, request.page, request.cosmetic)
            if (current !is CommandFinal.Completed) return current
            if (current.reply.revision != request.expectedRevision) return CommandFinal.Rejected(CommandRejection.STALE_TARGET)
            val group = CuriosApi.getCuriosInventory(player).flatMap { it.getStacksHandler(request.identifier) }.orElse(null)
                ?: return CommandFinal.Rejected(CommandRejection.TARGET_MISSING)
            if (!group.isVisible || !group.canToggleRendering()) return CommandFinal.Rejected(CommandRejection.UNAUTHORIZED)
            val renders = group.renders
            if (request.index !in 0 until group.slots || request.index !in renders.indices) {
                return CommandFinal.Rejected(CommandRejection.INVALID_PARAMETERS)
            }
            val changed = renders[request.index] != request.rendering
            if (changed) {
                renders[request.index] = request.rendering
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                    player, SPacketSyncRender(player.id, request.identifier, request.index, request.rendering),
                )
            }
            val after = read(player, request.page, request.cosmetic)
            return if (changed && after is CommandFinal.Rejected)
                CommandFinal.Rejected(CommandRejection.REFRESH_REQUIRED, mayHaveApplied = true) else after
        } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            if (player.server.isSameThread) observed.remove(player)
            LogUtils.getLogger().error("Curios render command failed; refresh required, effects may already have occurred", failure)
            return CommandFinal.Rejected(CommandRejection.REFRESH_REQUIRED, mayHaveApplied = true)
        }
    }
}
