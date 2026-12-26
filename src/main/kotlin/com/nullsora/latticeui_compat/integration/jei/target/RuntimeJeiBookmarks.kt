package com.nullsora.latticeui_compat.integration.jei.target

import com.mojang.blaze3d.platform.InputConstants
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.Connection
import java.lang.ref.WeakReference

/** SDK/client environment edge; implementations must not retain a player or level. */
internal interface BookmarkClientEnvironment {
    fun isClientThread(): Boolean
    fun version(): String
    fun observe(): BookmarkClientContext
    fun connected(transport: Any): Boolean
}

internal data class BookmarkClientContext(
    val connection: Any?,
    val transport: Any?,
    val level: Any?,
    val playerReady: Boolean,
    val language: String,
)

private object MinecraftBookmarkEnvironment : BookmarkClientEnvironment {
    override fun isClientThread(): Boolean = Minecraft.getInstance().isSameThread
    override fun version(): String = installedJeiVersion()
    override fun observe(): BookmarkClientContext {
        val client = Minecraft.getInstance()
        return BookmarkClientContext(client.connection, client.connection?.getConnection(), client.level, client.player != null, client.options.languageCode)
    }
    override fun connected(transport: Any): Boolean = (transport as? Connection)?.isConnected == true
}

/** Client runtime ownership, independent of query readiness. Never registered as a common type. */
internal class JeiBookmarkRuntime(private val environment: BookmarkClientEnvironment) : JeiBookmarks {
    private class Pending(val runtime: IJeiRuntime, val transport: Any?, val level: WeakReference<Any>?)
    private class Binding(val runtime: IJeiRuntime, val adapter: JeiBookmarks456, val connection: Any, val transport: Any, val language: String)
    private var identity: WeakReference<IJeiRuntime>? = null
    private var pending: Pending? = null
    private var binding: Binding? = null
    private var generation = 0L
    private var cached: BookmarkState = BookmarkState.Waiting("Waiting for JEI bookmark runtime")

    fun onRuntimeAvailable(runtime: IJeiRuntime): Unit = protect({ Unit }) {
        if (identity?.get() === runtime) return
        runtimeStopped()
        identity = WeakReference(runtime)
        if (!environment.isClientThread()) {
            disable("JEI bookmark callback requires the client thread")
            return
        }
        val installed = environment.version()
        if (JeiVersion.select(installed) == null) {
            disable("Unsupported JEI bookmark version: $installed")
            return
        }
        System.getLogger("LatticeUI Compat JEI bookmarks").log(System.Logger.Level.INFO,
            "Selected native bookmark adapter for JEI $installed; awaiting runtime checks")
        val context = environment.observe()
        if ((context.transport == null && context.level == null) ||
            (context.transport != null && !environment.connected(context.transport))) {
            runtimeStopped()
            return
        }
        pending = Pending(runtime, context.transport, context.level?.let { WeakReference(it) })
        current()
        Unit
    }

    fun runtimeStopped() {
        binding?.adapter?.close()
        binding = null
        pending = null
        identity = null
        generation++
        cached = BookmarkState.Waiting("Waiting for JEI bookmark runtime")
    }
    fun resourcesReloaded(): Unit = protect({ Unit }) {
        if (!checkThread()) return
        val active = binding ?: return
        val context = environment.observe()
        if (binding !== active) return
        if (!environment.connected(active.transport) || context.connection !== active.connection || context.transport !== active.transport ||
            context.level == null || !context.playerReady) {
            runtimeStopped()
            return
        }
        active.adapter.close()
        binding = null
        generation++
        cached = BookmarkState.Waiting("Rebinding JEI bookmarks after resource/language reload")
        pending = Pending(active.runtime, active.transport, null)
        current()
        Unit
    }

    private fun current(): JeiBookmarks456? {
        if (!checkThread()) return null
        if (binding == null && pending == null) return null
        val context = environment.observe()
        val active = binding
        if (active != null) {
            if (!environment.connected(active.transport) || context.connection !== active.connection || context.transport !== active.transport || context.level == null || !context.playerReady) {
                runtimeStopped()
                return null
            }
            if (context.language != active.language) {
                resourcesReloaded()
                return binding?.adapter
            }
            return active.adapter
        }
        val staged = pending ?: return null
        val originLevel = staged.level?.get()
        val lost = if (staged.transport != null) {
            !environment.connected(staged.transport) || (context.transport != null && context.transport !== staged.transport)
        } else originLevel == null || context.level !== originLevel
        if (lost) {
            runtimeStopped()
            return null
        }
        if (context.connection == null || context.transport == null || context.level == null || !context.playerReady) {
            cached = BookmarkState.Waiting("Waiting for JEI bookmark client player, level and connection")
            return null
        }
        pending = null
        val adapter = JeiBookmarks456(staged.runtime, generation)
        binding = Binding(staged.runtime, adapter, context.connection, context.transport, context.language)
        return adapter
    }

    private fun checkThread(): Boolean {
        if (environment.isClientThread()) return true
        disable("JEI bookmarks require the client thread")
        return false
    }

