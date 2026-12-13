package shina.wallwarRebirth.building

import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import shina.wallwarRebirth.monster.SummonedUnit

internal object BrewedPotionEffects {
    private val bypass = ThreadLocal<Pair<LivingEntity, MobEffectInstance>>()

    fun apply(target: LivingEntity, effect: MobEffectInstance, source: Entity?) {
        if (target.canBeAffected(effect)) {
            target.addEffect(effect, source)
            return
        }
        if (target !is SummonedUnit || (!effect.`is`(MobEffects.POISON) && !effect.`is`(MobEffects.REGENERATION))) return
        val previous = bypass.get()
        bypass.set(target to effect)
        try {
            target.addEffect(effect, source)
        } finally {
            if (previous == null) bypass.remove() else bypass.set(previous)
        }
    }

    @JvmStatic
    fun permits(target: LivingEntity, effect: MobEffectInstance): Boolean {
        val application = bypass.get() ?: return false
        return application.first === target && application.second === effect
    }
}
