package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.TowerArrow
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.ceil

internal class MinerDefense(private val miner: SummonedMiner) {
    private var comboPlayer: UUID? = null
    private var comboHits = 0
    private var lastHitAt = 0
    private var guardReadyAt = 0
    private var suppressKnockbackAt = Int.MIN_VALUE
    private var coverReadyAt = 0
    private var breakaway: Breakaway? = null
    private var attackReadyAt = 0
    private var counterYaw = 0f
    private var faceUntil = 0
    private var travelYaw: Float? = null

    val breakingAway: Boolean get() = breakaway != null
    val suppressesKnockback: Boolean get() = suppressKnockbackAt == miner.tickCount

    fun prepareBreakaway(level: ServerLevel, source: DamageSource, amount: Float): ServerPlayer? {
        val attacker = meleePlayer(source) ?: return null
        val now = miner.tickCount
        if (amount <= 0f || now < guardReadyAt || miner.invulnerableTime > 10 || miner.isInvulnerableTo(level, source)) return null
        if (comboPlayer != attacker.uuid || comboHits < COMBO_HITS || now - lastHitAt > COMBO_GAP) return null
        // Both the damage handler and the attacker's follow-up run in this entity tick.
        suppressKnockbackAt = now
        return attacker
    }

    fun cancelKnockbackSuppression() {
        suppressKnockbackAt = Int.MIN_VALUE
    }

    fun afterHit(level: ServerLevel, source: DamageSource, breakawayFrom: ServerPlayer?) {
        if (breakawayFrom != null) {
            comboHits = 0
            guardReadyAt = miner.tickCount + GUARD_COOLDOWN
            level.playSound(null, miner, SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE, 1f, 1f)
            startBreakaway(level, breakawayFrom)
        } else {
            val attacker = meleePlayer(source)
            if (attacker != null) recordMeleeHit(attacker)
        }
        val arrow = source.directEntity as? AbstractArrow ?: return
        placeCover(level, arrow, source)
    }

    private fun recordMeleeHit(attacker: ServerPlayer) {
        val now = miner.tickCount
        comboHits = if (comboPlayer == attacker.uuid && now - lastHitAt <= COMBO_GAP) comboHits + 1 else 1
        comboPlayer = attacker.uuid
        lastHitAt = now
    }

    private fun meleePlayer(source: DamageSource): ServerPlayer? {
        val player = source.entity as? ServerPlayer ?: return null
        return player.takeIf { source.directEntity === it && isEnemy(it) }
    }

    private fun isEnemy(target: LivingEntity): Boolean {
        if (target === miner || !target.isAlive || target.isRemoved || target.level() !== miner.level()) return false
        return when (target) {
            is ServerPlayer -> Targeting.canTargetPlayer(target) && Targeting.hostile(miner.summonedTeam, target.team?.name.orEmpty())
            is HiveBee -> target.hostileTo(miner.summonedTeam)
            is SummonedUnit -> Targeting.hostile(miner.summonedTeam, target.summonedTeam)
            else -> false
        }
    }

    private fun startBreakaway(level: ServerLevel, player: ServerPlayer) {
        val from = miner.position()
        val toward = player.position().subtract(from).multiply(1.0, 0.0, 1.0)
        val direction = if (toward.horizontalDistanceSqr() > 0.01) toward.normalize()
            else player.lookAngle.multiply(-1.0, 0.0, -1.0).normalize()
        if (direction.horizontalDistanceSqr() < 0.01) return
        val length = (toward.horizontalDistance() + WALK_PAST_PLAYER).coerceAtMost(MAX_WALK_DISTANCE)
        val goal = from.add(direction.scale(length))
        if (!walkClear(level, from, goal)) return
        miner.navigation.stop()
        miner.target = null
        faceUntil = 0
        breakaway = Breakaway(player, from, direction, goal, miner.tickCount + BREAKAWAY_TIMEOUT)
    }

