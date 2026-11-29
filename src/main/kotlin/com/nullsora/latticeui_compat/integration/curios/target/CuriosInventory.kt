package com.nullsora.latticeui_compat.integration.curios.target

import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPage
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosPageRequest
import com.nullsora.latticeui_compat.integration.curios.shared.MAX_PAGE_SLOTS
import net.minecraft.core.NonNullList
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.network.PacketDistributor
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler
import top.theillusivec4.curios.common.CuriosConfig
import top.theillusivec4.curios.common.capability.CurioInventory
import top.theillusivec4.curios.common.inventory.CurioSlot
import top.theillusivec4.curios.common.network.server.sync.SPacketSyncRender

/** Fixed Curios 9.5.1 adapter. No `CuriosContainer`, inventory copies, resizing or item return. */
internal object CuriosInventory {
    internal class Reference(private val target: Any) {
        override fun equals(other: Any?) = other is Reference && target === other.target
        override fun hashCode() = System.identityHashCode(target)
    }

    private data class Structure(
        val attachment: Reference,
        val nativeReplacement: Long,
        val page: CuriosPageRequest,
        val pageSize: Int,
        val groups: List<GroupStructure>,
    )

    private data class GroupStructure(
        val identifier: String,
        val group: Reference,
        val function: Reference,
        val cosmetic: Reference,
        val renders: Reference,
        val actives: Reference,
        val slots: Int,
        val functionRevision: Long,
        val cosmeticsRevision: Long,
        val visible: Boolean,
        val hasCosmetic: Boolean,
        val rendersToggle: Boolean,
    )

