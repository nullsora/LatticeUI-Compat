package com.nullsora.latticeui_compat.integration.backpack.binding

import com.nullsora.latticeui.api.carried.CarriedLocationProviders
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui.api.server.carried.ServerCarriedContainerProvider
import com.nullsora.latticeui.api.server.carried.ServerCarriedContainerView
import com.nullsora.latticeui.api.server.carried.ServerCarriedContainers
import com.nullsora.latticeui.api.server.carried.ServerCarriedSlot
import com.nullsora.latticeui.api.server.carried.ServerCarriedSource
import com.nullsora.latticeui.api.server.commands.ServerCommandContext
import com.nullsora.latticeui.api.server.commands.ServerCommands
import com.nullsora.latticeui.api.server.inventory.ModuleSlotIdentity
import com.nullsora.latticeui.api.server.inventory.ServerModuleSlot
import com.nullsora.latticeui.shared.carried.CarriedSlotRole
import com.nullsora.latticeui.shared.carried.MAX_CARRIED_EXTENSION_SLOTS
import com.nullsora.latticeui.shared.carried.SourceAddress
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_FAMILY
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_PRESENTATION
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackCommands
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackPage
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackStock
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackVersions
import com.nullsora.latticeui_compat.integration.backpack.shared.ToggleBackpackUpgrade
import com.nullsora.latticeui_compat.integration.backpack.shared.storageKey
import com.nullsora.latticeui_compat.integration.backpack.shared.upgradeKey
import com.nullsora.latticeui_compat.integration.backpack.target.BackpackTarget
import com.nullsora.latticeui_compat.integration.curios.binding.server.CuriosCarriedLocations
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory

/** Binds native SB state to the host; no backing state is cached by the extension. */
internal object BackpackIntegration : ServerCarriedContainerProvider {
    val registered get() = BackpackVersions.SELECTION.registered()

    fun register() {
        ServerCommands.register(BackpackCommands.SORT, ::sort)
        ServerCommands.register(BackpackCommands.OPEN, ::openNative)
        ServerCommands.register(BackpackCommands.TOGGLE, ::toggle)
        ServerCarriedContainers.register(BACKPACK_FAMILY, this)
    }

    fun allowsAddress(address: SourceAddress): Boolean = when (address.domain) {
        CarriedLocationProviders.PLAYER_MAIN -> address.qualifier.isEmpty() && address.position in 0 until Inventory.INVENTORY_SIZE
        CarriedLocationProviders.PLAYER_OFFHAND, CarriedLocationProviders.PLAYER_CHEST ->
            address.qualifier.isEmpty() && address.position == 0
        CuriosCarriedLocations.domain -> CuriosCarriedLocations.contains(address)
        else -> false
    }

    private fun location(source: ServerCarriedSource): BackpackTarget.Source? {
        val address = source.address
        if (!allowsAddress(address)) return null
        val index = address.position
        val position = when (address.domain) {
            CarriedLocationProviders.PLAYER_MAIN ->
                if (Inventory.isHotbarSlot(index)) BackpackTarget.Position.HOTBAR else BackpackTarget.Position.MAIN
            CarriedLocationProviders.PLAYER_OFFHAND -> BackpackTarget.Position.OFFHAND
            CarriedLocationProviders.PLAYER_CHEST -> BackpackTarget.Position.CHEST
            else -> {
                val curio = CuriosCarriedLocations.position(source.player, address) ?: return null
                return BackpackTarget.Source(BackpackTarget.Position.CURIOS, curio.identifier, curio.index)
            }
        }
        return BackpackTarget.Source(position, "", index)
    }

    override fun presentation(source: ServerCarriedSource): ResourceLocation? {
        val location = location(source) ?: return null
        return BACKPACK_PRESENTATION.takeIf { BackpackTarget.qualifies(source.player, location, source.stack) }
    }

