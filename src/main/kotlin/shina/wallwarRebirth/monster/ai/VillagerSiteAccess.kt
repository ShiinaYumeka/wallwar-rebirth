package shina.wallwarRebirth.monster.ai

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.monster.SummonedVillager

internal fun isNearSite(mob: SummonedVillager, site: SiteCoreBlockEntity, reach: Double): Boolean {
    val reachSq = reach * reach
    val pos = mob.position()
    if (pos.distanceToSqr(Vec3.atCenterOf(site.blockPos)) <= reachSq) return true
    for (part in site.partPositions) {
        if (pos.distanceToSqr(Vec3.atCenterOf(part)) <= reachSq) return true
    }
    return false
}

internal fun approachParts(site: SiteCoreBlockEntity, mob: SummonedVillager): List<BlockPos> {
    val origin = mob.position()
    val floorY = site.blockPos.y
    val nearFloor = site.partPositions
        .filter { it.y in (floorY - 1)..(floorY + 2) }
        .sortedBy { origin.distanceToSqr(Vec3.atCenterOf(it)) }
        .take(12)
    return buildList {
        add(site.blockPos)
        addAll(nearFloor)
    }
}
