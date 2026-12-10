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
    const val BREW_OUTPUT = 1

    fun startBatch(site: SiteCoreBlockEntity, level: ServerLevel, recipe: BrewRecipe): String? {
        if (!active(level, site.blockPos)) return "仅在战斗阶段可以炼制"
        if (recipe.rank !in 1..site.buildingLevel) return "当前等级尚未解锁"
        if (site.brewRecipe.isNotEmpty()) return "已有药水正在炼制"
        if (!site.storage.getItem(BREW_OUTPUT).isEmpty) return "请先取出产物"
        val input = site.storage.getItem(BREW_INPUT)
        val local = if (input.`is`(Items.WHEAT)) minOf(input.count, recipe.wheat) else 0
        val needed = recipe.wheat - local
        if (needed > 0 && !TeamWarehouses.tryDeduct(site.team, listOf(Items.WHEAT to needed))) return "小麦不足"
        if (local > 0) site.storage.removeItem(BREW_INPUT, local)
        site.brewRecipe = recipe.name
        site.brewTicks = recipe.seconds * 20
        site.setChanged()
        return null
    }

    private fun tickBatch(site: SiteCoreBlockEntity) {
        val recipe = BrewRecipe.byName(site.brewRecipe) ?: return
        if (site.brewTicks > 0) site.brewTicks--
        if (site.brewTicks == 0 && site.storage.getItem(BREW_OUTPUT).isEmpty) {
            site.storage.setItem(BREW_OUTPUT, recipe.stack())
            site.brewRecipe = ""
        }
        site.setChanged()
    }

    fun settle(level: ServerLevel) {
        for (site in SiteCores.inLevel(level)) {
            if (site.buildingId == Buildings.BREWING_SHED.id) cancelBatch(site, level)
        }
    }

    fun destroy(site: SiteCoreBlockEntity, level: ServerLevel) {
        when (site.buildingId) {
            Buildings.GRANARY.id -> drop(site, level, site.storage.removeItemNoUpdate(GranaryWork.OUTPUT))
            Buildings.BREWING_SHED.id -> {
                cancelBatch(site, level)
                drop(site, level, site.storage.removeItemNoUpdate(BREW_INPUT))
            }
        }
    }

    fun cancelBatch(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.brewRecipe.isEmpty() && site.storage.getItem(BREW_OUTPUT).isEmpty) return
        BrewRecipe.byName(site.brewRecipe)?.let { drop(site, level, ItemStack(Items.WHEAT, it.wheat)) }
        site.brewRecipe = ""
        site.brewTicks = 0
        drop(site, level, site.storage.removeItemNoUpdate(BREW_OUTPUT))
        site.setChanged()
    }

    private fun drop(site: SiteCoreBlockEntity, level: ServerLevel, stack: ItemStack) {
        if (stack.isEmpty) return
        val core = site.blockPos
        Containers.dropItemStack(level, core.x + 0.5, core.y + 0.8, core.z + 0.5, stack)
    }
}
