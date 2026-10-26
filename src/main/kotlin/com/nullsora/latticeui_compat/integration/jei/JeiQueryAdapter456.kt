package com.nullsora.latticeui_compat.integration.jei

import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.runtime.IIngredientManager
import mezz.jei.api.runtime.IJeiRuntime
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.stream.Stream

/**
 * Candidate adapter, not a compatibility certification.
 * Static input: JEI c35dd12f6cb9b89ed803c621c879d382c67bca80 and the .456 NeoForge jar
 * (sha256 fa5c05991b793149db702898b2e44b39b9b32db182de6aa7ff5bae66d7e149c6).
 * IngredientFilter#getElements supplies the normalization/dirty order. Nothing sets its text,
 * replaces its filter or writes ingredientListCached with an independent query's results.
 * All access is ordinary reflection: a closed module fails the actual binding probe.
 */
internal class JeiQueryAdapter456(private val runtime: IJeiRuntime) {
    private val wrapper = runtime.ingredientFilter

    init {
        if (runtime.javaClass.name != "mezz.jei.library.runtime.JeiRuntime" ||
            wrapper.javaClass.name != "mezz.jei.gui.ingredients.IngredientFilterApi") {
            fail(QueryFailureCode.UNKNOWN_RUNTIME, "Unknown runtime/filter wrapper: ${runtime.javaClass.name}/${wrapper.javaClass.name}")
        }
    }

    private val loader = runtime.javaClass.classLoader
    private fun type(name: String): Class<*> = Class.forName(name, false, loader)

    private val runtimeType = type("mezz.jei.library.runtime.JeiRuntime")
    private val wrapperType = type("mezz.jei.gui.ingredients.IngredientFilterApi")
    private val filterType = type("mezz.jei.gui.ingredients.IngredientFilter")
    private val engineType = type("mezz.jei.gui.search.ElementSearch")
    private val parserType = type("mezz.jei.gui.search.ElementPrefixParser")
    private val searchableType = type("mezz.jei.common.search.PrefixedSearchable")
    private val limitedStorageType = type("mezz.jei.common.search.LimitedStringStorage")
    private val luceneStorageType = type("mezz.jei.common.search.LuceneSearchStorage")
    private val storageType = type("mezz.jei.api.search.ISearchStorage")

    private val unwrap = field(wrapperType, "ingredientFilter", filterType)
    private val wrapperText = field(wrapperType, "filterTextSource", type("mezz.jei.gui.filter.IFilterTextSource"))
    private val filterText = field(filterType, "filterTextSource", wrapperText.type)
    private val filterManager = field(filterType, "ingredientManager", IIngredientManager::class.java)
    private val engine = field(filterType, "elementSearch", type("mezz.jei.gui.search.IElementSearch"))
    private val parser = field(filterType, "elementPrefixParser", parserType)
    private val searchables = field(engineType, "prefixedSearchables", Map::class.java)
    private val storage = field(searchableType, "searchStorage", storageType)
    private val backingStorage = field(limitedStorageType, "backingStorage", storageType)
    private val updateDirty = method(filterType, "updateDirtyState", Void.TYPE)
    private val updateHidden = method(filterType, "updateHidden", Void.TYPE)
    private val getElements = method(filterType, "getElements", List::class.java)
    private val getTyped = method(type("mezz.jei.gui.overlay.elements.IElement"), "getTypedIngredient", ITypedIngredient::class.java)
    private val uncached = method(filterType, "getIngredientListUncached", Stream::class.java, String::class.java)
    private val normalize = method(type("mezz.jei.common.util.Translator"), "toLowercaseWithLocale", String::class.java, String::class.java)

    private val filter: Any

    init {
        exact(runtime, runtimeType, QueryFailureCode.UNKNOWN_RUNTIME)
        exact(wrapper, wrapperType, QueryFailureCode.UNKNOWN_RUNTIME)
        exact(runtime.ingredientManager, type("mezz.jei.library.ingredients.IngredientManager"), QueryFailureCode.UNKNOWN_RUNTIME)
        filter = unwrap.get(wrapper) ?: fail(QueryFailureCode.UNKNOWN_RUNTIME, "Missing IngredientFilter backend")
        exact(filter, filterType, QueryFailureCode.UNKNOWN_RUNTIME)
        if (wrapperText.get(wrapper) !== filterText.get(filter) || filterManager.get(filter) !== runtime.ingredientManager) {
            fail(QueryFailureCode.UNKNOWN_RUNTIME, "Filter wrapper does not share the runtime's text source/ingredient manager")
        }
        if (!Modifier.isStatic(normalize.modifiers)) {
            fail(QueryFailureCode.LINKAGE_FAILED, "Translator.toLowercaseWithLocale is not static")
        }
    }

    /** Refreshes native dirty metadata, not an independent or copied index. */
    fun prepare(refreshVisibility: Boolean) {
        if (runtime.ingredientFilter !== wrapper || unwrap.get(wrapper) !== filter) {
            fail(QueryFailureCode.UNKNOWN_RUNTIME, "Runtime filter was replaced; a new runtime binding is required")
        }
        // Reject a replacement backend before invoking any of its refresh/visibility methods.
        checkBackend()
        // .456 native removal goes via IngredientBlacklistInternal -> IngredientVisibility, not
        // IngredientFilter.onIngredientsRemoved (which is empty). This conservative native sweep
        // also picks up tag/type visibility after reload without trusting a universal listener.
        if (refreshVisibility) call(updateHidden, filter)
        call(updateDirty, filter)
        checkBackend()
    }

