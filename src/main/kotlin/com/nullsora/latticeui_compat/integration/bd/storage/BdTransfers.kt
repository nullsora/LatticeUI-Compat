package com.nullsora.latticeui_compat.integration.bd.storage

import com.nullsora.latticeui_compat.integration.bd.server.BdLease
import com.nullsora.latticeui_compat.integration.bd.shared.BdOperation
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.fluids.FluidType
import net.neoforged.neoforge.items.wrapper.InvWrapper

/** The command resolves the key from its server view. The amount is only a ceiling, never stock. */
internal object BdTransfers {
    fun execute(player: ServerPlayer, lease: BdLease, key: IStackKey<*>?, action: BdOperation, amount: Long): Long {
        if (amount <= 0 || player.isSpectator || !lease.valid() || key?.isEmpty == true) return 0
        val transfer = Transfer(player, lease)
        return when (action) {
            BdOperation.TAKE, BdOperation.TAKE_HALF ->
                if (key is ItemStackKey) transfer.take(key, amount, action == BdOperation.TAKE_HALF) else 0
            BdOperation.QUICK_MOVE, BdOperation.TAKE_ALL ->
                if (key != null) transfer.withdraw(key, amount, action == BdOperation.TAKE_ALL) else 0
            BdOperation.PUT -> if (key == null) transfer.put(amount) else 0
            BdOperation.PUT_MAIN, BdOperation.PUT_HOTBAR, BdOperation.PUT_SAME ->
                if (key == null) transfer.deposit(action, amount) else 0
            BdOperation.FILL, BdOperation.FILL_ALL ->
                if (key is ItemStackKey || key is FluidStackKey || key is EnergyStackKey)
                    transfer.exchange(key, amount, action == BdOperation.FILL_ALL) else 0
            BdOperation.DRAIN, BdOperation.DRAIN_ALL ->
                if (key == null) transfer.exchange(null, amount, action == BdOperation.DRAIN_ALL) else 0
        }
    }
}

private class Transfer(private val player: ServerPlayer, private val lease: BdLease) {
    private val menu = player.containerMenu
    private val storage = lease.storage
    private fun current() = player.containerMenu === menu && lease.valid()

    // A rule's onCommit may close the host or change the cursor. Never overwrite a new cursor.
    private fun give(stack: ItemStack) {
        if (!stack.isEmpty) player.inventory.placeItemBackInInventory(stack)
    }

    private fun give(slot: Slot, stack: ItemStack) {
        if (stack.isEmpty) return
        give(if (player.containerMenu === menu && slot.isActive) slot.safeInsert(stack) else stack)
    }

    private fun returnToCursor(stack: ItemStack): Boolean {
        if (player.containerMenu !== menu || !menu.carried.isEmpty) {
            give(stack)
            return false
        }
        menu.carried = stack
        return true
    }

    // Detach before invoking storage/capability callbacks. On refusal or an exception during
    // capability lookup, the original stack still belongs to the player.
    private inline fun <T> detached(carried: ItemStack, operation: () -> T): T {
        menu.carried = ItemStack.EMPTY
        try {
            return operation()
        } catch (failure: Exception) {
            returnToCursor(carried)
            throw failure
        }
    }

    fun take(key: ItemStackKey, amount: Long, half: Boolean): Long {
        if (!menu.carried.isEmpty) return 0
        val stack = minOf(storage.getStackByKey(key).amount(), key.vanillaMaxStackSize)
        val requested = minOf(amount, if (half) (stack + 1) / 2 else stack)
        if (requested <= 0) return 0
        val taken = storage.extract(key, requested, false, false)
        if (!taken.isEmpty) returnToCursor(key.copyStackWithCount(taken.amount()))
        return taken.amount()
    }

    fun put(amount: Long): Long {
        val carried = menu.carried
        if (carried.isEmpty) return 0
        val count = minOf(amount, carried.count.toLong())
        val key = ItemStackKey(carried)
        val moved = detached(carried) { count - storage.insert(key, count, false).amount() }
        returnToCursor(carried.copyWithCount(carried.count - moved.toInt()))
        return moved
    }

    // Only real, exposed player slots participate, not armor/offhand, host storage or module banks.
    private fun inventory() = menu.slots.filter {
        it.container === player.inventory && it.containerSlot in player.inventory.items.indices
    }.distinctBy { it.containerSlot }

