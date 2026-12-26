package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.ClientHostPresentation
import com.nullsora.latticeui.api.client.recipe.ClientRecipeFill
import com.nullsora.latticeui.api.commands.recipe.RecipeFillAmount
import mezz.jei.api.constants.RecipeTypes
import mezz.jei.api.constants.VanillaTypes
import mezz.jei.api.gui.IRecipeLayoutDrawable
import mezz.jei.api.gui.builder.ITooltipBuilder
import mezz.jei.api.gui.buttons.IButtonState
import mezz.jei.api.gui.buttons.IIconButtonController
import mezz.jei.api.gui.drawable.IDrawable
import mezz.jei.api.gui.inputs.IJeiUserInput
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeHolder
import net.minecraft.world.item.crafting.ShapedRecipe
import net.minecraft.world.item.crafting.ShapelessRecipe
import org.lwjgl.glfw.GLFW

internal fun fillText(key: String, vararg args: Any) =
    Component.translatable("screen.latticeui_compat.jei.fill.$key", *args)

/** Separate from JEI transfer handlers, the search bridge and any stored bookmark snapshot. */
internal class JeiFillButtons : IRecipeButtonControllerFactory {
    private var runtime: IJeiRuntime? = null
    private var lifetime = Any()

    fun bind(next: IJeiRuntime?) {
        lifetime = Any()
        runtime = next
    }

    override fun <T> createButtonController(layout: IRecipeLayoutDrawable<T>): IIconButtonController {
        val token = lifetime
        val holder = layout.recipe as? RecipeHolder<*>
        val recipe = holder?.value() as? CraftingRecipe
        val supported = layout.recipeCategory.recipeType == RecipeTypes.CRAFTING &&
            recipe != null && recipe.fits(3) &&
            layout.recipeSlotsView.getSlotViews(RecipeIngredientRole.INPUT).let { slots ->
                slots.any { slot -> slot.allIngredientsList.any { it != null } } &&
                    slots.all { slot -> slot.allIngredientsList.all { it == null || it.type === VanillaTypes.ITEM_STACK } }
            }
        fun eligible(): Boolean {
            val gui = runtime?.recipesGui ?: return false
            val page = gui as? Screen ?: return false
            val parent = gui.parentScreen.orElse(null) ?: return false
            return token === lifetime && ClientRecipeFill.canReturnFrom(page, parent)
        }
        return JeiFillButton(supported, ::eligible) { amount ->
            val page = runtime?.recipesGui as? Screen ?: return@JeiFillButton
            val parent = runtime?.recipesGui?.parentScreen?.orElse(null) ?: return@JeiFillButton
            val id = requireNotNull(holder).id()
            val fitsInventory = requireNotNull(recipe).fits(2)
            val client = Minecraft.getInstance()
            fun current() = lifetime === token && client.level?.recipeManager?.byKey(id)?.orElse(null)?.value() === recipe
            if (!current() || !ClientRecipeFill.returnFromPage(page, parent, JeiFillPrompt(id, amount, fitsInventory, ::current))) {
                client.gui.setOverlayMessage(fillText("stale"), false)
            }
        }
    }
}

internal class JeiFillButton(
    private val supported: Boolean,
    private val eligible: () -> Boolean,
    private val shiftDown: () -> Boolean = Screen::hasShiftDown,
    private val open: (RecipeFillAmount) -> Unit,
) : IIconButtonController {
    override fun initState(state: IButtonState) {
        state.setIcon(FillIcon)
        // JEI may size the layout before installing RecipesGui. Reserve the side
        // button in that pass; only a real page/return can ever accept input.
        val screen = Minecraft.getInstance().screen
        if (screen != null && ClientHostPresentation.activeKind(screen) != null) {
            state.setVisible(true)
            state.setActive(false)
        } else updateState(state)
    }

    override fun updateState(state: IButtonState) {
        val visible = eligible()
        state.setVisible(visible)
        state.setActive(visible && supported)
    }

    override fun getTooltips(tooltip: ITooltipBuilder) {
        tooltip.add(fillText("title"))
        tooltip.add(fillText(if (supported) "hint" else "unsupported"))
    }

    override fun onPress(input: IJeiUserInput): Boolean {
        if (!supported || !eligible()) return false
        // JEI's input probe is not a server preview and must not even leave the page.
        if (!input.isSimulate) {
            // Both supported mouse factories pass 0 modifiers, even on a Shift-click.
            val maximum = input.modifiers and GLFW.GLFW_MOD_SHIFT != 0 || shiftDown()
            open(if (maximum) RecipeFillAmount.MAXIMUM else RecipeFillAmount.SINGLE)
        }
        return true
    }
}

internal fun CraftingRecipe.fits(side: Int): Boolean = canCraftInDimensions(side, side) && when (this) {
    is ShapedRecipe -> width in 1..side && height in 1..side && ingredients.size == width * height && ingredients.any { !it.isEmpty }
    is ShapelessRecipe -> ingredients.size in 1..side * side && ingredients.none { it.isEmpty }
    else -> false
}

private object FillIcon : IDrawable {
    override fun getWidth() = 9
    override fun getHeight() = 9
    override fun draw(graphics: GuiGraphics, x: Int, y: Int) {
        graphics.drawCenteredString(Minecraft.getInstance().font, "L", x + 4, y, 0x7AE8FF)
    }
}
