package com.nullsora.latticeui_compat.integration.jei.target

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class JeiTargetDependencyTest {
    @Test fun `native readiness and query correctness do not require always on diagnostic clocks`() {
        for (name in listOf("JeiQueries.kt", "JeiQueryAdapter456.kt")) {
            val source = Files.readString(Path.of("src/main/kotlin/com/nullsora/latticeui_compat/integration/jei/target", name))
            assertTrue(!source.contains("System.nanoTime"), "$name still times ordinary queries/binding outside explicit core recording")
        }
        val extraAreas = Files.readString(Path.of("src/main/kotlin/com/nullsora/latticeui_compat/integration/jei/binding/JeiExtraAreas.kt"))
        assertTrue(extraAreas.contains("ClientUiDiagnostics.begin"))
        assertTrue(!extraAreas.contains("JeiQueries"), "optional timing must not trigger query/binding work to compute exclusions")
    }

    @Test fun `native JEI target has no LatticeUI dependency including qualified references`() {
        val sources = listOf("kotlin", "java").flatMap { language ->
            val root = Path.of("src/main", language, "com/nullsora/latticeui_compat/integration/jei/target")
            if (!Files.isDirectory(root)) emptyList() else Files.walk(root).use { paths ->
                paths.filter { Files.isRegularFile(it) && (it.toString().endsWith(".kt") || it.toString().endsWith(".java")) }.toList()
            }
        }
        assertTrue(sources.isNotEmpty(), "constraint must inspect the real JEI target sources")
        // Also reject binding imports: an indirect route back to core is not a native capability.
        val dependency = Regex("com\\.nullsora\\.latticeui(?:[.$/]|\\b)|com\\.nullsora\\.latticeui_compat\\.(?!integration\\.jei\\.target(?:[.$/]|\\b))")
        val violations = sources.filter { file ->
            val source = Files.readString(file).replace(Regex("/\\*[\\s\\S]*?\\*/|//[^\\r\\n]*"), "")
            dependency.containsMatchIn(source)
        }
        assertTrue(violations.isEmpty(), "native JEI target depends on core or its binding: $violations")
    }
}
