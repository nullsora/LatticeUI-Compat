package com.nullsora.latticeui_compat.integration.jei.visibility

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode

/** Fixed shipped class-byte contracts are supplemental, not an executed Mixin weave. */
class JeiVisibilityLoadingTest {
    private fun bytes(name: String): ByteArray? = javaClass.classLoader.getResourceAsStream("$name.class")?.use { it.readBytes() }

    @Test fun `only exact client version with the complete native contract is selected before linking targets`() {
        var reads = 0
        val source: (String) -> ByteArray? = { reads++; bytes(it) }
        assertFalse(JeiVisibilityContract.eligible(false, "19.69.0.456", source))
        assertFalse(JeiVisibilityContract.eligible(true, null, source))
        assertFalse(JeiVisibilityContract.eligible(true, "19.69.0.457", source))
        assertEquals(0, reads, "Side/mod/version failures must not request target bytes")
        assertTrue(JeiVisibilityContract.eligible(true, "19.69.0.456", source))
        assertFalse(JeiVisibilityContract.eligible(true, "19.69.0.456") { null })
        val gui = JeiVisibilityContract.read(bytes(JeiVisibilityContract.GUI))
        assertFalse(JeiVisibilityContract.validWoven(gui), "Original signatures are not inserted hook evidence")
        val frame = JeiVisibilityContract.method(gui, "updateOverlayProperties", JeiVisibilityContract.FRAME)
        val update = frame.instructions.filterIsInstance<MethodInsnNode>().last { it.owner == JeiVisibilityContract.UPDATER && it.name == "updateGuiProperties" }
        (update.previous as VarInsnNode).`var` = 3
        val changed = ClassWriter(0).also(gui::accept).toByteArray()
        assertFalse(JeiVisibilityContract.eligible(true, JeiVisibilityContract.VERSION) {
            if (it == JeiVisibilityContract.GUI) changed else bytes(it)
        }, "Both native calls must read the same properties slot")
    }

    @Test fun `runtime witnesses never enable only the last sidebar in a frame`() {
        val evidence = JeiVisibilityEvidence()
        for (witness in listOf(JeiVisibilityEvidence.RIGHT_GETTER, JeiVisibilityEvidence.LEFT_GETTER,
            JeiVisibilityEvidence.BIND, JeiVisibilityEvidence.NATIVE_CHANGE)) evidence.observe(witness)
        assertFalse(evidence.beginFrame(), "The incomplete group must remain pass-through")
        evidence.observe(JeiVisibilityEvidence.FRAME_PROPERTIES)
        evidence.observe(JeiVisibilityEvidence.FRAME_END)
        assertFalse(evidence.ready(), "The last callback cannot change the current frame's decision")
        assertTrue(evidence.beginFrame(), "Only the next stable boundary may enable the whole group")
    }

    @Test fun `post checker requires a real slot write before both native consumers`() {
        val gui = JeiVisibilityContract.read(bytes(JeiVisibilityContract.GUI))
        val mixin = JeiVisibilityContract.read(bytes("com/nullsora/latticeui_compat/mixin/JeiGuiEventHandlerMixin"))
        val frame = JeiVisibilityContract.method(gui, "updateOverlayProperties", JeiVisibilityContract.FRAME)
        // One GUI projection exercises the CHECKER with actual compiled callback bodies. It is
        // never emitted/loaded and is NOT evidence of an executed Mixin weave.
        for (source in mixin.methods.filter { it.name.startsWith("latticeuiCompat\$") }) {
            val handler = MethodNode(source.access, "projected\$${source.name}", source.desc, source.signature, source.exceptions.toTypedArray())
            source.accept(handler)
            gui.methods.add(handler)
            val call = MethodInsnNode(Opcodes.INVOKESPECIAL, gui.name, handler.name, handler.desc, false)
            val code = InsnList().apply {
                add(VarInsnNode(Opcodes.ALOAD, 0))
                if (source.name.endsWith("\$properties")) {
                    add(VarInsnNode(Opcodes.ALOAD, 2))
                    add(VarInsnNode(Opcodes.ALOAD, 1))
                    add(VarInsnNode(Opcodes.ALOAD, 2))
                    add(call)
                    add(VarInsnNode(Opcodes.ASTORE, 2))
                } else {
                    add(VarInsnNode(Opcodes.ALOAD, 1))
                    add(VarInsnNode(Opcodes.ALOAD, 2))
                    add(InsnNode(Opcodes.ACONST_NULL))
                    add(call)
                }
            }
            if (source.name.endsWith("\$properties")) frame.instructions.insert(code)
            else frame.instructions.insertBefore(frame.instructions.last { it.opcode == Opcodes.RETURN }, code)
        }
        assertTrue(JeiVisibilityContract.validWoven(gui))
        frame.instructions.remove(frame.instructions.filterIsInstance<VarInsnNode>().single { it.opcode == Opcodes.ASTORE && it.`var` == 2 })
        assertFalse(JeiVisibilityContract.validWoven(gui), "A present handler without the slot write cannot authorize hiding")
    }

