package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.building.MinerCommandGui
import shina.wallwarRebirth.item.CommandItem
import shina.wallwarRebirth.match.Match
import xyz.nucleoid.packettweaker.PacketContext

class SummonedMiner(type: EntityType<out SummonedMiner>, level: Level) : Zombie(type, level), PolymerEntity, SummonedUnit {
    override var kindId: String = Monsters.MINER.id
    override var summonedTeam: String = ""
    override val mind: SummonedBrain = SummonedBrain(this, this)
    internal val defense = MinerDefense(this)

    init {
        SummonedGear.applyStats(this, Monsters.MINER, fill = true)
        SummonedGear.apply(this, this)
        setPersistenceRequired()
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.ZOMBIE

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
        super.remove(reason)
    }

    override fun mobInteract(player: Player, hand: InteractionHand): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS
        val world = level() as? ServerLevel ?: return InteractionResult.PASS
        if (player !is ServerPlayer || player.isSpectator || !isAlive ||
            summonedTeam.isEmpty() || player.team?.name != summonedTeam ||
            !AgricultureWork.active(world, blockPosition())
        ) return InteractionResult.PASS
        if (CommandItem.isCommand(player.getItemInHand(hand))) return InteractionResult.PASS
        MinerCommandGui(player, this).open()
        return InteractionResult.SUCCESS_SERVER
    }

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        val canDefend = !Match.frozen(level)
        val breakawayFrom = if (canDefend) defense.prepareBreakaway(level, source, amount) else null
        val hurt = super.hurtServer(level, source, amount)
        if (breakawayFrom != null && (!hurt || !isAlive)) defense.cancelKnockbackSuppression()
        if (hurt && amount > 0f) {
            mind.onDamaged(level, source)
            if (canDefend && isAlive) defense.afterHit(level, source, breakawayFrom)
        }
        return hurt
    }

    override fun doHurtTarget(level: ServerLevel, target: Entity): Boolean {
        val hit = super.doHurtTarget(level, target)
        if (hit) mind.noteExchange()
        return hit
    }

    override fun dropCustomDeathLoot(level: ServerLevel, source: DamageSource, recentlyHit: Boolean) {
        val carried = mind.carriedOre()
        if (carried <= 0) return
        spawnAtLocation(level, ItemStack(Items.IRON_INGOT, carried))
        spawnAtLocation(level, ItemStack(Items.COPPER_INGOT, carried))
    }

    override fun customServerAiStep(level: ServerLevel) {
        if (Match.frozen(level)) {
            defense.endBreakaway()
            return
        }
        super.customServerAiStep(level)
        if (!defense.tickBreakaway(level)) shina.wallwarRebirth.monster.ai.MinerZombieAi.tick(this, level)
    }

    override fun tick() {
        defense.restoreTravelFacing()
        super.tick()
        defense.applyCounterFacing()
    }

    override fun canCollideWith(entity: Entity): Boolean =
        !(defense.breakingAway && entity is ServerPlayer) && super.canCollideWith(entity)

    override fun isPushable(): Boolean = !defense.breakingAway && super.isPushable()

    override fun push(entity: Entity) {
        if (defense.breakingAway && entity is ServerPlayer) return
        super.push(entity)
    }

    override fun knockback(strength: Double, x: Double, z: Double) {
        if (!defense.suppressesKnockback) super.knockback(strength, x, z)
    }

    override fun addAdditionalSaveData(output: net.minecraft.world.level.storage.ValueOutput) {
        super.addAdditionalSaveData(output)
        mind.save(output)
    }

    override fun readAdditionalSaveData(input: net.minecraft.world.level.storage.ValueInput) {
        super.readAdditionalSaveData(input)
        mind.load(input)
        SummonedGear.apply(this, this)
    }
}
