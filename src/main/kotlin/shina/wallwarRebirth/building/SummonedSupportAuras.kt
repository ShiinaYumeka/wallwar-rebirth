package shina.wallwarRebirth.building

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import java.util.WeakHashMap

internal object SummonedSupportAuras {
    private const val RESISTANCE_TICKS = 40
    private const val SPEED_TICKS = 10
    private val auraEffects = WeakHashMap<LivingEntity, MobEffectInstance>()

    fun tick() {
        val sources = if (Match.isFight()) SiteCores.all().filter {
            BaseLastStand.active(it) || (it.buildingId == Buildings.PILLAGER.id && !it.reinforceTwo.isEmpty)
        } else emptyList()
        if (sources.isEmpty() && auraEffects.isEmpty()) return
        val units = SummonedUnits.all()
        if (units.isEmpty()) {
            auraEffects.clear()
            return
        }
        val covered = HashSet<Int>()
        if (sources.isNotEmpty()) {
            for (site in sources) {
                if (site.health <= 0 || site.team.isEmpty()) continue
                val outpost = site.buildingId == Buildings.PILLAGER.id && !site.reinforceTwo.isEmpty
                val lastStand = BaseLastStand.active(site)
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
                    val nearOutpost = outpost &&
                        Targeting.distanceToBox(origin, living.boundingBox) <= MatchRules.DIFFUSION_RANGE &&
                        unit.mind.holdingActive(level)
                    if (nearPlayer || nearOutpost) {
                        covered.add(living.id)
                    }
                }
            }
        }
        for (unit in units) {
            val living = unit.living()
            val effect = living.getEffect(MobEffects.RESISTANCE)
            // Potions can extend the active instance in place. Only remove resistance supplied by an aura.
            val fromAura = effect != null && effect === auraEffects[living] &&
                effect.amplifier == 0 && effect.duration in 0..RESISTANCE_TICKS
            if (living.id !in covered) {
                auraEffects.remove(living)
                if (fromAura) living.removeEffect(MobEffects.RESISTANCE)
            } else if (effect == null || (fromAura && effect.duration <= RESISTANCE_TICKS / 2)) {
                living.addEffect(MobEffectInstance(MobEffects.RESISTANCE, RESISTANCE_TICKS, 0, false, true))
                living.getEffect(MobEffects.RESISTANCE)?.let { auraEffects[living] = it }
            } else if (!fromAura) {
                auraEffects.remove(living)
            }
        }
    }
}
