package com.nullsora.latticeui_compat.integration.jei.target

import com.mojang.blaze3d.platform.InputConstants
import mezz.jei.api.gui.builder.ITooltipBuilder
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.Connection
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.TooltipFlag
import org.slf4j.LoggerFactory
import java.lang.ref.WeakReference
import java.lang.reflect.InaccessibleObjectException

data class QueryStamp(val runtimeGeneration: Long, val dataRevision: Long)

enum class QueryFailureCode {
    UNSUPPORTED_VERSION, UNKNOWN_RUNTIME, UNKNOWN_BACKEND, ACCESS_UNAVAILABLE,
    LINKAGE_FAILED, PROBE_MISMATCH, QUERY_FAILED, WRONG_THREAD,
}

enum class QueryClientRequirement { PLAYER, LEVEL, PACKET_LISTENER }

data class QueryBridgeFailure(val code: QueryFailureCode, val detail: String) {
    val recovery: String get() = when (code) {
        QueryFailureCode.UNSUPPORTED_VERSION -> "Use an exact candidate (${JeiVersion.entries.joinToString { it.version }}) and restart; these are not certified versions."
        QueryFailureCode.UNKNOWN_RUNTIME, QueryFailureCode.UNKNOWN_BACKEND -> "Requires the native candidate runtime/backend, then a new binding (rejoin/restart)."
        QueryFailureCode.ACCESS_UNAVAILABLE -> "Requires legal reflection access in the actual loader environment and a new binding; no module-access bypass is attempted."
        else -> "Requires a new JEI runtime binding (rejoin/restart); the native sidebar is not disabled."
    }
}

sealed interface QueryBridgeState {
    /** Explicitly unavailable/disconnected, or a callback with no level/transport to own it. */
    data object NoRuntime : QueryBridgeState
    /**
     * One runtime is staged on the same live transport, or (before a player/listener exists)
     * the same weakly held client level. No adapter/reflection probe has run. state()/advanceTick()
     * observe readiness. Losing that anchor or receiving unavailable discards it; it never moves
     * to another login. This is normal waiting, not a failed bridge or retry request.
     */
    data class WaitingForClient(val runtimeGeneration: Long, val missing: Set<QueryClientRequirement>) : QueryBridgeState
    /** The single synchronous binding probe is in progress; polling does not start another. */
    data class Probing(val runtimeGeneration: Long) : QueryBridgeState
    /** A probe for this actual binding passed, not a release/version compatibility certificate. */
    data class Ready(val stamp: QueryStamp, val probe: NativeQueryComparison) : QueryBridgeState
    /** Terminal for this callback identity; state/tick polling never retries a real failure. */
    data class Disabled(val failure: QueryBridgeFailure) : QueryBridgeState
}

sealed interface QueryResult {
    class Ready internal constructor(
        val stamp: QueryStamp,
        val entries: List<ITypedIngredient<*>>,
    ) : QueryResult {
        /** Empty materialized snapshot for a supplied query port; not a native probe certificate. */
        constructor(stamp: QueryStamp) : this(stamp, emptyList())

        val runtimeGeneration: Long get() = stamp.runtimeGeneration
        val dataRevision: Long get() = stamp.dataRevision

        companion object {
            /**
             * Data-only snapshot for a supplied typed query port, not proof of a native binding.
             * Consumers still validate through the owning port. No reflection/runtime is touched.
             */
            @JvmStatic
            fun fromMaterialized(stamp: QueryStamp, entries: List<ITypedIngredient<*>>): Ready =
                Ready(stamp, java.util.Collections.unmodifiableList(ArrayList(entries)))
        }
    }
    data class Unavailable(val state: QueryBridgeState) : QueryResult
    data class Rejected(val detail: String) : QueryResult
}

/** Contains no engine/runtime/renderer references. No automatic UI isolation claim is made. */
data class NativeQueryComparison(
    val rawNativeText: String,
    val entryCount: Int,
    val storageShapes: List<String>,
    val elapsedNanos: Long? = null,
)