    @Test fun `early plugin common config and unselected observer never link forbidden optional types`() {
        val root = "com.nullsora.latticeui_compat."
        val visibility = root + "integration.jei.visibility."
        val early = isolated(emptySet(), listOf("net.minecraft.", "mezz.jei.", "kotlin.",
            "top.theillusivec4.curios.", "net.p3pp3rf1y.sophisticatedbackpacks.", "net.p3pp3rf1y.sophisticatedcore."),
            ownPrefix = root)
        for (name in listOf("mixin.CompatMixinPlugin", "integration.backpack.target.mixin.BackpackMixinPlugin")) {
            val plugin = early.loadClass(root + name).getConstructor().newInstance()
            assertSame(early, plugin.javaClass.classLoader)
            plugin.javaClass.getMethod("onLoad", String::class.java).invoke(plugin, plugin.javaClass.packageName)
            assertEquals(emptyList<String>(), plugin.javaClass.getMethod("getMixins").invoke(plugin))
        }
        for (name in listOf("InventorySelection", "curios.binding.CuriosVersions", "backpack.shared.BackpackVersions")) {
            val type = Class.forName(root + "integration." + name, true, early)
            assertSame(early, type.classLoader)
            type.declaredClasses.forEach { assertSame(early, it.classLoader) }
        }
        val common = isolated(setOf(root + "LatticeUICompat", root + "LatticeUICompat\$Companion", root + "client.CompatClientConfig", visibility + "JeiVisibilitySettings"),
            listOf("net.minecraft.client.", "mezz.jei."))
        assertNotNull(common.loadClass(root + "client.CompatClientConfig").getField("SPEC").get(null))
        assertEquals(1, common.loadClass(root + "LatticeUICompat").declaredConstructors.size)
        val client = isolated(setOf(root + "client.CompatJeiVisibilityEvents", visibility + "JeiVisibilityWeave"), listOf("mezz.jei.", visibility + "JeiVisibilityHooks"))
        val observer = client.loadClass(root + "client.CompatJeiVisibilityEvents")
        observer.getMethod("tick", net.neoforged.neoforge.client.event.ClientTickEvent.Pre::class.java)
            .invoke(observer.getField("INSTANCE").get(null), net.neoforged.neoforge.client.event.ClientTickEvent.Pre())
    }

    private fun isolated(own: Set<String>, forbidden: List<String>, ownPrefix: String? = null) = object : ClassLoader(javaClass.classLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (forbidden.any { name.startsWith(it) }) throw AssertionError("Forbidden optional/client linking: $name")
            if (name !in own && (ownPrefix == null || !name.startsWith(ownPrefix))) return super.loadClass(name, resolve)
            synchronized(getClassLoadingLock(name)) {
                val type = findLoadedClass(name) ?: parent.getResourceAsStream(name.replace('.', '/') + ".class")!!.use {
                    val data = it.readBytes(); defineClass(name, data, 0, data.size)
                }
                if (resolve) resolveClass(type)
                return type
            }
        }
    }
}
