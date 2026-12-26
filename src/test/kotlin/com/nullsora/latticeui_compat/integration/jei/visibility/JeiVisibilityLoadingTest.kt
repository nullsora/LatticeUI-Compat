package com.nullsora.latticeui_compat.integration.jei.visibility

import com.nullsora.latticeui_compat.integration.jei.target.JeiVersion
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode

/** Fixed shipped class-byte contracts are supplemental, not an executed Mixin weave. */
class JeiVisibilityLoadingTest {
    private fun bytes(name: String): ByteArray? = javaClass.classLoader.getResourceAsStream("$name.class")?.use { it.readBytes() }
    private val installed = mezz.jei.api.IModPlugin::class.java.`package`.implementationVersion
    private val selected = requireNotNull(JeiVersion.select(installed))

    @Test fun `only exact client version with the complete native contract is selected before linking targets`() {
        var reads = 0
        val source: (String) -> ByteArray? = { reads++; bytes(it) }
        assertFalse(JeiVisibilityContract.eligible(false, "19.69.0.456", source))
        assertFalse(JeiVisibilityContract.eligible(true, null, source))
        assertFalse(JeiVisibilityContract.eligible(true, "19.69.0.457", source))
        assertEquals(0, reads, "Side/mod/version failures must not request target bytes")
        assertTrue(JeiVisibilityContract.eligible(true, installed, source), installed)
        assertFalse(JeiVisibilityContract.eligible(true, installed) { null })
        val other = if (installed == "19.69.0.456") "19.76.1.484" else "19.69.0.456"
        assertFalse(JeiVisibilityContract.eligible(true, other, source), "Never use the other version's original class group")
        val gui = JeiVisibilityContract.read(bytes(JeiVisibilityContract.GUI))
        assertFalse(JeiVisibilityContract.validWoven(gui, selected), "Original signatures are not inserted hook evidence")
        val frame = JeiVisibilityContract.method(gui, "updateOverlayProperties", JeiVisibilityContract.FRAME)
        val update = frame.instructions.filterIsInstance<MethodInsnNode>().last { it.owner == JeiVisibilityContract.UPDATER && it.name == "updateGuiProperties" }
        (update.previous as VarInsnNode).`var` = 3
        val changed = ClassWriter(0).also(gui::accept).toByteArray()
        assertFalse(JeiVisibilityContract.eligible(true, installed) {
            if (it == JeiVisibilityContract.GUI) changed else bytes(it)
        }, "Both native calls must read the same properties slot")
    }

