package shina.wallwarRebirth.building

import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import shina.wallwarRebirth.match.Match

object InventoryCosts {
    private fun count(player: ServerPlayer, cost: ItemAmount): Int {
        var total = 0
        for (stack in player.inventory.nonEquipmentItems) {
            if (cost.matches(stack)) total += stack.count
        }
        val offhand = player.getItemBySlot(EquipmentSlot.OFFHAND)
        if (cost.matches(offhand)) total += offhand.count
        return total
    }

    private fun count(container: Container?, cost: ItemAmount): Int {
        if (container == null) return 0
        var total = 0
        for (slot in 0 until container.containerSize) {
            val stack = container.getItem(slot)
            if (cost.matches(stack)) total += stack.count
        }
        return total
    }

    /** 先确认两处库存足够，再按本地优先的顺序扣除，避免材料不足时只扣掉一部分。 */
    internal fun tryTake(primary: Container, extra: Container?, cost: ItemAmount): Boolean {
        val local = minOf(cost.count, count(primary, cost))
        val remaining = cost.count - local
        if (remaining > 0 && (extra === primary || count(extra, cost) < remaining)) return false
        if (local > 0) take(primary, cost, local)
        if (remaining > 0) take(extra, cost, remaining)
        return true
    }

    fun hasAll(primary: Container, extra: Container?, costs: List<ItemAmount>): Boolean =
        costs.all { count(primary, it) + count(extra, it) >= it.count }

    fun takeAll(primary: Container, extra: Container?, costs: List<ItemAmount>) {
        for (cost in costs) {
            val fromPrimary = minOf(cost.count, count(primary, cost))
            take(primary, cost, fromPrimary)
            take(extra, cost, cost.count - fromPrimary)
        }
    }

    fun has(player: ServerPlayer, container: Container, extra: Container?, costs: List<ItemAmount>): Boolean =
        Match.testMode || costs.all { count(player, it) + count(container, it) + count(extra, it) >= it.count }

    fun take(player: ServerPlayer, container: Container, extra: Container?, costs: List<ItemAmount>) {
        if (Match.testMode) return
        for (cost in costs) {
            var left = cost.count
            val fromPlayer = minOf(left, count(player, cost))
            take(player, cost, fromPlayer)
            left -= fromPlayer
            val fromContainer = minOf(left, count(container, cost))
            take(container, cost, fromContainer)
            left -= fromContainer
            take(extra, cost, left)
        }
    }

    private fun take(container: Container?, cost: ItemAmount, amount: Int) {
        if (container == null) return
        var left = amount
        for (slot in 0 until container.containerSize) {
            if (left <= 0) return
            val stack = container.getItem(slot)
            if (!cost.matches(stack)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) container.setItem(slot, ItemStack.EMPTY) else container.setChanged()
        }
    }

    private fun take(player: ServerPlayer, cost: ItemAmount, amount: Int) {
        val left = takeFrom(player.inventory.nonEquipmentItems, cost, amount) { slot ->
            player.inventory.setItem(slot, ItemStack.EMPTY)
        }
        if (left <= 0) return
        val offhand = player.getItemBySlot(EquipmentSlot.OFFHAND)
        if (!cost.matches(offhand)) return
        val remove = minOf(left, offhand.count)
        offhand.shrink(remove)
        if (offhand.isEmpty) player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY)
    }

    private fun takeFrom(
        stacks: List<ItemStack>,
        cost: ItemAmount,
        amount: Int,
        clear: (Int) -> Unit,
    ): Int {
        var left = amount
        for (slot in stacks.indices) {
            if (left <= 0) break
            val stack = stacks[slot]
            if (!cost.matches(stack)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) clear(slot)
        }
        return left
    }
}
