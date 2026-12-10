package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.building.BrewRecipe
import shina.wallwarRebirth.building.BrewedSplash
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import xyz.nucleoid.packettweaker.PacketContext

class SummonedWitch(type: EntityType<out SummonedWitch>, level: Level) :
    Monster(type, level), PolymerEntity, SummonedUnit {
    override var kindId = Monsters.WITCH.id
    override var summonedTeam = ""
    override val mind = SummonedBrain(this, this)
    private var throwCooldown = 0
    private var selfHealCooldown = 0

    init {
        SummonedGear.applyStats(this, Monsters.WITCH, fill = true)
        SummonedGear.apply(this, this)
        setPersistenceRequired()
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.WITCH

    override fun registerGoals() {
        goalSelector.addGoal(0, FloatGoal(this))
    }

    override fun removeWhenFarAway(distance: Double) = false

    override fun wantsToPickUp(level: ServerLevel, stack: ItemStack) = false

    override fun getBaseExperienceReward(level: ServerLevel) = 0

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        val hurt = super.hurtServer(level, source, amount)
        if (hurt && amount > 0f) mind.onDamaged(level, source)
        return hurt
    }

    override fun customServerAiStep(level: ServerLevel) {
        if (!AgricultureWork.active(level, blockPosition())) {
            navigation.stop()
            return
        }
        super.customServerAiStep(level)
        mind.tickCombat(level)
        if (selfHealCooldown > 0) selfHealCooldown--
        if (throwCooldown > 0) throwCooldown--
        if (selfHealCooldown == 0 && (health <= maxHealth * 0.5f || isOnFire)) {
            if (isOnFire) addEffect(MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100))
            heal(6f)
            selfHealCooldown = 200
        }
        if (throwCooldown > 0 || (tickCount + id) % 10 != 0) return
        val pursuer = mind.witchRetreatTarget()
        val threat = pursuer ?: target?.takeIf(mind::canKeepFocus)
        val ally = level.getEntitiesOfClass(LivingEntity::class.java, boundingBox.inflate(POTION_RANGE)) {
            it is SummonedUnit && it !== this && it.summonedTeam == summonedTeam &&
                it.isAlive && it.health < it.maxHealth && withinThrowRange(it)
        }.minWithOrNull(compareByDescending<LivingEntity> { it.maxHealth - it.health }.thenBy { distanceToSqr(it) })
        if (ally != null) {
            val recipe = if (ally.maxHealth - ally.health >= 8f || ally.hasEffect(MobEffects.REGENERATION)) {
                BrewRecipe.HEALING
            } else {
                BrewRecipe.REGENERATION
            }
            throwPotion(level, ally, recipe)
        } else if (threat != null && withinThrowRange(threat)) {
            throwPotion(level, threat, attackPotion(threat))
        } else if (pursuer == null && threat != null && navigation.isDone && mind.canMoveForCombat()) {
            val area = mind.combatArea(level)
            if (area == null || area.contains(threat.position())) navigation.moveTo(threat, 1.0)
        }
    }

    private fun attackPotion(threat: LivingEntity): BrewRecipe {
        val distance = distanceToSqr(threat)
        val needsSlowness = !threat.hasEffect(MobEffects.SLOWNESS)
        val needsWeakness = !threat.hasEffect(MobEffects.WEAKNESS)
        return when {
            distance >= 36.0 && needsSlowness -> BrewRecipe.SLOWNESS
            distance <= 16.0 && needsWeakness -> BrewRecipe.WEAKNESS
            !threat.hasEffect(MobEffects.POISON) -> BrewRecipe.POISON
            needsSlowness -> BrewRecipe.SLOWNESS
            needsWeakness -> BrewRecipe.WEAKNESS
            else -> BrewRecipe.HARMING
        }
    }

    private fun withinThrowRange(target: LivingEntity): Boolean =
        Targeting.distanceToBox(eyePosition, target.boundingBox) <= POTION_RANGE && sensing.hasLineOfSight(target)

    private fun throwPotion(level: ServerLevel, target: LivingEntity, recipe: BrewRecipe) {
        lookControl.setLookAt(target)
        val aim = target.position().add(target.deltaMovement.x, 0.0, target.deltaMovement.z)
        BrewedSplash.throwAt(level, this, aim.add(0.0, target.eyeY - target.y - 1.1, 0.0), recipe)
        playSound(SoundEvents.WITCH_THROW, 1f, 1f)
        throwCooldown = MatchRules.WITCH_POTION_COOLDOWN_TICKS
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        mind.save(output)
        output.putInt("ThrowCooldown", throwCooldown)
        output.putInt("SelfHealCooldown", selfHealCooldown)
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        mind.load(input)
        SummonedGear.apply(this, this)
        throwCooldown = input.getIntOr("ThrowCooldown", 0).coerceIn(0, MatchRules.WITCH_POTION_COOLDOWN_TICKS)
        selfHealCooldown = input.getIntOr("SelfHealCooldown", 0)
    }

    companion object {
        private const val POTION_RANGE = 10.0
    }
}
