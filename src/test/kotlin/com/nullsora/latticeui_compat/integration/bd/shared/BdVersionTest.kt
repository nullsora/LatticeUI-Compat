package com.nullsora.latticeui_compat.integration.bd.shared

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BdVersionTest {
    @Test
    fun onlyVerifiedPairsSelectATerminal() {
        val supported = mapOf<Pair<String?, String?>, BdVersion>(
            ("0.8.0" to "0.1.12") to BdVersion.V080,
            ("0.9.1" to "0.3.4") to BdVersion.V091,
        )
        for (bd in listOf(null, "0.8.0", "0.8.3", "0.8.11", "0.9.0", "0.9.1", "0.9.1-beta")) {
            for (ui in listOf(null, "0.1.12", "0.2.0", "0.3.2", "0.3.3", "0.3.4", "0.3.5")) {
                assertEquals(supported[bd to ui], BdVersion.select(bd, ui), "BD $bd, CompixelUI $ui")
            }
        }
    }
}
