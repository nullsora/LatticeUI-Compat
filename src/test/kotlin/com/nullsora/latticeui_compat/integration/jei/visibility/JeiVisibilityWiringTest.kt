package com.nullsora.latticeui_compat.integration.jei.visibility

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.FieldInsnNode
import com.nullsora.latticeui_compat.client.CompatConfigScreen
import com.nullsora.latticeui_compat.client.CompatJeiVisibilityEvents
import net.neoforged.bus.api.BusBuilder

/** Compiled callbacks, versioned callsites and client registration. NOT an executed Mixin weave. */
class JeiVisibilityWiringTest {
    private fun node(name: String) = javaClass.classLoader.getResourceAsStream("$name.class")!!.use {
        JeiVisibilityContract.read(it.readBytes())
    }
    private fun values(annotation: AnnotationNode) = annotation.values.chunked(2).associate { it[0] as String to it[1] }

    @Test fun `recipe selection mixin wraps only the saved Runnable store on close`() {
        val mixin = node("com/nullsora/latticeui_compat/mixin/JeiRecipesGuiMixin")
        val target = values(mixin.invisibleAnnotations.single { it.desc.endsWith("/Mixin;") })
        assertEquals(listOf("mezz.jei.gui.recipes.RecipesGui"), target["targets"])
        assertEquals(false, target["remap"])
        val modifier = mixin.methods.single { it.name.endsWith("\$parentSelection") }
        assertEquals("(Ljava/lang/Runnable;)Ljava/lang/Runnable;", modifier.desc)
        val annotation = values(modifier.visibleAnnotations.single { it.desc.endsWith("/ModifyVariable;") })
        assertEquals(listOf("onClose()V"), annotation["method"])
        assertEquals("STORE", values(annotation["at"] as AnnotationNode)["value"])
        assertEquals(1, annotation["index"])
        assertNotEquals(true, annotation["argsOnly"])
        assertEquals(0, annotation["require"])
        assertEquals(false, annotation["remap"])
    }

    @Test fun `mixins are optional and only the early plugin can select the entire group`() {
        val config = javaClass.getResourceAsStream("/latticeui_compat.mixins.json")!!.reader().use { JsonParser.parseReader(it).asJsonObject }
        assertFalse(config["required"].asBoolean)
        assertEquals(0, config["injectors"].asJsonObject["defaultRequire"].asInt)
        assertEquals("com.nullsora.latticeui_compat.mixin.CompatMixinPlugin", config["plugin"].asString)
        assertEquals(0, config["mixins"].asJsonArray.size())
        assertNull(config["client"], "Unsupported targets are not even enumerated by the static config")
        val modifier = node("com/nullsora/latticeui_compat/mixin/JeiGuiEventHandlerMixin").methods.single { it.name.endsWith("\$properties") }
        assertEquals("(${JeiVisibilityContract.PROPERTIES}${JeiVisibilityContract.SCREEN}${JeiVisibilityContract.PROPERTIES})${JeiVisibilityContract.PROPERTIES}", modifier.desc)
        val annotation = values(modifier.visibleAnnotations.single { it.desc.endsWith("/ModifyVariable;") })
        assertEquals(listOf("updateOverlayProperties" + JeiVisibilityContract.FRAME), annotation["method"])
        assertEquals(2, annotation["index"])
        assertEquals(true, annotation["argsOnly"])
        assertEquals(0, annotation["require"])
        assertEquals(false, annotation["remap"])
        assertEquals("HEAD", values(annotation["at"] as AnnotationNode)["value"])
    }

    @Test fun `native config factory and independent observer are client only and never cancel input events`() {
        val prefix = "com/nullsora/latticeui_compat/client/"
        val config = node(prefix + "CompatConfigScreen")
        val calls = config.methods.flatMap { it.instructions.filterIsInstance<MethodInsnNode>() }
        assertTrue(calls.any { it.name == "registerExtensionPoint" })
        assertTrue(calls.any { it.owner == "net/neoforged/neoforge/client/gui/ConfigurationScreen" && it.name == "<init>" })
        for (name in listOf("CompatConfigScreen", "CompatJeiVisibilityEvents")) {
            val type = node(prefix + name)
            val subscriber = values(type.visibleAnnotations.single { it.desc.endsWith("/EventBusSubscriber;") })
            val sides = subscriber["value"] as List<*>
            assertEquals("CLIENT", (sides.single() as Array<*>)[1])
            assertFalse(type.methods.flatMap { it.instructions.filterIsInstance<MethodInsnNode>() }.any { it.name == "setCanceled" })
        }
        val events = node(prefix + "CompatJeiVisibilityEvents")
        assertTrue(events.methods.any { it.name == "tick" && it.desc.contains("ClientTickEvent\$Pre") })
        val common = node("com/nullsora/latticeui_compat/LatticeUICompat")
        assertTrue(common.methods.flatMap { it.instructions.filterIsInstance<MethodInsnNode>() }.any { it.name == "registerConfig" })
        assertTrue(common.methods.flatMap { it.instructions.filterIsInstance<FieldInsnNode>() }.any {
            it.owner == "net/neoforged/fml/config/ModConfig\$Type" && it.name == "CLIENT"
        })
    }

    @Test fun `both native config options are localized in both languages`() {
        for (language in listOf("en_us", "zh_cn")) {
            val lang = javaClass.getResourceAsStream("/assets/latticeui_compat/lang/$language.json")!!.reader().use { JsonParser.parseReader(it).asJsonObject }
            for (suffix in listOf("jei", "jei.hideInBackpack", "jei.hideInSharedOverlay", "jei.hideInBackpack.tooltip", "jei.hideInSharedOverlay.tooltip"))
                assertTrue(lang["latticeui_compat.configuration.$suffix"]?.asString?.isNotBlank() == true)
        }
    }

    @Test fun `Kotlin object subscribers register on the real event bus without invalid cancellation flags`() {
        for (subscriber in listOf(CompatConfigScreen, CompatJeiVisibilityEvents)) {
            val bus = BusBuilder.builder().build()
            try { assertDoesNotThrow { bus.register(subscriber) } }
            finally { bus.unregister(subscriber) }
        }
    }
}
