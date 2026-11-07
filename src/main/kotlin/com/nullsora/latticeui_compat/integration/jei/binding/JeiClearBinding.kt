package com.nullsora.latticeui_compat.integration.jei.binding

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.client.ModuleInput
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.settings.KeyModifier
import org.lwjgl.glfw.GLFW

/** Event-snapshot projection of pinned NeoForge GUI modifier rules, not a global-state query. */
data class JeiClearBinding(val key: InputConstants.Key, val modifier: KeyModifier) {
    fun matches(input: ModuleInput, onOsx: Boolean): Boolean {
        val eventKey: InputConstants.Key
        val modifiers: Int
        when (input) {
            is ModuleInput.KeyPressed -> { eventKey = InputConstants.getKey(input.keyCode, input.scanCode); modifiers = input.modifiers }
            is ModuleInput.PointerPressed -> { eventKey = InputConstants.Type.MOUSE.getOrCreate(input.button); modifiers = input.modifiers }
            else -> return false
        }
        if (key == InputConstants.UNKNOWN || eventKey != key) return false
        val control = if (onOsx) GLFW.GLFW_MOD_SUPER else GLFW.GLFW_MOD_CONTROL
        return when (modifier) {
            KeyModifier.CONTROL -> modifiers and control != 0
            KeyModifier.SHIFT -> modifiers and GLFW.GLFW_MOD_SHIFT != 0
            KeyModifier.ALT -> modifiers and GLFW.GLFW_MOD_ALT != 0
            KeyModifier.NONE -> modifiers and (control or GLFW.GLFW_MOD_SHIFT or GLFW.GLFW_MOD_ALT) == 0
        }
    }
}

fun interface JeiClearBindingReader {
    fun read(): JeiClearBinding?
}

/** Reads the real public registration, never constructs or mutates a native JEI binding. */
class PublicJeiClearBindingReader(
    private val mappings: () -> Array<KeyMapping> = {
        // Client availability and headless fixtures may precede a constructed singleton.
        val client: Minecraft? = Minecraft.getInstance()
        client?.options?.keyMappings ?: emptyArray()
    },
) : JeiClearBindingReader {
    override fun read(): JeiClearBinding? {
        val mapping = mappings().filter { it.name == "key.jei.clearSearchBar" }.singleOrNull() ?: return null
        if (mapping.isUnbound) return null
        return JeiClearBinding(mapping.key, mapping.keyModifier)
    }
}
