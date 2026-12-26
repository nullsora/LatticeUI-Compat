package com.nullsora.latticeui_compat.integration.jei.target

import com.nullsora.latticeui_compat.client.CompatClientIntegrations
import com.nullsora.latticeui_compat.integration.jei.binding.LatticeUIJeiPlugin
import mezz.jei.api.IModPlugin
import net.minecraft.SharedConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.Connection
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.Bootstrap
import net.neoforged.fml.loading.LoadingModList
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import sun.misc.Unsafe

class JeiQueryRuntimeTest {
    @Test fun `apply retires results immediately and a late native rebuild cannot leave intervening queries cached`() = withClient {
        val native = JeiNativeQueryTest()
        val version = IModPlugin::class.java.`package`.implementationVersion
        JeiQueries.bind(native.runtime()) { version }
        JeiQueries.advanceTick(10)
        val result = assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("iron"))
        CompatClientIntegrations.jeiResourcesReloaded()
        assertFalse(JeiQueries.isCurrent(result), "No further browser tick is needed to retire the old snapshot")
        val plugin: IModPlugin = LatticeUIJeiPlugin()
        if (version == "19.76.1.484") {
            val interim = assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("iron"))
            assertEquals(1, interim.entries.size)
            native.translate()
            val refreshed = IModPlugin::class.java.getMethod("onRuntimeRefreshed")
            val metrics = JeiQueries.metrics()
            refreshed.invoke(plugin)
            assertFalse(JeiQueries.isCurrent(interim))
            assertEquals(metrics.materializations, JeiQueries.metrics().materializations)
            val fresh = assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("iron"))
            assertTrue(fresh.entries.isEmpty())
            refreshed.invoke(plugin)
            assertTrue(JeiQueries.isCurrent(fresh), "A repeated completion cannot retire a fresh query")
        } else {
            assertThrows(NoSuchMethodException::class.java) { IModPlugin::class.java.getMethod("onRuntimeRefreshed") }
            native.translate()
            JeiQueries.advanceTick(11)
        }
        assertEquals(1, assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("fer")).entries.size)
        plugin.onRuntimeUnavailable()
        assertSame(QueryBridgeState.NoRuntime, JeiQueries.state())
    }

    @Test fun `only installed candidate binds and polling never retries a failed identity`() = withClient {
        val native = JeiNativeQueryTest()
        val runtime = native.runtime()
        JeiQueries.bind(runtime) { "19.76.1.483" }
        val rejected = assertInstanceOf(QueryBridgeState.Disabled::class.java, JeiQueries.state())
        assertEquals(QueryFailureCode.UNSUPPORTED_VERSION, rejected.failure.code)
        JeiQueries.bind(runtime) { error("Do not retry this runtime") }
        assertSame(rejected, JeiQueries.state())
        JeiQueries.unbind()
        JeiQueries.bind(runtime) { IModPlugin::class.java.`package`.implementationVersion }
        assertInstanceOf(QueryBridgeState.Ready::class.java, JeiQueries.state())
        JeiQueries.advanceTick(10)
        val result = assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("iron"))
        assertSame(result, JeiQueries.query("iron"))
        assertEquals(1, result.entries.size)
        native.translate()
        JeiQueries.advanceTick(11)
        assertFalse(JeiQueries.isCurrent(result))
        assertTrue(assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("iron")).entries.isEmpty())
        val translated = assertInstanceOf(QueryResult.Ready::class.java, JeiQueries.query("fer"))
        assertSame(result.entries.single(), translated.entries.single())
        JeiQueries.bind(JeiBookmarksNativeFixture.recipeThenMaterial()) { IModPlugin::class.java.`package`.implementationVersion }
        assertFalse(JeiQueries.isCurrent(translated))
        assertInstanceOf(QueryBridgeState.Disabled::class.java, JeiQueries.state())
    }

    /** Client identity and live transport only. No window, network connection, or loader is started. */
    private fun withClient(test: () -> Unit) {
        if (LoadingModList.get() == null) LoadingModList.of(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as Unsafe
        fun <T> allocate(type: Class<T>) = type.cast(unsafe.allocateInstance(type))
        fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        val listener = allocate(ClientPacketListener::class.java)
        field(ClientCommonPacketListenerImpl::class.java, "connection").set(listener, object : Connection(PacketFlow.CLIENTBOUND) {
            override fun isConnected() = true
        })
        val client = allocate(Minecraft::class.java)
        field(Minecraft::class.java, "gameThread").set(client, Thread.currentThread())
        client.level = allocate(ClientLevel::class.java)
        client.player = allocate(LocalPlayer::class.java)
        field(LocalPlayer::class.java, "connection").set(client.player, listener)
        val instance = field(Minecraft::class.java, "instance")
        val previous = instance.get(null)
        try {
            instance.set(null, client)
            test()
        } finally {
            JeiQueries.unbind()
            instance.set(null, previous)
        }
    }
}
