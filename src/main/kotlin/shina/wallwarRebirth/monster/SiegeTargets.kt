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
        if (restriction == only?.blockPos && scannedAt != Int.MIN_VALUE && now - scannedAt < RESCAN_TICKS &&
            cachedHit?.core?.let(targets::skipsBuilding) != true
        ) return cachedHit
        scannedAt = now
        restriction = only?.blockPos
        cachedHit = scan(range, only)
        return cachedHit
    }

    private fun scan(range: Double, only: SiteCoreBlockEntity?): SiegeHit? {
        val world = mob.level() as? ServerLevel ?: return null
        val rangeSq = range * range
        val supported = HashMap<SiteCoreBlockEntity, Boolean>()
        var best: SiegeHit? = null
        var bestDist = Double.POSITIVE_INFINITY
        fun consider(core: SiteCoreBlockEntity, pos: BlockPos) {
            if (core.isRemoved || core.health <= 0 || core.team == unit.summonedTeam || targets.skipsBuilding(core)) return
            if (Buildings.neutral(core.buildingId)) return
            if (BuildingStyles.monsterIgnoresPart(core, pos)) return
            val dx = mob.x - (pos.x + 0.5)
            val dy = mob.y - (pos.y + 0.5)
            val dz = mob.z - (pos.z + 0.5)
            val distSq = dx * dx + dy * dy + dz * dz
            if (distSq <= rangeSq && distSq < bestDist) {
                if (only == null && supported.getOrPut(core) { targets.redirectCore(world, core) !== core }) return
                bestDist = distSq
                best = SiegeHit(core, pos)
            }
        }
        if (only != null) {
            consider(only, only.blockPos)
            for (part in only.partPositions) consider(only, part)
            return best
        }
        val radius = kotlin.math.ceil(range).toInt()
        val local = radius <= 3
        val cull = (range + 96.0) * (range + 96.0)
        for (core in SiteCores.inLevel(world)) {
            consider(core, core.blockPos)
            if (local) {
                val coreDx = mob.x - (core.blockPos.x + 0.5)
                val coreDz = mob.z - (core.blockPos.z + 0.5)
                if (coreDx * coreDx + coreDz * coreDz > cull) continue
            }
            for (part in core.partPositions) consider(core, part)
        }
        if (!local) return best
        val origin = mob.blockPosition()
        for (x in -radius..radius) {
            for (y in -radius..radius) {
                for (z in -radius..radius) {
                    val pos = origin.offset(x, y, z)
                    val state = world.getBlockState(pos)
                    if (state.block !is SiteStructureBlock) continue
                    val owner = BuildingMining.resolve(world, pos, state) ?: continue
                    consider(owner, pos)
                }
            }
        }
        return best
    }

    private companion object {
        const val RESCAN_TICKS = 4
    }
}
