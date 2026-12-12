package com.nullsora.latticeui_compat.integration.backpack.binding.client

import com.nullsora.latticeui.api.client.carried.ClientCarriedAccess
import com.nullsora.latticeui.api.client.carried.ClientCarriedAction
import com.nullsora.latticeui.api.client.carried.ClientCarriedContainers
import com.nullsora.latticeui.api.client.carried.ClientCarriedPresentation
import com.nullsora.latticeui.api.client.carried.ClientCarriedSkin
import com.nullsora.latticeui.api.client.carried.ClientCarriedSprite
import com.nullsora.latticeui.api.client.carried.ClientCarriedView
import com.nullsora.latticeui.api.client.commands.CommandSubmission
import com.nullsora.latticeui.api.client.commands.HostCommandPort
import com.nullsora.latticeui.api.commands.CommandDefinition
import com.nullsora.latticeui.api.commands.CommandFinal
import com.nullsora.latticeui.api.commands.CommandRejection
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackIntegration
import com.nullsora.latticeui_compat.integration.backpack.binding.BackpackVersions
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_FAMILY
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_MODULE_ID
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_PRESENTATION
import com.nullsora.latticeui_compat.integration.backpack.shared.BACKPACK_VIEWPORT
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackCommands
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackPage
import com.nullsora.latticeui_compat.integration.backpack.shared.BackpackStock
import com.nullsora.latticeui_compat.integration.backpack.shared.ToggleBackpackUpgrade
import com.nullsora.latticeui_compat.integration.backpack.shared.upgradeKey
import com.nullsora.latticeui_compat.integration.backpack.target.BackpackTarget
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import java.util.Locale

internal object BackpackClientIntegration {
    // Regions in the pinned Sophisticated Core sheets; resource packs remain in control.
    private fun sprite(sheet: String, u: Int, v: Int, width: Int = 12, height: Int = 12) =
        ClientCarriedSprite(ResourceLocation.fromNamespaceAndPath(BackpackVersions.SC_MOD, "textures/gui/$sheet.png"),
            u, v, width, height)

    private val skin = ClientCarriedSkin(
        panel = sprite("storage_background_12", 4, 4, 220, 162),
        slot = sprite("slots_background", 0, 0, 18, 18),
        button = sprite("gui_controls", 29, 18),
        hoveredButton = sprite("gui_controls", 41, 18),
        switch = sprite("gui_controls", 65, 0, 6),
        hoveredSwitch = sprite("gui_controls", 71, 0, 6),
    )

    fun register() = ClientCarriedContainers.register(
        BACKPACK_FAMILY, BACKPACK_MODULE_ID,
        { address, stack -> BackpackIntegration.allowsAddress(address) && suggestsBackpack(stack) },
        mapOf(BACKPACK_PRESENTATION to ClientCarriedPresentation(setOf(BACKPACK_VIEWPORT), ::describe)),
    )

    private fun suggestsBackpack(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        if (BackpackIntegration.registered) return BackpackTarget.isOrdinaryBackpack(stack)
        // Recognize the native entry for an unavailable diagnostic without linking the fixed bridge.
        val id = BuiltInRegistries.ITEM.getKey(stack.item)
        return id.namespace == BackpackVersions.SB_MOD && (id.path == "backpack" || id.path.endsWith("_backpack"))
    }

    private fun describe(access: ClientCarriedAccess): ClientCarriedView? {
        val stock = BackpackStock.decode(access.metadata) ?: return null
        val page = BackpackPage(access.token, access.generation)
        return ClientCarriedView(skin, buildList {
            add(ClientCarriedAction(text("sort"), sprite("icons", 0, 144)) { submit(it, BackpackCommands.SORT, page) })
            add(ClientCarriedAction(text("open_native"), sprite("icons", 64, 48, 16, 16)) {
                submit(it, BackpackCommands.OPEN, page)
            })
            stock.upgrades.forEachIndexed { index, upgrade ->
                if (upgrade.canDisable) add(ClientCarriedAction(
                    text(if (upgrade.enabled) "disable_upgrade" else "enable_upgrade"),
                    sprite("icons", if (upgrade.enabled) 4 else 0, 128, 4, 10),
                    upgradeSlot = upgradeKey(index),
                ) { submit(it, BackpackCommands.TOGGLE, ToggleBackpackUpgrade(page, index, !upgrade.enabled)) })
            }
        })
    }

    private fun <P : Any> submit(port: HostCommandPort, command: CommandDefinition<P, Unit>, request: P) {
        val submission = port.submit(command, request) { result ->
            if (result is CommandFinal.Rejected) rejected(result.reason)
        }
        if (submission is CommandSubmission.LocalRejected) rejected(submission.reason)
    }

    private fun rejected(reason: CommandRejection) {
        val cause = Component.translatable("screen.latticeui_compat.command.${reason.name.lowercase(Locale.ROOT)}")
        Minecraft.getInstance().player?.displayClientMessage(text("rejected", cause), true)
    }

    private fun text(key: String, vararg args: Any) =
        Component.translatable("screen.latticeui_compat.backpack.$key", *args)
}