data class QueryMetrics(
    val tickInvalidations: Long,
    val materializations: Long,
    val cacheHits: Long,
    val materializationNanos: Long?,
)

data class IngredientDimensions(val width: Int, val height: Int)
enum class NativeQueryAction { RECIPES, USES }

sealed interface EntryCallResult<out T> {
    data class Completed<T>(val value: T) : EntryCallResult<T>
    data object Stale : EntryCallResult<Nothing>
    /** Renderer/tooltip/action faults are local to the consumer, not proof of a broken index. */
    data class Failed(val detail: String) : EntryCallResult<Nothing>
}

/**
 * Client-only seam for the browser; never put this type in a common registration descriptor.
 * All calls (including state/stamp checks) are synchronous on the Minecraft client thread.
 * The browser's host tick dispatcher calls advanceTick before all instance queries, never
 * queries from render. All instances share that dispatch's tick token (including paused ticks).
 * Do not use Gui.guiTicks or level.gameTime: both can stop while client ticks/reloads continue.
 * The browser keeps
 * only its draft/committed raw query, page and focus, and revalidates snapshots before use.
 *
 * Cache policy is deliberately conservative: each active browser dispatch invalidates the
 * preceding tick's results. An inactive bridge has no autonomous ticker; the first resumed
 * dispatch must advance the shared token before querying or using a previous snapshot.
 * Same-tick identical raw queries share a bounded immutable list. Native dirty refresh is still
 * performed before each uncached query. This is not an optimized change-detection claim.
 * JEI config listeners refresh native dirty indexes/sort; ResourceReloadHandler rebuilds its
 * native filter for language/resources. We additionally sweep native visibility once per tick.
 * Metrics retain functional counters. Uncollected elapsed time is null, not zero. Optional
 * UI timing belongs to the core diagnostic scope, not an always-on target clock; readiness
 * comparisons and normal query/visibility/cache work remain independent of diagnostics.
 *
 * No listeners, scheduled closures, event subscribers, renderer cache or runtime getters escape
 * this object. Helpers resolve the current binding per call and never return a raw renderer.
 */
object JeiQueries {
    /** UTF-16 units; the browser's declared setting must use this bound, never truncate input. */
    const val MAX_QUERY_LENGTH = 1024
    private const val MAX_CACHED_QUERIES = 32
    private val logger = LoggerFactory.getLogger("LatticeUICompat/JeiQueries")
    private var bridgeState: QueryBridgeState = QueryBridgeState.NoRuntime
    private var runtimeGeneration = 0L
    private var dataRevision = 0L
    private var identity: WeakReference<IJeiRuntime>? = null
    private var pendingBinding: PendingBinding? = null
    private var binding: Binding? = null
    private var lastTick: Long? = null
    private var visibilityPrepared = false
    private var tickInvalidations = 0L
    private var materializations = 0L
    private var cacheHits = 0L
    private var loggedEntryFailure = false
    private val results = LinkedHashMap<String, QueryResult.Ready>()

    private class Binding(
        val runtime: IJeiRuntime,
        val adapter: JeiQueryAdapter456,
        val connection: Any,
        val transport: Connection,
        val version: JeiVersion,
    ) {
        var awaitingRefresh = false
    }

    /** At most one strong staged runtime; no strong level/player references or reflection handles. */
    private class PendingBinding(
        val runtime: IJeiRuntime,
        val version: JeiVersion,
        val transport: Connection?,
        val level: WeakReference<Any>?,
    )

