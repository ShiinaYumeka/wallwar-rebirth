package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.monster.SummonedUnit
import java.util.WeakHashMap

internal object ScarecrowWork {
    private data class Snapshot(val tick: Long, val positions: List<BlockPos>)
    private val snapshots = WeakHashMap<ServerLevel, Snapshot>()

    private fun radius(site: SiteCoreBlockEntity): Double =
        (6.0 + 4 * site.buildingLevel) * if (site.moduleActive(ModuleSlot.DIFFUSION)) 1.5 else 1.0

    fun target(level: ServerLevel, mob: Mob, team: String, origin: Vec3?, leash: Double): SiteCoreBlockEntity? {
        if (team.isEmpty() || !AgricultureWork.active(level, mob.blockPosition())) return null
        val positions = snapshots[level]?.takeIf { it.tick == level.gameTime }?.positions
            ?: SiteCores.inLevel(level).filter { it.buildingId == Buildings.SCARECROW.id }
                .map { it.blockPos }
                .also { snapshots[level] = Snapshot(level.gameTime, it) }
        var nearest: SiteCoreBlockEntity? = null
        var nearestDistance = Double.POSITIVE_INFINITY
        for (pos in positions) {
            val site = SiteCores.find(level, pos) ?: continue
            if (site.buildingId != Buildings.SCARECROW.id || site.health <= 0 ||
                site.team.isEmpty() || !WallwarTeams.hostile(team, site.team)
            ) continue
            val center = Vec3.atCenterOf(pos)
            if (origin != null && origin.distanceToSqr(center) > leash * leash) continue
            val distance = mob.position().distanceToSqr(center)
            val range = radius(site)
            if (distance <= range * range && distance < nearestDistance) {
                nearest = site
                nearestDistance = distance
            }
        }
        return nearest
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.moduleActive(ModuleSlot.SECONDARY) && site.age % 40 == 0 &&
            (site.lastHurtAge < 0 || site.age - site.lastHurtAge >= 20)
        ) {
            val max = site.maxHealth(Buildings.SCARECROW)
            if (site.health < max) {
                site.health++
                site.setChanged()
            }
        }
        if (!site.moduleActive(ModuleSlot.PRIMARY) || site.age % 10 != 0) return
        val center = Vec3.atCenterOf(site.blockPos)
        val range = radius(site)
        val box = AABB.ofSize(center, range * 2, range * 2, range * 2)
        for (entity in level.getEntities(null, box) {
            it is SummonedUnit && it.living().isAlive && WallwarTeams.hostile(site.team, it.summonedTeam) &&
                it.position().distanceToSqr(center) <= range * range
        }) {
            val target = (entity as SummonedUnit).living()
            target.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 20))
            target.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 20))
        }
    }
}