    internal class NativeCell(
        val address: CuriosAddress,
        val backing: IDynamicStackHandler,
        private val renders: NonNullList<Boolean>,
        private val actives: List<Boolean>,
        private val canToggleRender: Boolean,
        private val stillInstalled: (ServerPlayer) -> Boolean,
    ) {
        val flags: CuriosCellFlags
            get() = CuriosCellFlags(actives[address.index], !canToggleRender || renders[address.index], canToggleRender)

        // 9.5.1 uses CurioSlot for both native page modes, not CosmeticCurioSlot.
        // SlotItemHandler delegates insertion validation and extraction to the correct real handler;
        // CurioSlot supplies Curios' additional equip-from-use callback.
        fun slot(owner: ServerPlayer, leaseIsCurrent: () -> Boolean = { true }): CurioSlot {
            val menu = owner.containerMenu
            // InventoryMenu is reused across close/reopen; Menu and storage identity
            // cannot prove the original host is still authorized after a native callback.
            fun current(): Boolean = leaseIsCurrent() && owner.containerMenu === menu && stillInstalled(owner)
            return object : CurioSlot(
                owner, backing, address.index, address.identifier, 0, 0, renders, actives,
                canToggleRender, address.cosmetic, address.cosmetic,
            ) {
                override fun isActive(): Boolean = current()

                // These native probes run arbitrary Curios policy callbacks. Recheck before
                // allowing vanilla to split/spend the cursor or hotbar, not in the setter.
                override fun mayPickup(player: Player): Boolean =
                    player === owner && current() && super.mayPickup(player) && current()
                override fun mayPlace(stack: ItemStack): Boolean =
                    current() && super.mayPlace(stack) && current()

                override fun remove(amount: Int): ItemStack = if (current()) {
                    // Real extractItem re-emits CurioCanUnequipEvent, separately from the
                    // simulation in mayPickup. Recheck inside that extraction before its write.
                    CuriosExtraction.withGuard(backing, address.index, ::current) { super.remove(amount) }
                } else ItemStack.EMPTY
            }
        }

        fun matches(slot: Slot): Boolean = slot is CurioSlot &&
            slot.itemHandler === backing && slot.slotIndex == address.index &&
            slot.identifier == address.identifier && slot.isCosmetic == address.cosmetic

        fun setRendering(player: ServerPlayer, rendering: Boolean) {
            if (renders[address.index] == rendering) return
            renders[address.index] = rendering
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player, SPacketSyncRender(player.id, address.identifier, address.index, rendering),
            )
        }
    }

    internal data class NativePage(val structure: Any, val display: CuriosPage, val cells: List<NativeCell>)

    private data class Group(
        val id: String,
        val native: ICurioStacksHandler,
        val function: IDynamicStackHandler,
        val cosmetic: IDynamicStackHandler,
        val renders: NonNullList<Boolean>,
        val actives: NonNullList<Boolean>,
        val visible: Boolean,
        val hasCosmetic: Boolean,
        val toggle: Boolean,
        val count: Int,
        val observation: CuriosObservation.Group,
    ) {
        private val functionRevision = CuriosSources.structure(function)
        private val cosmeticsRevision = CuriosSources.structure(cosmetic)

        fun structure() = GroupStructure(
            id, Reference(native), Reference(function), Reference(cosmetic), Reference(renders), Reference(actives),
            count, functionRevision, cosmeticsRevision, visible, hasCosmetic, toggle,
        )

        fun stillInstalled(player: ServerPlayer, attachment: CurioInventory, installation: Long): Boolean =
            player.server.isSameThread && !player.isRemoved && player.isAlive && !player.hasDisconnected() &&
                CuriosObservation.attachment(player) === attachment && attachment.asMap()[id] === native &&
                installation == CuriosSources.structure(player) && observation.stillInstalled() &&
                CuriosSources.structure(function) == functionRevision && CuriosSources.structure(cosmetic) == cosmeticsRevision &&
                function.slots == count && cosmetic.slots == count && native.isVisible == visible &&
                native.hasCosmetic() == hasCosmetic && native.canToggleRendering() == toggle
    }

    fun page(player: ServerPlayer, selection: CuriosPageRequest): NativePage? {
        if (!player.server.isSameThread || player.isRemoved || !player.isAlive || player.hasDisconnected()) return null
        val attachment = CuriosObservation.attachment(player) ?: return null
        val installation = CuriosSources.structure(player)
        val native = attachment.asMap()
        val groups = ArrayList<Group>()
        // The capability already orders its LinkedHashMap by ISlotType's native ordering.
        for ((id, group) in native) {
            val observation = CuriosObservation.read(group) ?: return null
            val count = observation.function.slots
            if (observation.cosmetic.slots != count || observation.renders.size != count || observation.actives.size != count) return null
            groups += Group(id, group, observation.function, observation.cosmetic, observation.renders, observation.actives,
                group.isVisible, group.hasCosmetic(), group.canToggleRendering(), count, observation)
        }
        val visible = groups.filter { it.visible }
        val hasCosmetics = visible.any { it.hasCosmetic && it.count > 0 }
        val cosmetic = selection.cosmetic && hasCosmetics
        val count = visible.sumOf { it.count.toLong() }
        val pageSize = CuriosConfig.SERVER.maxSlotsPerPage.get().coerceIn(1, MAX_PAGE_SLOTS)
        val pages = ((count + pageSize - 1) / pageSize).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        val selected = CuriosPageRequest(selection.page.coerceIn(0, pages - 1), cosmetic)
        var skip = selected.page.toLong() * pageSize
        val cells = ArrayList<NativeCell>(minOf(pageSize.toLong(), count).toInt())
        for (group in visible) {
            if (cells.size == pageSize) break
            if (skip >= group.count) {
                skip -= group.count
                continue
            }
            val isCosmetic = cosmetic && group.hasCosmetic
            val backing = if (isCosmetic) group.cosmetic else group.function
            val start = skip.toInt()
            val take = minOf(group.count - start, pageSize - cells.size)
            for (index in start until start + take) {
                cells += NativeCell(CuriosAddress(group.id, index, isCosmetic), backing, group.renders, group.actives,
                    group.toggle) { owner -> owner === player && group.stillInstalled(owner, attachment, installation) }
            }
            skip = 0
        }
        if (cells.isNotEmpty() && !CuriosSourceHooks.extractionAvailable()) return null
        val minimumColumns = CuriosConfig.SERVER.minimumColumns.get().coerceIn(1, 8)
        val columns = ((cells.size + 7) / 8).coerceIn(minOf(cells.size, minimumColumns), 8)
        return NativePage(
            Structure(Reference(attachment), installation, selected, pageSize, groups.map { it.structure() }),
            CuriosPage(selected, pages, columns, hasCosmetics, cells.map { it.flags }),
            cells,
        )
    }
}