    internal fun bind(runtime: IJeiRuntime, installed: () -> String = ::installedJeiVersion) {
        // Repeated callbacks for a failed identity must not retry/reflood logs every frame.
        if (identity?.get() === runtime) return
        release()
        val expectedGeneration = runtimeGeneration
        identity = WeakReference(runtime)
        try {
            val client = Minecraft.getInstance()
            if (!client.isSameThread) throw QueryBridgeException(QueryFailureCode.WRONG_THREAD, "JEI runtime callback was not on the client thread")
            val actual = installed()
            val version = JeiVersion.select(actual)
                ?: throw QueryBridgeException(QueryFailureCode.UNSUPPORTED_VERSION, "Unsupported JEI version: $actual")
            logger.info("Selected independent query adapter for JEI {}; awaiting runtime checks", actual)
            // Pinned JeiStarter.start checks level, but not player before Sending Runtime.
            // Normal NeoForge login initializes player before LoggingIn; this is not an API
            // guarantee for every restart/callback. Defer missing environment, not real faults.
            // getConnection itself returns null while player is null. Use the already-created
            // level as a weak lifecycle anchor in that case; do not depend on JEI's private-MC
            // access transformers for pendingConnection/ConnectScreen.connection.
            val transport = client.connection?.getConnection()
            val level = client.level
            if ((transport == null && level == null) || (transport != null && !transport.isConnected)) {
                // No source-supported lifecycle anchor: do not retain an unowned old runtime
                // until some unrelated login supplies a player/world.
                unbind()
                return
            }
            pendingBinding = PendingBinding(runtime, version, transport, level?.let { WeakReference<Any>(it) })
            resumePending(client)
        } catch (error: Throwable) {
            if (identity?.get() === runtime && runtimeGeneration == expectedGeneration) disable(error)
            else rethrowFatal(error)
        }
    }

    /** Cheap environment observation until ready; consumes the staged runtime BEFORE probing. */
    private fun resumePending(client: Minecraft) {
        val pending = pendingBinding ?: return
        val listener = client.connection
        val originTransport = pending.transport
        val originLevel = pending.level?.get()
        val anchorLost = if (originTransport != null) {
            !originTransport.isConnected || (listener != null && listener.getConnection() !== originTransport)
        } else {
            originLevel == null || client.level !== originLevel
        }
        if (anchorLost || (listener != null && !listener.getConnection().isConnected)) {
            unbind()
            return
        }
        val missing = buildSet {
            if (client.player == null) add(QueryClientRequirement.PLAYER)
            if (client.level == null) add(QueryClientRequirement.LEVEL)
            if (listener == null) add(QueryClientRequirement.PACKET_LISTENER)
        }
        if (missing.isNotEmpty()) {
            bridgeState = QueryBridgeState.WaitingForClient(runtimeGeneration, missing)
            return
        }

        val expectedGeneration = runtimeGeneration
        pendingBinding = null
        bridgeState = QueryBridgeState.Probing(expectedGeneration)
        try {
            val adapter = JeiQueryAdapter456(pending.runtime)
            val connection = checkNotNull(listener)
            val current = Binding(pending.runtime, adapter, connection, connection.getConnection(), pending.version)
            val probe = adapter.compareNative()
            // Synchronous native helpers may reenter plugin lifecycle callbacks.
            if (identity?.get() !== pending.runtime || runtimeGeneration != expectedGeneration || bridgeState !is QueryBridgeState.Probing) return
            if (!sameWorld(current)) {
                unbind()
                return
            }
            binding = current
            bridgeState = QueryBridgeState.Ready(stamp(), probe)
            logger.info("JEI independent query binding probe passed: candidate={}, entries={}, nanos={}; client behavior/reload/page-return validation still required", pending.version.version, probe.entryCount, probe.elapsedNanos ?: "not_collected")
        } catch (error: Throwable) {
            if (identity?.get() === pending.runtime && runtimeGeneration == expectedGeneration) disable(error)
            else rethrowFatal(error)
        }
    }

    internal fun unbind() {
        release()
        identity = null
        bridgeState = QueryBridgeState.NoRuntime
    }

    private fun release() {
        // Reset/unavailable/failure/new callback all release the one strong staged runtime.
        pendingBinding = null
        binding = null
        bridgeState = QueryBridgeState.NoRuntime
        results.clear()
        lastTick = null
        visibilityPrepared = false
        loggedEntryFailure = false
        runtimeGeneration++
        dataRevision++
    }

