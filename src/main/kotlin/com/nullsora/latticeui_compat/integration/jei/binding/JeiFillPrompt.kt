package com.nullsora.latticeui_compat.integration.jei.binding

import com.nullsora.latticeui.api.client.recipe.ClientRecipeFill
import com.nullsora.latticeui.api.client.recipe.ClientRecipeFillPrompt
import com.nullsora.latticeui.api.commands.CommandAvailability
import com.nullsora.latticeui.api.commands.recipe.RecipeFillAmount
import com.nullsora.latticeui.api.commands.recipe.RecipeFillCommands
import com.nullsora.latticeui.api.commands.recipe.RecipeFillReport
import com.nullsora.latticeui.api.commands.recipe.RecipeFillStatus
import com.nullsora.latticeui_compat.integration.bd.client.BdViews
import com.nullsora.latticeui_compat.integration.bd.shared.BD_MOD
import com.nullsora.latticeui_compat.integration.bd.shared.BD_VERSION
import com.nullsora.latticeui_compat.integration.bd.shared.BdCommands
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.neoforged.fml.ModList

internal class JeiFillPrompt(
    private val recipe: ResourceLocation,
    private val amount: RecipeFillAmount,
    private val fitsInventory: Boolean,
    private val current: () -> Boolean,
) : ClientRecipeFillPrompt {
    private val session = JeiFillSession()
    private val hasBd = ModList.get().getModContainerById(BD_MOD).orElse(null)?.modInfo?.version?.toString() == BD_VERSION
    private var dismissed = false
    private var resultTicks = 0
    override val closed get() = dismissed || resultTicks >= 40 || !current()
    override val blocksInput get() = !session.finished

    override fun tick(screen: Screen, ready: Boolean) {
        if (session.finished) { resultTicks++; return }
        session.tick(ready && !(hasBd && BdViews.restoring(screen))) {
            buildList {
                fun capture(label: String, commands: RecipeFillCommands, valid: () -> Boolean) {
                    val action = ClientRecipeFill.capture(screen, commands, recipe, amount, session.selection(valid)) ?: return
                    add(FillCandidate(label, { action.availability() == CommandAvailability.Available }, action::preview, action::fill))
                }
                if (fitsInventory) capture("inventory", RecipeFillCommands.INVENTORY, current)
                if (hasBd) {
                    BdViews.current(screen)?.let { generation ->
                        capture("bd", BdCommands.crafting) { current() && BdViews.current(screen) == generation }
                    }
                }
            }
        }
    }

    private fun report(value: RecipeFillReport) = when (value.status) {
        RecipeFillStatus.COMPLETE -> fillText("complete", value.copies)
        RecipeFillStatus.PARTIAL -> fillText("partial", value.filledInputs, value.requiredInputs)
        RecipeFillStatus.MISSING_MATERIALS -> fillText("missing")
        RecipeFillStatus.NO_RETURN_SPACE -> fillText("space")
        RecipeFillStatus.UNCHANGED -> fillText("unchanged")
    }

    private data class Button(val left: Int, val top: Int, val right: Int, val action: () -> Unit) {
        fun contains(x: Double, y: Double) = x >= left && x < right && y >= top && y < top + 18
    }
    private var buttons = listOf<Button>()
    private var displayed: FillStage.Choose? = null
    private var width = 0
    private var height = 0

    override fun render(screen: Screen, graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        val message = when (val stage = session.stage) {
            FillStage.Returning -> fillText("waiting")
            FillStage.Previewing, is FillStage.Ready -> fillText("previewing")
            FillStage.Filling -> fillText("request")
            is FillStage.Done -> report(stage.report)
            is FillStage.Failure -> fillText(stage.message)
            is FillStage.Choose -> return drawChoice(stage, screen, graphics, mouseX, mouseY)
        }
        if (blocksInput) message.append(" · Esc")
        val font = Minecraft.getInstance().font
        val line = font.plainSubstrByWidth(message.string, (screen.width - 12).coerceAtLeast(1))
        graphics.drawCenteredString(font, line, screen.width / 2, screen.height - font.lineHeight - 6, 0xFFFFFF)
    }

    private fun drawChoice(stage: FillStage.Choose, screen: Screen, graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        val font = Minecraft.getInstance().font
        val center = screen.width / 2
        val top = screen.height / 2 - 45
        val half = (center - 5).coerceIn(1, 155)
        val row = top + 42
        val controls = mutableListOf<Button>()
        fun line(text: Component, y: Int, color: Int = 0xFFFFFF) {
            graphics.drawCenteredString(font, font.plainSubstrByWidth(text.string, (half * 2 - 8).coerceAtLeast(1)), center, y, color)
        }
        fun button(left: Int, right: Int, y: Int, title: Component, action: () -> Unit) {
            val button = Button(left, y, right, action)
            controls += button
            val hover = button.contains(mouseX.toDouble(), mouseY.toDouble())
            graphics.fill(left, y, right, y + 18, if (hover) 0xFF36758D.toInt() else 0xFF374455.toInt())
            graphics.drawCenteredString(font, title, (left + right) / 2, y + 5, 0xFFFFFF)
        }
        graphics.fill(0, 0, screen.width, screen.height, 0x90000000.toInt())
        graphics.fill(center - half, top, center + half, top + 90, 0xFF19212C.toInt())
        line(fillText("choose").append(" · ").append(fillText(if (amount == RecipeFillAmount.SINGLE) "single" else "maximum")), top + 8, 0x7AE8FF)
        line(Component.literal(recipe.toString()), top + 23, 0xBBBBBB)
        val step = (half * 2 - 12) / stage.candidates.size
        stage.candidates.forEachIndexed { index, candidate ->
            val left = center - half + 6 + index * step
            button(left + 2, left + step - 2, row, fillText(candidate.label)) { session.choose(candidate) }
        }
        button(center - 44, center + 44, top + 66, fillText("close")) { dismissed = true }
        buttons = controls
        width = screen.width
        height = screen.height
        displayed = stage
    }

    override fun press(screen: Screen, mouseX: Double, mouseY: Double) {
        // Only accept a choice made against the exact targets and geometry last drawn.
        if (closed || screen.width != width || screen.height != height || session.stage !== displayed) return
        buttons.firstOrNull { it.contains(mouseX, mouseY) }?.action?.invoke()
    }
}