    @Test fun `removing the capture or area reset edge rejects an otherwise intact native group`() {
        for ((owner, call) in listOf("GuiInputController" to "clear", "GuiInputScene" to "resetInput")) {
            val name = "mezz/jei/gui/input/$owner"
            val node = JeiVisibilityContract.read(bytes(name))
            val edge = node.methods.filter { it.name == "screenChanged" || it.name.startsWith("lambda\$resetInput") }
                .flatMap { it.instructions.filterIsInstance<MethodInsnNode>() }.single { it.name == call }
            edge.name = "missing"
            val changed = ClassWriter(0).also(node::accept).toByteArray()
            assertFalse(JeiVisibilityContract.eligible(true, installed) { if (it == name) changed else bytes(it) }, owner)
        }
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

    @Test fun `complete callback group still requires matching early and runtime versions`() {
        val nodes = JeiVisibilityContract.TARGETS.mapIndexed { index, name ->
            when (name) {
                JeiVisibilityContract.GUI -> projectedGui()
                else -> {
                    val node = JeiVisibilityContract.read(bytes(name))
                    val mixin = JeiVisibilityContract.read(bytes("com/nullsora/latticeui_compat/mixin/${JeiVisibilityContract.MIXINS[index]}"))
                    val handler = mixin.methods.single { it.name.startsWith("latticeuiCompat\$") }
                    node.methods.add(handler)
                    val method = when (name) {
                        JeiVisibilityContract.INPUT -> JeiVisibilityContract.method(node, "onGuiChanged", "()V")
                        JeiVisibilityContract.EVENTS -> JeiVisibilityContract.method(node, "<init>", JeiVisibilityContract.CONSTRUCTOR)
                        else -> JeiVisibilityContract.method(node, "lambda\$new\$0", JeiVisibilityContract.GETTER)
                    }
                    val opcode = if (handler.access and Opcodes.ACC_STATIC != 0) Opcodes.INVOKESTATIC else Opcodes.INVOKESPECIAL
                    method.instructions.insertBefore(method.instructions.last, MethodInsnNode(opcode, name, handler.name, handler.desc, false))
                    node
                }
            }
        }
        // Isolate the process-lifetime failure latch. Only call-edge projections, not a Mixin runtime.
        val name = JeiVisibilityWeave::class.java.name
        val latch = isolated(setOf(name), listOf("mezz.jei.")).loadClass(name)
        val healthy = latch.getMethod("healthy")
        val confirm = latch.getMethod("confirm", String::class.java)
        val check = latch.getMethod("check", ClassNode::class.java)
        latch.getMethod("select", JeiVersion::class.java).invoke(null, selected)
        nodes.forEach { check.invoke(null, it) }
        assertEquals(false, healthy.invoke(null))
        assertEquals(true, confirm.invoke(null, installed))
        if (selected == JeiVersion.V484) {
            assertEquals(false, healthy.invoke(null), "The five shared targets alone cannot authorize .484")
            check.invoke(null, projectedRecipes())
        }
        assertEquals(true, healthy.invoke(null))
        val other = if (selected == JeiVersion.V456) "19.76.1.484" else "19.69.0.456"
        assertEquals(false, confirm.invoke(null, other))
        assertEquals(false, healthy.invoke(null))
        assertEquals(false, confirm.invoke(null, installed), "No retries after inconsistent metadata")
    }

    @Test fun `recipe restoration requires the saved slot and returned wrapper before navigation`() {
        val original = JeiVisibilityContract.read(bytes(JeiVisibilityContract.RECIPES))
        if (selected == JeiVersion.V456) {
            assertFalse(JeiVisibilityContract.validOriginal(original, JeiVersion.V484))
            assertTrue(JeiVisibilityContract.eligible(true, installed) { if (it == original.name) error("Unexpected .484 dependency") else bytes(it) })
            return
        }
        assertFalse(JeiVisibilityContract.validWoven(original, selected))
        val close = JeiVisibilityContract.method(original, "onClose", "()V")
        close.instructions.filterIsInstance<MethodInsnNode>().single { it.name == "run" }.name = "changed"
        val changed = ClassWriter(0).also(original::accept).toByteArray()
        assertFalse(JeiVisibilityContract.eligible(true, installed) { if (it == original.name) changed else bytes(it) })
        val recipes = projectedRecipes()
        assertTrue(JeiVisibilityContract.validWoven(recipes, selected))
        val woven = JeiVisibilityContract.method(recipes, "onClose", "()V")
        val write = woven.instructions.filterIsInstance<VarInsnNode>().last { it.opcode == Opcodes.ASTORE }
        write.`var` = 2
        assertFalse(JeiVisibilityContract.validWoven(recipes, selected))
        write.`var` = 1
        val handler = recipes.methods.single { it.name.endsWith("\$parentSelection") }
        val hook = handler.instructions.filterIsInstance<MethodInsnNode>().single { it.name == "parentSelection" }
        handler.instructions.insert(hook, InsnList().apply {
            add(InsnNode(Opcodes.POP))
            add(VarInsnNode(Opcodes.ALOAD, 1))
        })
        assertFalse(JeiVisibilityContract.validWoven(recipes, selected), "The handler must return the wrapped selection")
    }

    private fun projectedRecipes(): ClassNode {
        val node = JeiVisibilityContract.read(bytes(JeiVisibilityContract.RECIPES))
        val mixin = JeiVisibilityContract.read(bytes("com/nullsora/latticeui_compat/mixin/JeiRecipesGuiMixin"))
        val handler = mixin.methods.single { it.name.endsWith("\$parentSelection") }
        node.methods.add(handler)
        val close = JeiVisibilityContract.method(node, "onClose", "()V")
        close.instructions.insert(close.instructions.single { it.opcode == Opcodes.ASTORE }, InsnList().apply {
            add(VarInsnNode(Opcodes.ALOAD, 0))
            add(VarInsnNode(Opcodes.ALOAD, 1))
            add(MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, handler.name, handler.desc, false))
            add(VarInsnNode(Opcodes.ASTORE, 1))
        })
        return node
    }

    @Test fun `post checker requires a real slot write before both native consumers`() {
        val gui = projectedGui()
        val frame = JeiVisibilityContract.method(gui, "updateOverlayProperties", JeiVisibilityContract.FRAME)
        assertTrue(JeiVisibilityContract.validWoven(gui, selected))
        frame.instructions.remove(frame.instructions.filterIsInstance<VarInsnNode>().single { it.opcode == Opcodes.ASTORE && it.`var` == 2 })
        assertFalse(JeiVisibilityContract.validWoven(gui, selected), "A present handler without the slot write cannot authorize hiding")
    }

    private fun projectedGui(): ClassNode {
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
        return gui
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
