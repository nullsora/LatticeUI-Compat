package com.nullsora.latticeui_compat.integration.curios.target

import com.mojang.logging.LogUtils
import com.nullsora.latticeui_compat.integration.curios.shared.CuriosAddress
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler
import top.theillusivec4.curios.common.inventory.DynamicStackHandler
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Curios 9.5.1 functional positions, not container eligibility. Native GUI visibility
 * and rendering are independent from whether the player is still carrying this item. */
internal object CuriosSources {
    data class Position(val identifier: String, val index: Int) {
        val key: String get() = CuriosAddress(identifier, index, cosmetic = false).key
    }

    class Source internal constructor(
        player: ServerPlayer,
        val position: Position,
        backing: IDynamicStackHandler,
        val active: Boolean,
        stack: ItemStack,
        internal val revision: Long,
        internal val contentsRevision: Long,
    ) {
        internal val owner = WeakReference(player)
        internal val backing = WeakReference(backing)
        private val contents = stack.copy()
        val stack: ItemStack get() = contents.copy()
    }

    private data class Watch(val source: Source, val before: (ItemStack) -> Unit)
    private class Revisions(var structure: Long = 0, var reset: Long = 0, val cells: MutableMap<Int, Long> = HashMap())
    private val revisions = WeakHashMap<DynamicStackHandler, Revisions>()
    private var nextRevision = 0L
    private val watches = LinkedHashSet<Watch>()
    private val structures = WeakHashMap<ServerPlayer, Long>()
    private val notifying = ThreadLocal<Boolean>()
    private val logger = LogUtils.getLogger()

    fun positions(player: ServerPlayer): List<Source> {
        check(player.server.isSameThread)
        if (!player.isAlive || player.isRemoved || player.hasDisconnected()) return emptyList()
        val inventory = CuriosObservation.groups(player) ?: return emptyList()
        // Detached, by player/group/index, never from a GUI page or a cosmetic handler.
        return inventory.flatMap { (id, group) ->
            val observed = CuriosObservation.read(group) ?: return@flatMap emptyList()
            val stacks = observed.function
            val active = observed.actives
            (0 until minOf(stacks.slots, active.size)).map { index ->
                source(player, Position(id, index), stacks, active[index])
            }
        }
    }

    fun resolve(player: ServerPlayer, position: Position): Source? {
        check(player.server.isSameThread)
        if (!player.isAlive || player.isRemoved || player.hasDisconnected()) return null
        val inventory = CuriosObservation.groups(player) ?: return null
        val observed = inventory[position.identifier]?.let(CuriosObservation::read) ?: return null
        val stacks = observed.function
        val active = observed.actives
        val index = position.index
        if (index !in 0 until stacks.slots || index !in active.indices) return null
        return source(player, position, stacks, active[index])
    }

    private fun source(player: ServerPlayer, position: Position, backing: IDynamicStackHandler, active: Boolean) =
        Source(player, position, backing, active, backing.getStackInSlot(position.index),
            structure(player), contentsRevision(backing, position.index))

    /**
     * One-shot notice before a proved handler mutation. This is deliberately NOT an
     * access guard: native `curioTick` and arbitrary code can edit the mutable stack
     * returned by the handler without crossing any of the observed method boundaries.
     * Observers can retire dependent state; they must not alter native storage.
     */
    fun watchHandlerMutation(source: Source, before: (ItemStack) -> Unit): AutoCloseable? {
        if (!CuriosSourceHooks.available() || notifying.get() == true) return null
        val owner = source.owner.get() ?: return null
        if (source.backing.get()?.javaClass != DynamicStackHandler::class.java) return null
        val current = resolve(owner, source.position) ?: return null
        if (current.revision != source.revision || current.backing.get() !== source.backing.get() ||
            current.contentsRevision != source.contentsRevision || current.active != source.active ||
            !ItemStack.matches(current.stack, source.stack)) return null
        val watch = Watch(source, before)
        synchronized(watches) { watches += watch }
        return AutoCloseable { synchronized(watches) { watches.remove(watch) } }
    }

    @Synchronized
    fun structure(player: ServerPlayer): Long = structures[player] ?: 0L

    @Synchronized
    fun structure(backing: IDynamicStackHandler): Long =
        if (backing is DynamicStackHandler) revisions[backing]?.structure ?: 0L else 0L

    @Synchronized
    private fun contentsRevision(backing: IDynamicStackHandler, index: Int): Long {
        if (!CuriosSourceHooks.available() || backing.javaClass != DynamicStackHandler::class.java) return 0
        val current = revisions.getOrPut(backing as DynamicStackHandler) { Revisions() }
        // Track only positions actually queried, even in a larger native handler.
        return current.cells.getOrPut(index) { current.reset }
    }

    /** Called at the exact write site; simulation, rejection and cosmetic mutations don't reach a watch. */
    @JvmStatic
    fun beforeWrite(target: Any, index: Int) {
        val backing = target as? DynamicStackHandler ?: return
        synchronized(this) {
            val current = revisions[backing]
            if (current != null && index in current.cells) current.cells[index] = ++nextRevision
        }
        notifyBefore { source -> source.backing.get() === backing && source.position.index == index }
    }

    /** Storage may rebuild in place, even with the same handler object and final cell count. */
    @JvmStatic
    fun beforeResize(target: Any, removedFrom: Int, resetsAll: Boolean) {
        val backing = target as? DynamicStackHandler ?: return
        synchronized(this) {
            val revision = revisions.getOrPut(backing) { Revisions() }
            revision.structure = ++nextRevision
            revision.reset = revision.structure
            if (resetsAll) {
                revision.cells.clear()
            } else {
                revision.cells.keys.removeIf { it >= removedFrom }
            }
        }
        notifyBefore { source -> source.backing.get() === backing && source.position.index >= removedFrom }
    }

    /** Called before native reset/replacement, including a removal and reinsert of identical handlers. */
    @JvmStatic
    fun beforeReplace(entity: LivingEntity) {
        if (entity !is ServerPlayer || !entity.server.isSameThread) return
        synchronized(this) { structures[entity] = structure(entity) + 1 }
        notifyBefore { it.owner.get() === entity }
    }

    fun forget(player: ServerPlayer) {
        synchronized(this) { structures.remove(player) }
        synchronized(watches) { watches.removeIf { it.source.owner.get() === player || it.source.owner.get() == null } }
    }

    private fun notifyBefore(matches: (Source) -> Boolean) {
        val ready = synchronized(watches) {
            if (watches.isEmpty()) return
            val result = ArrayList<Watch>()
            val iter = watches.iterator()
            while (iter.hasNext()) {
                val watch = iter.next()
                val player = watch.source.owner.get()
                if (player == null || watch.source.backing.get() == null) iter.remove()
                else if (player.server.isSameThread && matches(watch.source)) {
                    result += watch
                    iter.remove()
                }
            }
            result
        }
        if (ready.isEmpty()) return
        val previous = notifying.get()
        notifying.set(true)
        try {
            for ((source, before) in ready) {
                try {
                    val backing = source.backing.get()
                    val index = source.position.index
                    val stack = if (backing != null && index in 0 until backing.slots)
                        backing.getStackInSlot(index).copy() else ItemStack.EMPTY
                    before(stack)
                } catch (failure: Throwable) {
                    if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
                    // No subscriber can interrupt Curios' write or leave it half-applied.
                    logger.error("Curios position observer failed at {}", source.position, failure)
                }
            }
        } finally {
            if (previous == null) notifying.remove() else notifying.set(previous)
        }
    }
}
