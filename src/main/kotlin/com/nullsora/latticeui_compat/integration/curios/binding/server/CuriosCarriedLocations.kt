package com.nullsora.latticeui_compat.integration.curios.binding.server

import com.nullsora.latticeui.api.carried.CarriedLocationProvider
import com.nullsora.latticeui.shared.carried.MAX_SOURCE_QUALIFIER_LENGTH
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.target.CuriosObservation
import com.nullsora.latticeui_compat.integration.curios.target.CuriosSources
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** Native functional cells are the only Curios carrying positions. */
internal object CuriosCarriedLocations : CarriedLocationProvider {
    override val domain: ResourceLocation = ResourceLocation.parse("latticeui_compat:curios_function")

    fun address(identifier: String, index: Int): SourceAddress =
        SourceAddress(domain, index, CuriosAddress.identifierKey(identifier, MAX_SOURCE_QUALIFIER_LENGTH))

    override fun contains(address: SourceAddress): Boolean =
        address.domain == domain && address.position >= 0 &&
            address.qualifier.length <= MAX_SOURCE_QUALIFIER_LENGTH && CuriosAddress.isIdentifierKey(address.qualifier)

    fun position(player: Player, address: SourceAddress): CuriosSources.Position? {
        if (!contains(address)) return null
        val identifier = CuriosAddress.identifierFromKey(address.qualifier, MAX_SOURCE_QUALIFIER_LENGTH) {
            CuriosSources.identifiers(player)
        } ?: return null
        return CuriosSources.Position(identifier, address.position)
    }

    override fun positions(player: Player): Iterable<SourceAddress> =
        CuriosSources.activePositions(player).map { address(it.identifier, it.index) }

    override fun resolve(player: Player, address: SourceAddress): ItemStack? =
        position(player, address)?.let { CuriosSources.carriedStack(player, it) }

    override fun addressOf(player: Player, slot: Slot): SourceAddress? =
        CuriosSources.positionOf(player, slot)?.let { address(it.identifier, it.index) }

    override fun isReadyForRestore(player: ServerPlayer, address: SourceAddress): Boolean {
        if (CuriosObservation.attachmentReloadPending(player)) return false
        val position = position(player, address) ?: return true
        return !CuriosObservation.groupUpdatePending(player, position.identifier)
    }

    override fun watch(player: ServerPlayer, address: SourceAddress, stack: ItemStack,
                       beforeChange: Runnable): AutoCloseable? {
        val position = position(player, address) ?: return null
        if (CuriosSources.carriedStack(player, position) !== stack) return null
        val source = CuriosSources.observePosition(player, position)?.takeIf { it.active } ?: return null
        return CuriosSources.watchHandlerMutation(source) { beforeChange.run() }
    }
}