    fun deposit(action: BdOperation, amount: Long): Long {
        val sample = menu.carried.copy()
        if (action == BdOperation.PUT_SAME && sample.isEmpty) return 0
        var moved = 0L
        for (slot in inventory()) {
            if (moved == amount || !current()) break
            val stack = slot.item
            if (stack.isEmpty || !slot.isActive || !slot.mayPickup(player)) continue
            val hotbar = Inventory.isHotbarSlot(slot.containerSlot)
            if ((action == BdOperation.PUT_MAIN && hotbar) || (action == BdOperation.PUT_HOTBAR && !hotbar)) continue
            if (action == BdOperation.PUT_SAME && !ItemStack.isSameItemSameComponents(sample, stack)) continue
            val key = ItemStackKey(stack)
            val count = minOf(amount - moved, stack.count.toLong())
            val fits = count - storage.insert(key, count, true).amount()
            if (fits <= 0 || !current()) continue
            val taken = slot.safeTake(fits.toInt(), Int.MAX_VALUE, player)
            if (taken.isEmpty) continue
            // Taking a source may synchronously revoke this very lease, or change saved components.
            if (current() && key == ItemStackKey(taken)) {
                val accepted = taken.count - storage.insert(key, taken.count.toLong(), false).amount()
                taken.shrink(accepted.toInt())
                moved += accepted
            }
            give(slot, taken)
        }
        return moved
    }

    private fun room(slot: Slot, stack: ItemStack): Long {
        if (!slot.isActive || !slot.mayPlace(stack)) return 0
        val limit = slot.getMaxStackSize(stack) - slot.item.count
        val left = InvWrapper(slot.container).insertItem(slot.containerSlot, stack, true)
        return minOf(limit, stack.count - left.count).coerceAtLeast(0).toLong()
    }

    fun withdraw(key: IStackKey<*>, amount: Long, all: Boolean): Long {
        val limit = if (all) amount else minOf(amount, key.vanillaMaxStackSize)
        val slots = inventory()
        if (key is FluidStackKey) return buckets(key, limit, all, slots)
        if (key !is ItemStackKey) return 0
        var moved = 0L
        for (slot in slots) {
            if (moved == limit || !current()) break
            // Some extraction rules hand out less than a stack on each request. As in BD's
            // move-all loop, allow another pass only while the network actually depletes.
            var budget = minOf(limit - moved, key.vanillaMaxStackSize)
            while (budget > 0) {
                val stack = key.copyStackWithCount(budget)
                val fits = room(slot, stack)
                if (fits == 0L || !current()) break
                val before = storage.getStackByKey(key).amount()
                val taken = storage.extract(key, fits, false, false)
                if (taken.isEmpty) return moved
                give(slot, key.copyStackWithCount(taken.amount()))
                moved += taken.amount()
                budget -= taken.amount()
                if (!all || taken.amount() == fits || !current()) break
                if (storage.getStackByKey(key).amount() >= before) return moved
            }
        }
        return moved
    }

    // BD Shift-click supplies both the empty bucket and one bucket of fluid from this network.
    private fun buckets(key: FluidStackKey, amount: Long, all: Boolean, slots: List<Slot>): Long {
        val volume = FluidType.BUCKET_VOLUME.toLong()
        val bucket = ItemStackKey(ItemStack(Items.BUCKET))
        val filled = ItemStack(key.source.bucket)
        if (filled.isEmpty) return 0
        var moved = 0L
        for (slot in slots) {
            if (amount - moved < volume || !current()) break
            if (room(slot, filled) < 1) continue
            if (storage.extract(key, volume, true, false).amount() != volume ||
                storage.extract(bucket, 1, true, false).isEmpty || !current()) break
            if (storage.extract(bucket, 1, false, false).isEmpty) break
            // The first commit can consume a fee needed by the second. Never mint a filled bucket.
            if (!current() || storage.extract(key, volume, true, false).amount() != volume) {
                if (!current() || !storage.insert(bucket, 1, false).isEmpty) give(bucket.copyStack())
                break
            }
            // UnifiedStorage guarantees the simulated quantity while its state is unchanged.
            val taken = storage.extract(key, volume, false, false)
            if (taken.amount() != volume) {
                if (!taken.isEmpty && current()) storage.insert(key, taken.amount(), false)
                give(bucket.copyStack())
                break
            }
            give(slot, filled.copy())
            moved += volume
            if (!all) break
        }
        return moved
    }

    fun exchange(key: IStackKey<*>?, amount: Long, all: Boolean): Long {
        var moved = 0L
        // Same bound as BD's built-in Shift action, including for inexhaustible containers.
        repeat(if (all) 256 else 1) {
            if (moved == amount || !current()) return moved
            val carried = menu.carried
            if (carried.isEmpty) return moved
            val result = detached(carried) {
                BdContainers.exchange(carried.copyWithCount(1), key, amount - moved, all, lease)
            }
            if (result == null) {
                returnToCursor(carried)
                return moved
            }
            moved += result.amount
            val last = carried.count == 1
            val restored = returnToCursor(if (last) result.container else carried.copyWithCount(carried.count - 1))
            if (!last) give(result.container)
            if (!restored) return moved
        }
        return moved
    }
}