    private fun checkBackend(): List<String> {
        val currentEngine = engine.get(filter) ?: fail(QueryFailureCode.UNKNOWN_BACKEND, "Missing element search")
        exact(currentEngine, engineType, QueryFailureCode.UNKNOWN_BACKEND)
        exact(parser.get(filter), parserType, QueryFailureCode.UNKNOWN_BACKEND)
        val entries = searchables.get(currentEngine) as? Map<*, *>
            ?: fail(QueryFailureCode.UNKNOWN_BACKEND, "Missing prefix search storage map")
        // The pinned ElementSearchIndex has seven indexes, including disabled search modes.
        if (entries.size != 7) fail(QueryFailureCode.UNKNOWN_BACKEND, "Expected seven native prefix indexes, got ${entries.size}")
        return entries.values.map { searchable ->
            exact(searchable, searchableType, QueryFailureCode.UNKNOWN_BACKEND)
            val currentStorage = storage.get(searchable)
            when (currentStorage?.javaClass) {
                luceneStorageType -> luceneStorageType.name
                limitedStorageType -> {
                    exact(backingStorage.get(currentStorage), luceneStorageType, QueryFailureCode.UNKNOWN_BACKEND)
                    "${limitedStorageType.name}(${luceneStorageType.name})"
                }
                else -> fail(QueryFailureCode.UNKNOWN_BACKEND, "Unsupported prefix storage: ${currentStorage?.javaClass?.name}")
            }
        }.distinct().sorted()
    }

    fun query(rawText: String): List<ITypedIngredient<*>> {
        // Match getElements: dirty update BEFORE locale normalization, with no trim/ROOT fallback.
        prepare(refreshVisibility = false)
        val normalized = call(normalize, null, rawText) as String
        val stream = call(uncached, filter, normalized) as? Stream<*>
            ?: fail(QueryFailureCode.QUERY_FAILED, "Native query did not return a Stream")
        // Native empty-query streams may be parallel. Do not let our terminal operation defer
        // helper/comparator reads to another tick or hand a lazy stream to the browser.
        return stream.use { current ->
            current.sequential().map { value ->
                value as? ITypedIngredient<*>
                    ?: fail(QueryFailureCode.QUERY_FAILED, "Native query returned an untyped ingredient")
            }.toList()
        }
    }

    /** Real current-query comparison. The user, not this bridge, controls the native text. */
    fun compareNative(): NativeQueryComparison {
        val started = System.nanoTime()
        prepare(refreshVisibility = true)
        val rawText = wrapper.filterText
        val nativeElements = call(getElements, filter) as? List<*>
            ?: fail(QueryFailureCode.PROBE_MISMATCH, "Native getElements did not return a List")
        val native = nativeElements.map { element -> call(getTyped, element) }
        val independent = query(rawText)
        if (wrapper.filterText != rawText) {
            fail(QueryFailureCode.PROBE_MISMATCH, "Native filter text changed during comparison")
        }
        if (native.size != independent.size || native.indices.any { native[it] !== independent[it] }) {
            fail(QueryFailureCode.PROBE_MISMATCH, "Current-query typed identity/order mismatch: native=${native.size}, independent=${independent.size}")
        }
        return NativeQueryComparison(rawText, independent.size, checkBackend(), System.nanoTime() - started)
    }

    private fun exact(value: Any?, expected: Class<*>, code: QueryFailureCode) {
        if (value?.javaClass != expected) {
            fail(code, "Expected ${expected.name}, got ${value?.javaClass?.name}")
        }
    }

    private fun field(owner: Class<*>, name: String, expected: Class<*>): Field {
        val result = owner.getDeclaredField(name)
        if (result.type != expected || Modifier.isStatic(result.modifiers)) {
            fail(QueryFailureCode.LINKAGE_FAILED, "Unexpected field descriptor: ${owner.name}.$name")
        }
        if (!result.trySetAccessible()) fail(QueryFailureCode.ACCESS_UNAVAILABLE, "Module access denied: ${owner.name}.$name")
        return result
    }

    private fun method(owner: Class<*>, name: String, returns: Class<*>, vararg parameters: Class<*>): Method {
        val result = owner.getDeclaredMethod(name, *parameters)
        if (result.returnType != returns) fail(QueryFailureCode.LINKAGE_FAILED, "Unexpected method descriptor: ${owner.name}.$name")
        if (!result.trySetAccessible()) fail(QueryFailureCode.ACCESS_UNAVAILABLE, "Module access denied: ${owner.name}.$name")
        return result
    }

    private fun call(method: Method, receiver: Any?, vararg args: Any?): Any? = try {
        method.invoke(receiver, *args)
    } catch (error: InvocationTargetException) {
        throw error.targetException
    }

    private fun fail(code: QueryFailureCode, message: String): Nothing = throw QueryBridgeException(code, message)
}

internal class QueryBridgeException(val code: QueryFailureCode, message: String) : RuntimeException(message)
