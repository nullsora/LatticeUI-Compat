package com.nullsora.latticeui_compat.integration.jei.binding

import com.mojang.blaze3d.platform.InputConstants
import com.nullsora.latticeui.api.client.ModuleInput
import net.neoforged.neoforge.client.settings.KeyModifier
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JeiClearBindingTest {
    @Test
    fun `pure event projection keeps GUI modifier semantics and key types without reading global input`() {
        val key = InputConstants.Type.KEYSYM.getOrCreate(75)
        fun matches(modifier: KeyModifier, flags: Int, mac: Boolean = false) =
            JeiClearBinding(key, modifier).matches(ModuleInput.KeyPressed(75, 77, flags), mac)
        assertTrue(matches(KeyModifier.NONE, 16 or 32)) // Caps/Num lock do not qualify as modifiers.
        assertFalse(matches(KeyModifier.NONE, 1))
        assertFalse(matches(KeyModifier.NONE, 2))
        assertFalse(matches(KeyModifier.NONE, 4))
        assertTrue(matches(KeyModifier.NONE, 8)) // Super is not CONTROL off Mac.
        assertTrue(matches(KeyModifier.NONE, 2, mac = true)) // Physical Ctrl is not Command.
        assertFalse(matches(KeyModifier.NONE, 8, mac = true))
        assertTrue(matches(KeyModifier.CONTROL, 3))
        assertFalse(matches(KeyModifier.CONTROL, 8))
        assertFalse(matches(KeyModifier.CONTROL, 2, mac = true))
        assertTrue(matches(KeyModifier.CONTROL, 9, mac = true))
        assertTrue(matches(KeyModifier.ALT, 7))
        assertTrue(matches(KeyModifier.SHIFT, 7))
        assertFalse(JeiClearBinding(key, KeyModifier.NONE).matches(ModuleInput.PointerPressed(0.0, 0.0, 75, 0), false))
        assertFalse(JeiClearBinding(InputConstants.UNKNOWN, KeyModifier.NONE).matches(ModuleInput.KeyPressed(-1, -1, 0), false))
        val scan = JeiClearBinding(InputConstants.Type.SCANCODE.getOrCreate(77), KeyModifier.NONE)
        assertTrue(scan.matches(ModuleInput.KeyPressed(-1, 77, 0), false))
        assertFalse(scan.matches(ModuleInput.KeyPressed(75, 77, 0), false))
        val shift = JeiClearBinding(InputConstants.Type.KEYSYM.getOrCreate(340), KeyModifier.NONE)
        assertFalse(shift.matches(ModuleInput.KeyPressed(340, 0, 1), false), "Do not invent a modifier-key exception absent from pinned clear matching")
    }
}
