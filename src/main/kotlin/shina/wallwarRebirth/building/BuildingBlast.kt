package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.ServerExplosion
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.roundToInt

/** Resolve damage per site, never per block. The actual struck part drives hit feedback. */
object BuildingBlast {
    internal fun hit(center: Vec3, radiusSquared: Double, pos: BlockPos): Boolean {
        val dx = center.x - center.x.coerceIn(pos.x.toDouble(), pos.x + 1.0)
        val dz = center.z - center.z.coerceIn(pos.z.toDouble(), pos.z + 1.0)
        if (dx * dx + dz * dz > radiusSquared) return false
        val dy = center.y - center.y.coerceIn(pos.y.toDouble(), pos.y + 1.0)
        return dx * dx + dy * dy + dz * dz <= radiusSquared
    }

    fun damage(
        level: ServerLevel, center: Vec3, radius: Double, amount: Int, team: String,
        attacker: LivingEntity?, name: String?, source: BlockPos? = null,
    ) {
        if (amount <= 0 || radius <= 0.0) return
        val radiusSquared = radius * radius
        // Damage may remove a site, so iterate the level snapshot.
        for (site in SiteCores.inLevel(level)) {
            if (site.isRemoved || site.health <= 0 || site.buildingId.isEmpty() || site.blockPos == source ||
                !WallwarTeams.hostile(team, site.team)) continue
            if (site.partBounds.distanceToSqr(center) > radiusSquared) continue
            val struck = if (hit(center, radiusSquared, site.blockPos)) site.blockPos
            else site.partPositions.firstOrNull {
                hit(center, radiusSquared, it) && !level.getBlockState(it).isAir
            } ?: continue
            val damage = when (site.buildingId) {
                Buildings.BASE.id, Buildings.WALL.id -> MatchRules.reducedBlastDamage(amount)
                else -> amount
            }
            if (damage > 0) site.damage(damage, struck, name, attacker)
        }
    }

    @JvmStatic
    fun vanilla(blast: ServerExplosion) {
        val level = blast.level()
        if (!Match.isArena(level) || !Match.isFighting(level)) return
        val owner = blast.indirectSourceEntity
        val team = (owner as? SummonedUnit)?.summonedTeam ?: owner?.team?.name.orEmpty()
        damage(level, blast.center(), blast.radius().toDouble(), blast.radius().roundToInt(), team, owner, owner?.scoreboardName)
    }

    @JvmStatic
    fun protect(level: ServerLevel, positions: MutableList<BlockPos>) {
        if (positions.isEmpty() || !Match.isArena(level)) return
        val affected = SiteParts.boundsOf(positions.first(), positions)
        val occupied = HashSet<BlockPos>()
        for (site in SiteCores.inLevel(level)) {
            if (!site.partBounds.intersects(affected)) continue
            occupied.add(site.blockPos)
            occupied.addAll(site.partPositions)
        }
        if (occupied.isNotEmpty()) positions.removeIf { it in occupied }
    }
}