    private fun walkClear(level: ServerLevel, from: Vec3, goal: Vec3): Boolean {
        val delta = goal.subtract(from)
        val steps = ceil(delta.horizontalDistance() / 0.4).toInt()
        for (step in 1..steps) {
            val offset = delta.scale(step.toDouble() / steps)
            val cell = BlockPos.containing(from.add(offset))
            if (!loaded(level, cell) || !level.worldBorder.isWithinBounds(cell) ||
                level.getBlockCollisions(miner, miner.boundingBox.move(offset)).iterator().hasNext()
            ) return false
        }
        val floor = BlockPos.containing(goal).below()
        return !miner.onGround() || level.loadedAndEntityCanStandOn(floor, miner)
    }

    fun tickBreakaway(level: ServerLevel): Boolean {
        val walk = breakaway ?: return false
        val position = miner.position()
        val pastPlayer = position.subtract(walk.player.position()).dot(walk.direction) >= PASS_CLEARANCE &&
            position.subtract(walk.origin).dot(walk.direction) >= PASS_CLEARANCE
        if (isEnemy(walk.player) && pastPlayer) {
            endBreakaway()
            if (canStrike(walk.player)) strike(level, walk.player, afterPass = true)
            return false
        }
        if (!isEnemy(walk.player) || miner.tickCount >= walk.endsAt ||
            walk.goal.subtract(position).dot(walk.direction) <= 0.15
        ) {
            endBreakaway()
            return false
        }
        miner.moveControl.setWantedPosition(walk.goal.x, walk.goal.y, walk.goal.z, MatchRules.MINER_BREAKAWAY_SPEED)
        return true
    }

    fun endBreakaway() {
        if (!breakingAway) return
        breakaway = null
        miner.moveControl.setWantedPosition(miner.x, miner.y, miner.z, 0.0)
        miner.mind.refreshMinerRetreatPath()
    }

    fun counterNearby(level: ServerLevel) {
        if (miner.tickCount < attackReadyAt) return
        val nearby = level.getEntitiesOfClass(LivingEntity::class.java, miner.boundingBox.inflate(COUNTER_REACH), ::isEnemy)
        val target = nearby.asSequence()
            .sortedBy { Targeting.distanceToBox(miner.eyePosition, it.boundingBox) }
            .firstOrNull(::canStrike) ?: return
        strike(level, target, afterPass = false)
    }

    private fun canStrike(target: LivingEntity): Boolean =
        isEnemy(target) && Targeting.distanceToBox(miner.eyePosition, target.boundingBox) <= COUNTER_REACH &&
            miner.hasLineOfSight(target)

    private fun strike(level: ServerLevel, target: LivingEntity, afterPass: Boolean) {
        attackReadyAt = miner.tickCount + MatchRules.TICKS_PER_SECOND
        faceCounter(target)
        val hit = miner.doHurtTarget(level, target)
        miner.swing(InteractionHand.MAIN_HAND)
        if (afterPass && hit) {
            target.knockback(COUNTER_KNOCKBACK, miner.x - target.x, miner.z - target.z)
            target.hurtMarked = true
        }
    }

    private fun faceCounter(target: LivingEntity) {
        counterYaw = yawFor(target.position().subtract(miner.position()))
        faceUntil = miner.tickCount + COUNTER_FACE_TICKS
        applyCounterFacing()
    }

    fun restoreTravelFacing() {
        travelYaw?.let(::face)
        travelYaw = null
    }

    fun applyCounterFacing() {
        if (breakingAway || miner.tickCount >= faceUntil) return
        if (travelYaw == null) travelYaw = miner.yRot
        face(counterYaw)
    }

    private fun face(yaw: Float) {
        miner.yRot = yaw
        miner.yHeadRot = yaw
        miner.yBodyRot = yaw
    }

    private fun yawFor(direction: Vec3): Float = (Math.toDegrees(atan2(direction.z, direction.x)) - 90.0).toFloat()