    /** May finish a never-yet-attempted staged probe once; never retries Disabled/Probing. */
    fun state(): QueryBridgeState {
        val client = requireClientThread()
        resumePending(client)
        currentBinding()
        return bridgeState
    }

    /**
     * Idempotent for a shared, monotonically increasing CLIENT tick token from the host/browser
     * dispatcher. Call even with unchanged queries, and use one token for all live instances.
     * No optional-JEI event subscriber is installed by this bridge.
     */
    fun advanceTick(clientTick: Long) {
        val client = requireClientThread()
        resumePending(client)
        if (currentBinding() == null) return
        if (lastTick == clientTick) return
        lastTick = clientTick
        tickInvalidations++
        invalidate()
    }

    /** Explicit same-tick consumer invalidation; does not retry a disabled binding. */
    fun invalidate() {
        requireClientThread()
        results.clear()
        visibilityPrepared = false
        dataRevision++
        val ready = bridgeState as? QueryBridgeState.Ready ?: return
        bridgeState = ready.copy(stamp = stamp())
    }

    /** The apply listener may run before JEI rebuilds the same filter's engine. */
    internal fun resourcesReloaded() {
        requireClientThread()
        val current = currentBinding() ?: return
        current.awaitingRefresh = current.version == JeiVersion.V484
        invalidate()
    }

    /** Only discard snapshots actually materialized in the gap. Never re-run a search here. */
    fun runtimeRefreshed() {
        if (binding?.awaitingRefresh != true) return
        requireClientThread()
        val current = currentBinding() ?: return
        current.awaitingRefresh = false
        if (results.isNotEmpty()) invalidate()
    }

    fun query(rawText: String): QueryResult {
        requireClientThread()
        if (rawText.length > MAX_QUERY_LENGTH) return QueryResult.Rejected("Query exceeds $MAX_QUERY_LENGTH UTF-16 units; no text was truncated")
        val current = currentBinding() ?: return QueryResult.Unavailable(bridgeState)
        if (lastTick == null) return QueryResult.Rejected("The browser dispatcher must call advanceTick(clientTick) before querying")
        results[rawText]?.let {
            cacheHits++
            return it
        }
        return try {
            if (!visibilityPrepared) {
                current.adapter.prepare(refreshVisibility = true)
                visibilityPrepared = true
            }
            val expectedStamp = stamp()
            val entries = current.adapter.query(rawText)
            materializations++
            if (currentBinding() !== current || stamp() != expectedStamp) return QueryResult.Unavailable(bridgeState)
            val result = QueryResult.Ready(expectedStamp, entries)
            // Do not evict an existing same-tick snapshot: it may still be displayed elsewhere.
            if (results.size < MAX_CACHED_QUERIES) results[rawText] = result
            result
        } catch (error: Throwable) {
            if (binding === current) disable(error) else rethrowFatal(error)
            QueryResult.Unavailable(bridgeState)
        }
    }

    /** Call before drawing/hover/tooltip/input; false means discard the old typed list. */
    fun isCurrent(result: QueryResult.Ready): Boolean {
        requireClientThread()
        return currentBinding() != null && result.stamp == stamp()
    }

    fun metrics(): QueryMetrics {
        requireClientThread()
        return QueryMetrics(tickInvalidations, materializations, cacheHits, null)
    }

    /** Developer/user-triggered comparison, NOT a per-frame probe or UI-state isolation test. */
    fun compareNativeQuery(): EntryCallResult<NativeQueryComparison> {
        requireClientThread()
        val current = currentBinding() ?: return EntryCallResult.Stale
        return try {
            invalidate()
            val comparison = current.adapter.compareNative()
            if (currentBinding() !== current) return EntryCallResult.Stale
            val ready = bridgeState as? QueryBridgeState.Ready ?: return EntryCallResult.Stale
            bridgeState = ready.copy(probe = comparison)
            EntryCallResult.Completed(comparison)
        } catch (error: Throwable) {
            if (binding === current) disable(error) else rethrowFatal(error)
            EntryCallResult.Failed(failureDetail(error))
        }
    }

