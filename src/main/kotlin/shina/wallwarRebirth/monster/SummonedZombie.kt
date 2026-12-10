package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal
import net.minecraft.world.entity.monster.zombie.Zombie
import shina.wallwarRebirth.match.Match
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import shina.wallwarRebirth.profession.EdgarZombies
import shina.wallwarRebirth.rules.MatchRules
import java.util.UUID
import xyz.nucleoid.packettweaker.PacketContext

class SummonedZombie(type: EntityType<out SummonedZombie>, level: Level) : Zombie(type, level), PolymerEntity, SummonedUnit {
    override var kindId: String = Monsters.ZOMBIE.id
    override var summonedTeam: String = ""
    override val mind: SummonedBrain = SummonedBrain(this, this)
    internal var buildingDamageBonus = 0
        private set
    internal var skillOwner: UUID? = null

    init {
        SummonedGear.applyStats(this, Monsters.ZOMBIE, fill = true)
        SummonedGear.apply(this, this)
        setPersistenceRequired()
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> =
        if (buildingDamageBonus > 0) EntityType.ZOMBIE_VILLAGER else EntityType.ZOMBIE

    internal fun applyEdgarVariant(fill: Boolean) {
        buildingDamageBonus = MatchRules.EDGAR_ZOMBIE_BUILDING_BONUS
        getAttribute(Attributes.MAX_HEALTH)?.baseValue = MatchRules.EDGAR_ZOMBIE_HEALTH
        getAttribute(Attributes.ATTACK_DAMAGE)?.baseValue = MatchRules.ZOMBIE_ATTACK + MatchRules.EDGAR_ZOMBIE_ATTACK_BONUS
        health = if (fill) maxHealth else health.coerceAtMost(maxHealth)
    }

    override fun registerGoals() {
        goalSelector.addGoal(1, FloatGoal(this))
        goalSelector.addGoal(2, MeleeAttackGoal(this, 1.0, false))
    }

    override fun isSunSensitive(): Boolean = true

    override fun convertsInWater(): Boolean = false

    override fun removeWhenFarAway(distance: Double): Boolean = false

    override fun getBaseExperienceReward(level: ServerLevel): Int = 0

    override fun wantsToPickUp(level: ServerLevel, stack: ItemStack): Boolean = false

    override fun remove(reason: RemovalReason) {
        SummonedUnits.remove(this)
        if (reason.shouldDestroy()) EdgarZombies.forget(this)
        super.remove(reason)
    }

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        val hurt = super.hurtServer(level, source, amount)
        if (hurt && amount > 0f) mind.onDamaged(level, source)
        return hurt
    }

    override fun doHurtTarget(level: ServerLevel, target: Entity): Boolean {
        val hit = super.doHurtTarget(level, target)
        if (hit) mind.noteExchange()
        return hit
    }

    override fun dropCustomDeathLoot(level: ServerLevel, source: DamageSource, recentlyHit: Boolean) {}

    override fun customServerAiStep(level: ServerLevel) {
        if (Match.frozen(level)) return
        super.customServerAiStep(level)
        shina.wallwarRebirth.monster.ai.ZombieAi.tick(this, level)
    }

    override fun addAdditionalSaveData(output: net.minecraft.world.level.storage.ValueOutput) {
        super.addAdditionalSaveData(output)
        mind.save(output)
        output.putInt("BuildingDamageBonus", buildingDamageBonus)
        skillOwner?.let { output.store("SkillOwner", net.minecraft.core.UUIDUtil.CODEC, it) }
    }

    override fun readAdditionalSaveData(input: net.minecraft.world.level.storage.ValueInput) {
        super.readAdditionalSaveData(input)
        mind.load(input)
        skillOwner = input.read("SkillOwner", net.minecraft.core.UUIDUtil.CODEC).orElse(null)
        if (skillOwner != null || input.getIntOr("BuildingDamageBonus", 0) > 0) applyEdgarVariant(fill = false)
        SummonedGear.apply(this, this)
    }
}