    private fun disable(detail: String) {
        binding?.adapter?.close()
        binding = null
        pending = null
        cached = BookmarkState.Unavailable(detail)
        System.getLogger("LatticeUI Compat JEI bookmarks").log(System.Logger.Level.WARNING, "JEI bookmarks disabled: $detail")
    }

    private inline fun <T> protect(fallback: () -> T, action: () -> T): T = try {
        action()
    } catch (error: Throwable) {
        if (error is VirtualMachineError || error is ThreadDeath) throw error
        disable("${error.javaClass.simpleName}: ${error.message ?: "no detail"}".take(500))
        fallback()
    }

    private fun <T> callEntry(action: (JeiBookmarks456) -> EntryCallResult<T>): EntryCallResult<T> = protect(
        { EntryCallResult.Failed((cached as? BookmarkState.Unavailable)?.detail ?: "Bookmark operation failed") },
    ) {
        val active = current() ?: return@protect EntryCallResult.Stale
        val result = action(active)
        if (current() !== active) EntryCallResult.Stale else result
    }

    override fun state(): BookmarkState = when (val result = read()) {
        is BookmarkRead.Ready -> BookmarkState.Ready(result.snapshot.stamp)
        is BookmarkRead.Unavailable -> result.state
    }
    override fun read(): BookmarkRead = protect({ BookmarkRead.Unavailable(cached) }) {
        val active = current() ?: return@protect BookmarkRead.Unavailable(cached)
        val result = active.read()
        if (current() !== active) return@protect BookmarkRead.Unavailable(cached)
        if (result is BookmarkRead.Unavailable) {
            when (val state = result.state) {
                is BookmarkState.Waiting -> cached = state
                else -> disable((state as? BookmarkState.Unavailable)?.detail ?: "Native bookmark data unavailable")
            }
        }
        result
    }
    override fun isCurrent(snapshot: BookmarkSnapshot): Boolean = protect({ false }) {
        val active = current() ?: return@protect false
        active.isCurrent(snapshot) && current() === active
    }
    override fun dimensions(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<IngredientDimensions> = callEntry { it.dimensions(snapshot, entry) }
    override fun render(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit> = callEntry { it.render(snapshot, entry, gui, x, y) }
    override fun tooltip(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit> = callEntry { it.tooltip(snapshot, entry, gui, screenX, screenY) }
    override fun actionForKey(key: InputConstants.Key): EntryCallResult<BookmarkAction?> = callEntry { it.actionForKey(key) }
    override fun remove(snapshot: BookmarkSnapshot, entry: BookmarkEntry): EntryCallResult<Boolean> = callEntry { it.remove(snapshot, entry) }
    override fun open(snapshot: BookmarkSnapshot, entry: BookmarkEntry, action: NativeQueryAction): EntryCallResult<Unit> = callEntry { it.open(snapshot, entry, action) }
    override fun move(snapshot: BookmarkSnapshot, source: BookmarkEntry, anchor: BookmarkEntry, position: BookmarkMovePosition): EntryCallResult<Unit> = callEntry { it.move(snapshot, source, anchor, position) }
    override fun close() = runtimeStopped()
}

/** No environment/runtime reads at initialization. JEI's client plugin owns the callbacks. */
object RuntimeJeiBookmarks : JeiBookmarks {
    private val delegate = JeiBookmarkRuntime(MinecraftBookmarkEnvironment)
    fun onRuntimeAvailable(runtime: IJeiRuntime) = delegate.onRuntimeAvailable(runtime)
    fun runtimeStopped() = delegate.runtimeStopped()
    fun resourcesReloaded() = delegate.resourcesReloaded()
    override fun state(): BookmarkState = delegate.state()
    override fun read(): BookmarkRead = delegate.read()
    override fun isCurrent(snapshot: BookmarkSnapshot): Boolean = delegate.isCurrent(snapshot)
    override fun dimensions(snapshot: BookmarkSnapshot, entry: BookmarkEntry) = delegate.dimensions(snapshot, entry)
    override fun render(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, x: Int, y: Int) = delegate.render(snapshot, entry, gui, x, y)
    override fun tooltip(snapshot: BookmarkSnapshot, entry: BookmarkEntry, gui: GuiGraphics, screenX: Int, screenY: Int) = delegate.tooltip(snapshot, entry, gui, screenX, screenY)
    override fun actionForKey(key: InputConstants.Key) = delegate.actionForKey(key)
    override fun remove(snapshot: BookmarkSnapshot, entry: BookmarkEntry) = delegate.remove(snapshot, entry)
    override fun open(snapshot: BookmarkSnapshot, entry: BookmarkEntry, action: NativeQueryAction) = delegate.open(snapshot, entry, action)
    override fun move(snapshot: BookmarkSnapshot, source: BookmarkEntry, anchor: BookmarkEntry, position: BookmarkMovePosition) = delegate.move(snapshot, source, anchor, position)
    override fun close() = delegate.close()
}
