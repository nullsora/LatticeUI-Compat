package com.nullsora.latticeui_compat.integration.curios.target

import com.nullsora.latticeui_compat.mixin.CuriosAttachmentObservation
import com.nullsora.latticeui_compat.mixin.CuriosStacksObservation
import net.minecraft.core.NonNullList
import net.minecraft.world.entity.player.Player
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler
import top.theillusivec4.curios.common.CuriosRegistry
import top.theillusivec4.curios.common.capability.CurioInventory
import top.theillusivec4.curios.common.inventory.CurioStacksHandler
import top.theillusivec4.curios.common.inventory.DynamicStackHandler

/** Borrows existing, settled 9.5.1 data. Neither a source query nor a host stock
 * observation is allowed to cause Curios to resize, deserialize, or return items. */
internal object CuriosObservation {
    fun attachmentReloadPending(player: Player): Boolean =
        (player.getExistingDataOrNull(CuriosRegistry.INVENTORY) as? CuriosAttachmentObservation)
            ?.`latticeui$isReloadPending`() == true

    fun groupUpdatePending(player: Player, identifier: String): Boolean =
        (groups(player)?.get(identifier) as? CuriosStacksObservation)?.`latticeui$isUpdatePending`() == true

    fun attachment(player: Player): CurioInventory? {
        val inventory = player.getExistingDataOrNull(CuriosRegistry.INVENTORY) ?: return null
        val observation = inventory as? CuriosAttachmentObservation ?: return null
        if (observation.`latticeui$isReloadPending`()) return null
        return inventory
    }

    fun groups(player: Player): Map<String, ICurioStacksHandler>? = attachment(player)?.asMap()

    class Group(
        val function: DynamicStackHandler,
        val cosmetic: DynamicStackHandler,
        val renders: NonNullList<Boolean>,
        val actives: NonNullList<Boolean>,
        private val observation: CuriosStacksObservation,
    ) {
        fun stillInstalled(): Boolean = !observation.`latticeui$isUpdatePending`() &&
            observation.`latticeui$functional`() === function && observation.`latticeui$cosmetic`() === cosmetic &&
            observation.`latticeui$renders`() === renders && observation.`latticeui$actives`() === actives
    }

    fun read(target: ICurioStacksHandler): Group? {
        if (target.javaClass != CurioStacksHandler::class.java) return null
        val observation = target as? CuriosStacksObservation ?: return null
        if (observation.`latticeui$isUpdatePending`()) return null
        val function = observation.`latticeui$functional`() as? DynamicStackHandler ?: return null
        val cosmetic = observation.`latticeui$cosmetic`() as? DynamicStackHandler ?: return null
        return Group(function, cosmetic, observation.`latticeui$renders`(), observation.`latticeui$actives`(), observation)
    }
}
