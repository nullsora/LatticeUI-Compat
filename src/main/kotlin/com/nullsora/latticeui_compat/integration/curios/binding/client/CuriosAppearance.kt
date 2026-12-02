package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.mojang.datafixers.util.Pair
import com.nullsora.latticeui.api.client.inventory.ModuleSlotAppearance
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosCellFlags
import com.nullsora.latticeui_compat.integration.curios.target.CuriosObservation
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.language.I18n
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.neoforged.neoforge.client.ClientTooltipFlag
import top.theillusivec4.curios.api.CuriosApi
import top.theillusivec4.curios.api.SlotContext
import top.theillusivec4.curios.api.extensions.ICurioSlotExtension

/** Native cosmetic hooks affect only provider-owned presentation of the core's stock mirror. */
internal object CuriosAppearance {
    val INVENTORY_TEXTURE = texture("inventory")
    private val cosmeticOff = texture("cosmetic_off")
    private val cosmeticOn = texture("cosmetic_on")

    fun modeTexture(cosmetic: Boolean) = if (cosmetic) cosmeticOn else cosmeticOff
    fun hasTexture(id: ResourceLocation): Boolean =
        Minecraft.getInstance()?.resourceManager?.getResource(id)?.isPresent == true

    private fun texture(name: String) = ResourceLocation.fromNamespaceAndPath("curios", "textures/gui/curios/$name.png")

    fun of(key: String, stack: ItemStack, flags: CuriosCellFlags): ModuleSlotAppearance? {
        val minecraft = Minecraft.getInstance() ?: return null
        val player = minecraft.player ?: return null
        val address = CuriosAddress.fromKey(key) {
            CuriosObservation.groups(player)?.keys.orEmpty()
        } ?: return null
        val context = SlotContext(address.identifier, player, address.index, address.cosmetic, flags.rendering)
        val extension = ICurioSlotExtension.from(address.identifier)
        val display = extension.getDisplayStack(context, stack.copy())
        val empty = if (display.isEmpty) {
            extension.getSlotTooltip(context, ClientTooltipFlag.of(
                if (minecraft.options.advancedItemTooltips) TooltipFlag.Default.ADVANCED else TooltipFlag.Default.NORMAL,
            )).ifEmpty {
                val keyName = "curios.identifier.${address.identifier}"
                val name = if (I18n.exists(keyName)) Component.translatable(keyName)
                           else Component.literal(address.identifier.replaceFirstChar(Char::titlecase))
                listOf(if (address.cosmetic) Component.translatable("curios.cosmetic").append(" ").append(name) else name)
            }
        } else emptyList()
        val inactive = if (flags.active) emptyList() else
            listOf(Component.translatable("curios.tooltip.inactive").withStyle(ChatFormatting.RED))
        val icon = CuriosApi.getSlot(address.identifier, player.level()).map { Pair.of(InventoryMenu.BLOCK_ATLAS, it.icon) }
            .orElse(null)
        return ModuleSlotAppearance(displayStack = display, emptyIcon = icon,
            emptyTooltip = if (display.isEmpty) empty + inactive else empty, tooltipSuffix = inactive)
    }
}