    fun dimensions(result: QueryResult.Ready, index: Int): EntryCallResult<IngredientDimensions> = entryCall(result, index) { current, ingredient ->
        dimensions(current.runtime, ingredient)
    }

    fun render(result: QueryResult.Ready, index: Int, graphics: GuiGraphics, x: Int, y: Int): EntryCallResult<Unit> = entryCall(result, index) { current, ingredient ->
        render(current.runtime, ingredient, graphics, x, y)
    }

    /** Use only for the current frame's tooltip; do not retain a renderer's custom Font. */
    fun tooltipFont(result: QueryResult.Ready, index: Int): EntryCallResult<Font> = entryCall(result, index) { current, ingredient ->
        tooltipFont(current.runtime, ingredient)
    }

    /** Rich tooltip renderer stays inside this call; the host owns same-frame tooltip scheduling. */
    fun tooltip(
        result: QueryResult.Ready, index: Int, builder: ITooltipBuilder,
        context: Item.TooltipContext, player: Player?, flag: TooltipFlag,
    ): EntryCallResult<Unit> = entryCall(result, index) { current, ingredient ->
        tooltip(current.runtime, ingredient, builder, context, player, flag)
    }

    /** Use original keyboard/scancode or mouse key; never hard-code R/U or bypass text focus. */
    fun actionForKey(key: InputConstants.Key): EntryCallResult<NativeQueryAction?> {
        requireClientThread()
        val current = currentBinding() ?: return EntryCallResult.Stale
        return try {
            val action = when {
                current.runtime.keyMappings.showRecipe.isActiveAndMatches(key) -> NativeQueryAction.RECIPES
                current.runtime.keyMappings.showUses.isActiveAndMatches(key) -> NativeQueryAction.USES
                else -> null
            }
            if (currentBinding() !== current) EntryCallResult.Stale else EntryCallResult.Completed(action)
        } catch (error: Throwable) {
            entryFailure(error)
        }
    }

    /** Bookmark matching is independent of enumeration and is never a page-open action. */
    fun bookmarkActionForKey(key: InputConstants.Key): EntryCallResult<Boolean> {
        requireClientThread()
        val current = currentBinding() ?: return EntryCallResult.Stale
        return try {
            val matches = JeiTypedEntries.bookmarkActionForKey(current.runtime, key)
            if (currentBinding() !== current) EntryCallResult.Stale else EntryCallResult.Completed(matches)
        } catch (error: Throwable) {
            entryFailure(error)
        }
    }

    /** Uses only the public manager; enumeration bridge failure is not a page-open action. */
    fun toggleBookmark(result: QueryResult.Ready, index: Int): EntryCallResult<Boolean> = entryCall(result, index) { current, ingredient ->
        JeiTypedEntries.toggleBookmark(current.runtime, ingredient)
    }

    /**
     * Invoke only on real user input; the caller owns any host/page-return qualification.
     * Completed means the public Focus/show call returned, NOT that a page opened or its parent
     * remains authorized. Screen/Menu lifecycle and safe return are the host's separate gate.
     */
    fun show(result: QueryResult.Ready, index: Int, action: NativeQueryAction): EntryCallResult<Unit> = entryCall(result, index) { current, ingredient ->
        show(current.runtime, ingredient, action)
    }

    /** Native rich tooltip, built and drawn in this same guarded call, never retained. */
    fun drawTooltip(result: QueryResult.Ready, index: Int, graphics: GuiGraphics, screenX: Int, screenY: Int): EntryCallResult<Unit> = entryCall(result, index) { current, ingredient ->
        drawTooltip(current.runtime, ingredient, graphics, screenX, screenY) { currentBinding() === current && result.stamp == stamp() }
    }

    private fun <T> drawTooltip(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, graphics: GuiGraphics, x: Int, y: Int, isCurrent: () -> Boolean) {
        JeiTypedEntries.drawTooltip(runtime, ingredient, graphics, x, y, isCurrent)
    }

