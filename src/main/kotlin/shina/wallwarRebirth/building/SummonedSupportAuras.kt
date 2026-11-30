package shina.wallwarRebirth.building

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting

internal object SummonedSupportAuras {
    private const val RESISTANCE_TICKS = 40
    private const val SPEED_TICKS = 10

    fun tick() {
        val units = SummonedUnits.all()
        if (units.isEmpty()) return
        val covered = HashSet<Int>()
        if (Match.isFight()) {
            for (site in SiteCores.all()) {
                if (site.health <= 0 || site.team.isEmpty()) continue
                val outpost = site.buildingId == Buildings.PILLAGER.id && !site.reinforceTwo.isEmpty
                val lastStand = BaseLastStand.active(site)
                if (!outpost && !lastStand) continue
                val level = site.level as? ServerLevel ?: continue
                val origin = Vec3.atCenterOf(site.blockPos)
                val allies = if (lastStand) level.players().filter { it.isAlive && !it.isSpectator && site.isAlly(it) } else emptyList()
                for (unit in units) {
                    val living = unit.living()
                    if (living.level() !== level || unit.summonedTeam != site.team) continue
                    val nearPlayer = allies.any { it.distanceToSqr(living) <= BaseLastStand.AURA_RANGE * BaseLastStand.AURA_RANGE }
                    if (nearPlayer && (living.getEffect(MobEffects.SPEED)?.duration ?: 0) <= SPEED_TICKS / 2) {
                        living.addEffect(MobEffectInstance(MobEffects.SPEED, SPEED_TICKS, 0, false, true))
                    }
                    if (nearPlayer || (outpost && Targeting.distanceToBox(origin, living.boundingBox) <= MatchRules.DIFFUSION_RANGE)) {
                        covered.add(living.id)
                    }
                }
            }
        }
        for (unit in units) {
            val living = unit.living()
            val effect = living.getEffect(MobEffects.RESISTANCE)
            if (living.id in covered) {
                if ((effect?.duration ?: 0) <= RESISTANCE_TICKS / 2) {
                    living.addEffect(MobEffectInstance(MobEffects.RESISTANCE, RESISTANCE_TICKS, 0, false, true))
                }
            } else if (effect?.amplifier == 0 && effect.duration <= RESISTANCE_TICKS) {
                living.removeEffect(MobEffects.RESISTANCE)
            }
        }
    }
}
