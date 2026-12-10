package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Containers
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.tutorial.TutorialManager

internal object AgricultureWork {
    fun active(level: ServerLevel, pos: BlockPos): Boolean =
        Match.isArena(level) && Match.isFighting(level) &&
            (!TutorialManager.isTutorialWorld(level) || !TutorialManager.isSlotFrozen(level, pos))

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.buildingId != Buildings.GRANARY.id && site.buildingId != Buildings.SCARECROW.id &&
            site.buildingId != Buildings.BREWING_SHED.id
        ) return
        if (!active(level, site.blockPos) || site.team.isEmpty() || site.health <= 0) return
        when (site.buildingId) {
            Buildings.GRANARY.id -> GranaryWork.tick(site, level)
            Buildings.SCARECROW.id -> ScarecrowWork.tick(site, level)
            Buildings.BREWING_SHED.id -> tickBatch(site)
        }
    }

    const val BREW_INPUT = 0
    val brewOutputs = 1..18

    fun enqueue(site: SiteCoreBlockEntity, level: ServerLevel, recipe: BrewRecipe, requested: Int): Pair<Boolean, String> {
        if (!active(level, site.blockPos)) return false to "仅在战斗阶段可以炼制"
        if (site.buildingId != Buildings.BREWING_SHED.id || site.level !== level || site.health <= 0 || site.isRemoved) {
            return false to "药棚已失效"
        }
        if (recipe.rank !in 1..site.buildingLevel) return false to "当前等级尚未解锁"
        val input = site.storage.getItem(BREW_INPUT)
        val localAvailable = if (input.`is`(Items.WHEAT)) input.count else 0
        val available = localAvailable + TeamWarehouses.count(site.team, Items.WHEAT)
        val count = minOf(requested, available / recipe.wheat)
        if (count <= 0) return false to "小麦不足"
        val cost = count * recipe.wheat
        val local = minOf(localAvailable, cost)
        val needed = cost - local
        if (needed > 0 && !TeamWarehouses.tryDeduct(site.team, listOf(Items.WHEAT to needed))) {
            return false to "小麦不足"
        }
        if (local > 0) site.storage.removeItem(BREW_INPUT, local)
        if (site.brewQueue.isEmpty()) site.brewTicks = recipe.brewTicks
        repeat(count) { site.brewQueue.addLast(BrewOrder(recipe, recipe.wheat)) }
        site.setChanged()
        return true to "已加入 $count 瓶${recipe.title}药水"
    }

    fun firstFreeOutput(site: SiteCoreBlockEntity): Int? = brewOutputs.firstOrNull { site.storage.getItem(it).isEmpty }

    private fun tickBatch(site: SiteCoreBlockEntity) {
        val order = site.brewQueue.firstOrNull() ?: return
        if (site.brewTicks > 0) {
            site.brewTicks--
            site.setChanged()
        }
        if (site.brewTicks > 0) return
        val output = firstFreeOutput(site) ?: return
        site.storage.setItem(output, order.recipe.stack())
        site.brewQueue.removeFirst()
        site.brewTicks = site.brewQueue.firstOrNull()?.recipe?.brewTicks ?: 0
        site.setChanged()
    }

    fun settle(level: ServerLevel) {
        for (site in SiteCores.inLevel(level)) {
            if (site.buildingId == Buildings.BREWING_SHED.id) cancelBrewing(site, level)
        }
    }

    fun destroy(site: SiteCoreBlockEntity, level: ServerLevel) {
        when (site.buildingId) {
            Buildings.GRANARY.id -> drop(site, level, site.storage.removeItemNoUpdate(GranaryWork.OUTPUT))
            Buildings.BREWING_SHED.id -> {
                cancelBrewing(site, level)
                drop(site, level, site.storage.removeItemNoUpdate(BREW_INPUT))
            }
        }
    }

    fun cancelBrewing(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.brewQueue.isEmpty() && brewOutputs.all { site.storage.getItem(it).isEmpty }) return
        var wheat = site.brewQueue.sumOf(BrewOrder::paidWheat)
        site.brewQueue.clear()
        site.brewTicks = 0
        while (wheat > 0) {
            val count = minOf(wheat, Items.WHEAT.defaultMaxStackSize)
            drop(site, level, ItemStack(Items.WHEAT, count))
            wheat -= count
        }
        for (slot in brewOutputs) drop(site, level, site.storage.removeItemNoUpdate(slot))
        site.setChanged()
    }

    private fun drop(site: SiteCoreBlockEntity, level: ServerLevel, stack: ItemStack) {
        if (stack.isEmpty) return
        val core = site.blockPos
        Containers.dropItemStack(level, core.x + 0.5, core.y + 0.8, core.z + 0.5, stack)
    }
}