    override fun prepare(source: ServerCarriedSource): Boolean {
        val location = location(source) ?: return false
        return BackpackTarget.prepare(source.player, location, source.stack, source::isCurrent)
    }

    override fun inventoryIdentity(source: ServerCarriedSource): Any? =
        BackpackTarget.storageIdentity(source.player, source.stack)

    private fun nativeView(source: ServerCarriedSource): BackpackTarget.View? {
        val location = location(source) ?: return null
        return BackpackTarget.resolve(source.player, location, source.stack, source::isCurrent)
    }

    override fun view(source: ServerCarriedSource): ServerCarriedContainerView? {
        val native = nativeView(source) ?: return null
        val inventory = native.inventory()
        val upgrades = native.upgrades()
        val upgradeSlots = native.upgradeSlots()
        val identity = native.inventoryIdentity()
        if (inventory.size + upgrades.size > MAX_CARRIED_EXTENSION_SLOTS ||
            upgrades.size != upgradeSlots.size || native.rows() !in 1..MAX_CARRIED_EXTENSION_SLOTS) return null
        val slots = buildList {
            inventory.forEachIndexed { index, slot ->
                add(ServerCarriedSlot(
                    ServerModuleSlot(storageKey(index), slot, ModuleSlotIdentity.logical(identity, index)),
                    suppliesMaterials = native.suppliesMaterials(index),
                    beforeClick = { menu, type, button, current ->
                        native.beforeStorageClick(index, menu, type, button, current)
                    },
                ))
            }
            upgrades.forEach { upgrade ->
                val index = upgrade.slot()
                add(ServerCarriedSlot(
                    ServerModuleSlot(upgradeKey(index), upgradeSlots[index],
                        ModuleSlotIdentity.logical(identity, MAX_CARRIED_EXTENSION_SLOTS + index)),
                    role = CarriedSlotRole.UPGRADE,
                    beforeClick = { menu, type, button, current ->
                        native.beforeUpgradeClick(index, upgrade.identity(), menu, type, button, current)
                    },
                ))
            }
        }
        val stock = BackpackStock(native.columns(), native.columnsTaken(), native.rows(), upgrades.map {
            BackpackStock.UpgradeState(it.canDisable(), it.enabled())
        })
        return ServerCarriedContainerView(BACKPACK_PRESENTATION, native.structure(), slots, stock.encode())
    }

    private fun ServerCommandContext.page(request: BackpackPage) =
        carriedInventory(BACKPACK_FAMILY, request.token, request.generation)

    private fun sort(context: ServerCommandContext, request: BackpackPage): CommandFinal<Unit> {
        val access = context.page(request) ?: return stale()
        val view = nativeView(access.source) ?: return stale()
        return if (access.isCurrent() && view.sort()) CommandFinal.Completed(Unit) else stale()
    }

    private fun toggle(context: ServerCommandContext, request: ToggleBackpackUpgrade): CommandFinal<Unit> {
        val access = context.page(request.page) ?: return stale()
        if (access.slot(upgradeKey(request.index)) == null) return stale()
        val view = nativeView(access.source) ?: return stale()
        val upgrade = view.upgrades().getOrNull(request.index) ?: return stale()
        if (!upgrade.canDisable()) return CommandFinal.Rejected(CommandRejection.UNAUTHORIZED)
        return if (access.isCurrent() && view.setEnabled(request.index, upgrade.identity(), request.enable))
            CommandFinal.Completed(Unit) else stale()
    }

    private fun openNative(context: ServerCommandContext, request: BackpackPage): CommandFinal<Unit> {
        val access = context.page(request) ?: return stale()
        val view = nativeView(access.source) ?: return stale()
        return if (access.isCurrent() && view.openNative(access::endHostAccess)) CommandFinal.Completed(Unit)
        else CommandFinal.Rejected(CommandRejection.UNAVAILABLE)
    }

    private fun stale() = CommandFinal.Rejected(CommandRejection.STALE_TARGET)
}
