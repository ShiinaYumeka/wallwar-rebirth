package shina.wallwarRebirth.match

import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses

internal data class StartingResources(
    val iron: Int = MatchRules.START_IRON,
    val copper: Int = MatchRules.START_COPPER,
) {
    private fun stock(team: String, item: Item, amount: Int) {
        for (remaining in amount downTo 1 step STACK_SIZE) {
            check(TeamWarehouses.acceptAll(team, ItemStack(item, minOf(remaining, STACK_SIZE)))) {
                "初始资源超出团队仓库容量"
            }
        }
    }

    fun stockWarehouses() {
        TeamWarehouses.clear()
        for (team in listOf(WallwarTeams.RED, WallwarTeams.BLUE)) {
            stock(team, Items.IRON_INGOT, iron)
            stock(team, Items.COPPER_INGOT, copper)
        }
    }

    fun withIron(amount: Int) = copy(iron = amount.coerceIn(0, availableAfter(copper)))

    fun withCopper(amount: Int) = copy(copper = amount.coerceIn(0, availableAfter(iron)))

    fun withinCapacity() = copy(iron = iron.coerceIn(0, MAX_AMOUNT)).withCopper(copper)

    companion object {
        const val STACK_SIZE = 64
        private const val MAX_AMOUNT = TeamWarehouses.SIZE * STACK_SIZE

        private fun availableAfter(other: Int): Int {
            val occupiedStacks = (other + STACK_SIZE - 1) / STACK_SIZE
            return MAX_AMOUNT - occupiedStacks * STACK_SIZE
        }
    }
}
