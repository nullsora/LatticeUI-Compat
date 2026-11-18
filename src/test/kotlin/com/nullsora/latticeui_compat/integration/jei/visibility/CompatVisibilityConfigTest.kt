package com.nullsora.latticeui_compat.integration.jei.visibility

import com.nullsora.latticeui_compat.client.CompatClientConfig
import net.neoforged.neoforge.common.ModConfigSpec
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CompatVisibilityConfigTest {
    @Test fun `both native client options default off without forcing JEI visible`() {
        for (path in listOf("jei.hideInBackpack", "jei.hideInSharedOverlay")) {
            val value = CompatClientConfig.SPEC.values.get<Any?>(path)
            assertInstanceOf(ModConfigSpec.BooleanValue::class.java, value, path)
            assertEquals(false, (value as ModConfigSpec.BooleanValue).default)
        }
        assertEquals(JeiVisibilitySettings(), CompatClientConfig.visibility(), "Unloaded config is pass-through")
    }
}