    private fun <T> entryCall(result: QueryResult.Ready, index: Int, action: (Binding, ITypedIngredient<*>) -> T): EntryCallResult<T> {
        if (!isCurrent(result)) return EntryCallResult.Stale
        val ingredient = result.entries.getOrNull(index) ?: return EntryCallResult.Stale
        val current = currentBinding() ?: return EntryCallResult.Stale
        return try {
            val value = action(current, ingredient)
            if (currentBinding() !== current || result.stamp != stamp()) EntryCallResult.Stale else EntryCallResult.Completed(value)
        } catch (error: Throwable) {
            entryFailure(error)
        }
    }

    private fun entryFailure(error: Throwable): EntryCallResult.Failed {
        rethrowFatal(error)
        if (!loggedEntryFailure) {
            loggedEntryFailure = true
            logger.warn("JEI browser entry helper failed; consumer must cancel hover/capture and disable the affected entry/instance: {}", failureDetail(error))
        }
        return EntryCallResult.Failed(failureDetail(error))
    }

    // Generic capture retains fluids/custom types without casting ingredients to ItemStack/Any.
    private fun <T> dimensions(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>): IngredientDimensions {
        return JeiTypedEntries.dimensions(runtime, ingredient)
    }

    private fun <T> render(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, graphics: GuiGraphics, x: Int, y: Int) {
        JeiTypedEntries.render(runtime, ingredient, graphics, x, y)
    }

    private fun <T> tooltipFont(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>): Font =
        runtime.ingredientManager.getIngredientRenderer(ingredient.type).getFontRenderer(Minecraft.getInstance(), ingredient.ingredient)

    private fun <T> tooltip(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, builder: ITooltipBuilder, context: Item.TooltipContext, player: Player?, flag: TooltipFlag) {
        JeiTypedEntries.tooltip(runtime, ingredient, builder, context, player, flag)
    }

    private fun <T> show(runtime: IJeiRuntime, ingredient: ITypedIngredient<T>, action: NativeQueryAction) {
        JeiTypedEntries.show(runtime, ingredient, action)
    }

    private fun stamp() = QueryStamp(runtimeGeneration, dataRevision)

    private fun currentBinding(): Binding? {
        val current = binding ?: return null
        if (!sameWorld(current)) {
            unbind()
            return null
        }
        return current
    }

    private fun sameWorld(current: Binding): Boolean {
        val client = Minecraft.getInstance()
        // A dimension/respawn may keep the same JEI runtime and connection. Do not retain a
        // dead LocalPlayer/ClientLevel or require a callback that JEI does not send for that case.
        return current.transport.isConnected && client.level != null && client.player != null && client.connection === current.connection
    }

    private fun requireClientThread(): Minecraft = Minecraft.getInstance().also {
        check(it.isSameThread) { "JEI query bridge requires the Minecraft client thread" }
    }

    private fun disable(error: Throwable) {
        rethrowFatal(error)
        val code = when (error) {
            is QueryBridgeException -> error.code
            is InaccessibleObjectException, is IllegalAccessException, is SecurityException -> QueryFailureCode.ACCESS_UNAVAILABLE
            is ReflectiveOperationException, is LinkageError -> QueryFailureCode.LINKAGE_FAILED
            else -> QueryFailureCode.QUERY_FAILED
        }
        val failure = QueryBridgeFailure(code, failureDetail(error))
        // Keep only the weak identity to suppress retries; discard every runtime/method/list.
        release()
        bridgeState = QueryBridgeState.Disabled(failure)
        logger.warn("JEI independent queries disabled for this runtime binding: {}: {}. {}", code, failure.detail, failure.recovery)
    }

    private fun failureDetail(error: Throwable): String = "${error.javaClass.simpleName}: ${error.message ?: "no detail"}".take(500)

    private fun rethrowFatal(error: Throwable) {
        if (error is VirtualMachineError || error is ThreadDeath) throw error
    }
}