    private fun placeCover(level: ServerLevel, arrow: AbstractArrow, source: DamageSource) {
        val now = miner.tickCount
        val shooter = source.entity?.takeUnless { it === arrow }
        val team = when (arrow) {
            is TowerArrow -> arrow.towerTeam
            is SummonArrow -> arrow.ownerTeam
            else -> shooter?.team?.name.orEmpty()
        }
        if (team.isNotEmpty() && !Targeting.hostile(miner.summonedTeam, team)) return
        if (shooter is ServerPlayer && !Targeting.canTargetPlayer(shooter)) return

        val incoming = arrow.deltaMovement.multiply(-1.0, 0.0, -1.0)
        val direction = if (incoming.horizontalDistanceSqr() >= 0.01) incoming.normalize()
            else shooter?.position()?.subtract(miner.position())?.multiply(1.0, 0.0, 1.0)?.normalize() ?: return
        if (direction.horizontalDistanceSqr() < 0.01) return
        if (now < coverReadyAt) {
            miner.mind.evadeMinerArrow(direction.scale(-1.0))
            return
        }
        if (shooter != null && miner.distanceToSqr(shooter) < ARROW_MIN_RANGE * ARROW_MIN_RANGE) return
        if (shooter == null && arrow.tickCount < MIN_ARROW_FLIGHT_TICKS) return
        coverReadyAt = now + COVER_COOLDOWN
        for (reach in COVER_DISTANCE) {
            val feet = BlockPos.containing(miner.position().add(direction.scale(reach)))
            val height = coverHeight(arrow, shooter, feet)
            val column = List(height) { dy -> feet.above(dy) }
            if (!level.loadedAndEntityCanStandOn(feet.below(), miner) || !column.all { coverCell(level, it) }) continue
            val planks = Blocks.OAK_PLANKS.defaultBlockState()
            if (!level.setBlockAndUpdate(feet, planks)) continue
            for (pos in column.drop(1)) level.setBlockAndUpdate(pos, planks)
            level.playSound(null, feet, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 0.8f)
            miner.mind.refreshMinerRetreatPath()
            return
        }
    }

    private fun coverHeight(arrow: AbstractArrow, shooter: Entity?, feet: BlockPos): Int {
        val arrowSlope = -arrow.deltaMovement.y / arrow.deltaMovement.horizontalDistance().coerceAtLeast(0.1)
        val shooterSlope = if (shooter == null) 0.0 else {
            val run = shooter.position().subtract(miner.position()).horizontalDistance().coerceAtLeast(0.5)
            (shooter.eyeY - miner.eyeY) / run
        }
        val rise = maxOf(0.0, arrowSlope, shooterSlope)
        val run = Vec3.atBottomCenterOf(feet).subtract(miner.position()).horizontalDistance()
        return ceil(miner.eyeY - feet.y + rise * run).toInt().coerceIn(2, MAX_COVER_HEIGHT)
    }

    private fun coverCell(level: ServerLevel, pos: BlockPos): Boolean =
        loaded(level, pos) && level.isInWorldBounds(pos) && level.worldBorder.isWithinBounds(pos) &&
            level.getBlockState(pos).isAir && !SiteCores.ownsBlock(level, pos) && !SiteCores.insideBuilding(level, pos) &&
            level.getEntities(miner, AABB(pos)) { it is LivingEntity }.isEmpty()

    private fun loaded(level: ServerLevel, pos: BlockPos): Boolean =
        level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(pos.x), SectionPos.blockToSectionCoord(pos.z))

    private data class Breakaway(
        val player: ServerPlayer,
        val origin: Vec3,
        val direction: Vec3,
        val goal: Vec3,
        val endsAt: Int,
    )

    private companion object {
        const val COMBO_HITS = 2
        const val COMBO_GAP = 27
        const val GUARD_COOLDOWN = 6 * MatchRules.TICKS_PER_SECOND
        const val BREAKAWAY_TIMEOUT = 24
        const val MAX_WALK_DISTANCE = 5.5
        const val WALK_PAST_PLAYER = 1.2
        const val PASS_CLEARANCE = 0.65
        const val COUNTER_REACH = 2.25
        const val COUNTER_KNOCKBACK = 0.65
        const val COUNTER_FACE_TICKS = 6
        const val ARROW_MIN_RANGE = 5.0
        const val MIN_ARROW_FLIGHT_TICKS = 4
        const val MAX_COVER_HEIGHT = 4
        const val COVER_COOLDOWN = 4 * MatchRules.TICKS_PER_SECOND
        val COVER_DISTANCE = listOf(2.0, 3.0)
    }
}
