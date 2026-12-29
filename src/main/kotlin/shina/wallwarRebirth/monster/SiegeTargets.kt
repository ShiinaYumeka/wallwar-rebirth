package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import shina.wallwarRebirth.building.BuildingMining
import shina.wallwarRebirth.building.BuildingStyles
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.SiteStructureBlock

internal data class SiegeHit(val core: SiteCoreBlockEntity, val pos: BlockPos)

/** Locates damageable building parts that this summon can strike from its current position. */
internal class SiegeTargets(
    private val mob: Mob,
    private val unit: SummonedUnit,
    private val targets: SummonedTargets,
) {
    private var restriction: BlockPos? = null
    private var scannedAt = Int.MIN_VALUE
    private var cachedHit: SiegeHit? = null

    fun invalidate() {
        scannedAt = Int.MIN_VALUE
    }

    fun nearest(range: Double, only: SiteCoreBlockEntity? = null): SiegeHit? {
        val now = mob.tickCount
        if (restriction == only?.blockPos && scannedAt != Int.MIN_VALUE && now - scannedAt < RESCAN_TICKS) {
            val hit = cachedHit ?: return null
            val core = hit.core
            if ((only == null || only === core) && eligible(core) &&
                hit.pos.distToCenterSqr(mob.position()) <= range * range &&
                (hit.pos == core.blockPos || hit.pos in core.partPositions)
            ) return hit
        }
        scannedAt = now
        restriction = only?.blockPos
        cachedHit = scan(range, only)
        return cachedHit
    }

    private fun eligible(core: SiteCoreBlockEntity) =
        !core.isRemoved && core.health > 0 && core.team != unit.summonedTeam &&
            !targets.skipsBuilding(core) && !Buildings.neutral(core.buildingId)

    private fun scan(range: Double, only: SiteCoreBlockEntity?): SiegeHit? {
        val world = mob.level() as? ServerLevel ?: return null
        val rangeSq = range * range
        val origin = mob.position()
        var best: SiegeHit? = null
        var bestDist = Double.POSITIVE_INFINITY

        fun consider(core: SiteCoreBlockEntity) {
            // Bounds include the core and all template parts, even long walls.
            // Reject distant structures before walking the part list.
            if (core.team == unit.summonedTeam || core.partBounds.distanceToSqr(origin) > rangeSq || !eligible(core)) return
            var closest = core.blockPos
            var distance = closest.distToCenterSqr(origin)
            if (!BuildingStyles.monsterCoreOnly(core.buildingId)) {
                for (part in core.partPositions) {
                    val d = part.distToCenterSqr(origin)
                    if (d < distance) {
                        distance = d
                        closest = part
                    }
                }
            }
            if (distance > rangeSq || distance >= bestDist) return
            if (only == null && targets.redirectCore(world, core) !== core) return
            bestDist = distance
            best = SiegeHit(core, closest)
        }
        if (only != null) {
            consider(only)
            return best
        }
        for (core in SiteCores.loaded(world)) consider(core)

        // Legacy wrapper blocks can point to a core before the parts list loads.
        val radius = kotlin.math.ceil(range).toInt()
        if (radius > 3) return best
        val center = mob.blockPosition()
        val pos = BlockPos.MutableBlockPos()
        for (x in -radius..radius) for (y in -radius..radius) for (z in -radius..radius) {
            pos.setWithOffset(center, x, y, z)
            val distance = pos.distToCenterSqr(origin)
            if (distance > rangeSq || distance >= bestDist) continue
            val state = world.getBlockState(pos)
            if (state.block !is SiteStructureBlock) continue
            val owner = BuildingMining.resolve(world, pos, state) ?: continue
            if (!eligible(owner) || BuildingStyles.monsterIgnoresPart(owner, pos)) continue
            if (targets.redirectCore(world, owner) !== owner) continue
            bestDist = distance
            best = SiegeHit(owner, pos.immutable())
        }
        return best
    }

    private companion object {
        const val RESCAN_TICKS = 4
    }
}
