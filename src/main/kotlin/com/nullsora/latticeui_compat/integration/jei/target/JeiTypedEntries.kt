package com.nullsora.latticeui_compat.integration.jei.target

import com.mojang.blaze3d.platform.InputConstants
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.ingredients.IIngredientRenderer
import mezz.jei.api.gui.builder.ITooltipBuilder
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.runtime.IJeiRuntime
import mezz.jei.common.gui.JeiTooltip
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.ChatFormatting
import net.minecraft.world.item.Item
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.entity.player.Player

/** Stateless typed SDK operations; no query/bookmark bridge state or cached renderer. */
internal object JeiTypedEntries {
    fun <T> show(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, action: NativeQueryAction) {
        val role = if (action == NativeQueryAction.RECIPES) RecipeIngredientRole.OUTPUT else RecipeIngredientRole.INPUT
        runtime.recipesGui.show(runtime.jeiHelpers.focusFactory.createFocus(role, ingredient))
    }

    fun <T> tooltip(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, builder: ITooltipBuilder, context: Item.TooltipContext, player: Player?, flag: TooltipFlag) {
        appendTooltip(runtime.ingredientManager.getIngredientRenderer(ingredient.type), ingredient, builder, context, player, flag)
    }

    private fun <T> appendTooltip(renderer: IIngredientRenderer<T>, ingredient: ITypedIngredient<T>, builder: ITooltipBuilder, context: Item.TooltipContext, player: Player?, flag: TooltipFlag) {
        renderer.getTooltip(builder, ingredient.ingredient, context, player, flag)
    }

    /** Scoped SDK drawing edge. The renderer/tooltip must never be retained by the callback. */
    fun <T> withTooltip(
        runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, context: Item.TooltipContext, player: Player?, flag: TooltipFlag,
        isCurrent: () -> Boolean, draw: (JeiTooltip, IIngredientRenderer<T>) -> Unit,
    ): Boolean {
        if (!isCurrent()) return false
        val renderer = runtime.ingredientManager.getIngredientRenderer(ingredient.type)
        val tooltip = JeiTooltip()
        appendTooltip(renderer, ingredient, tooltip, context, player, flag)
        if (!isCurrent()) return false
        draw(tooltip, renderer)
        return isCurrent()
    }

    /** Same-frame native font, mod-name and rich-component drawing; no retained renderer. */
    fun <T> drawTooltip(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, graphics: GuiGraphics, x: Int, y: Int, isCurrent: () -> Boolean): Boolean {
        val client = Minecraft.getInstance()
        val manager = runtime.ingredientManager
        val flag = if (client.options.advancedItemTooltips) TooltipFlag.ADVANCED else TooltipFlag.NORMAL
        return withTooltip(runtime, ingredient, Item.TooltipContext.of(client.level), client.player, flag, isCurrent) { tooltip, renderer ->
            tooltip.draw(graphics, x, y, ingredient, renderer, manager)
        }
    }

    fun recipeTooltip(entry: BookmarkEntry): JeiTooltip = JeiTooltip().apply {
        check(entry.kind == BookmarkKind.RECIPE) { "Expected a recipe bookmark descriptor" }
        add(Component.literal(checkNotNull(entry.categoryTitle)))
        add(Component.literal(checkNotNull(entry.categoryId)).withStyle(ChatFormatting.GRAY))
        add(Component.literal(checkNotNull(entry.recipeId)).withStyle(ChatFormatting.GRAY))
    }

    fun toggleBookmark(runtime: IJeiRuntime, ingredient: ITypedIngredient<*>): Boolean {
        val manager = runtime.bookmarkManager
        return if (manager.contains(ingredient)) manager.remove(ingredient) else manager.add(ingredient)
    }

    fun bookmarkActionForKey(runtime: IJeiRuntime, key: InputConstants.Key): Boolean =
        runtime.keyMappings.bookmark.isActiveAndMatches(key)

    fun <T> dimensions(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>): IngredientDimensions {
        val renderer = runtime.ingredientManager.getIngredientRenderer(ingredient.type)
        return IngredientDimensions(renderer.width, renderer.height)
    }

    fun <T> render(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, graphics: GuiGraphics, x: Int, y: Int) {
        runtime.ingredientManager.getIngredientRenderer(ingredient.type).render(graphics, ingredient.ingredient, x, y)
    }
}
