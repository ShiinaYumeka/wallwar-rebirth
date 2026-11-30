package shina.wallwarRebirth.combat

import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import shina.wallwarRebirth.rules.MatchRules

object ArrowKnockback {
    @JvmStatic
    fun scale(strength: Double, source: DamageSource): Double =
        if (source.directEntity is AbstractArrow) strength * MatchRules.ARROW_KNOCKBACK_SCALE else strength
}
