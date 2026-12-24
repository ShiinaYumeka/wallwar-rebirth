package shina.wallwarRebirth.monster.ai

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.util.LandRandomPos
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ChargedProjectiles
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.SummonedPillager
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting

internal class PillagerAi(private val unit: SummonedPillager) {
    data class CombatArea(val center: Vec3, val range: Double) {
        fun contains(point: Vec3): Boolean = point.distanceToSqr(center) <= range * range
    }

    private enum class Movement { RETREAT, APPROACH }

    private var requestedTarget: LivingEntity? = null
    private var charging = false
    private var shotDelay = 0
    private var retreatCooldown = 0
    private var movement: Movement? = null
    private val travel = SummonMovement(unit)

    fun engage(target: LivingEntity) {
        requestedTarget = target
    }

    fun tick(level: ServerLevel) {
        requestedTarget = null
        unit.mind.tickCombat(level)
        if (retreatCooldown > 0) retreatCooldown--
        if (!unit.isAlive || !unit.mainHandItem.`is`(Items.CROSSBOW)) {
            cancelCharge()
            shotDelay = 0
            stopMoving()
            return
        }

        if (shotDelay > 0) shotDelay--
        val target = requestedTarget?.takeIf { unit.target === it && isEnemy(it) }
        if (target != null) fire(level, target)

        val canRetreat = retreatCooldown == 0 || movement == Movement.RETREAT
        val threat = if (canRetreat) nearbyThreat(level, target) else null
        val distance = threat?.let { unit.distanceToSqr(it) } ?: Double.POSITIVE_INFINITY
        val tooClose = distance <= RETREAT_RANGE_SQR
        val safeToReload = distance >= RELOAD_RANGE_SQR
        if (retreatCooldown > 0) {
            advanceCharge(target != null && inFiringRange(target) && unit.sensing.hasLineOfSight(target))
        } else if (tooClose) {
            cancelCharge()
        } else {
            advanceCharge(safeToReload)
        }

        if (target == null) {
            stopMoving()
            return
        }
        unit.lookControl.setLookAt(target, 30f, 30f)
        if (!unit.mind.canMoveForCombat()) return
        val area = unit.mind.combatArea(level)
        val loaded = CrossbowItem.isCharged(unit.mainHandItem)
        val needsSpace = !safeToReload && (movement == Movement.RETREAT || !loaded && !charging)
        if (threat != null && (tooClose || needsSpace) && !travel.failed(Movement.RETREAT to threat.uuid, RETREAT_ATTEMPTS)) {
            if (movement != Movement.RETREAT || retreatCooldown == 0) {
                retreatCooldown = MatchRules.PILLAGER_RETREAT_COOLDOWN_TICKS
                cancelCharge()
            }
            move(Movement.RETREAT, threat, area, speed = 1.15) { retreatPath(level, threat, area) }
        } else if (!inFiringRange(target) || !unit.sensing.hasLineOfSight(target)) {
            move(Movement.APPROACH, target, area, speed = if (charging) 0.7 else 1.0) { approachPath(level, target, area) }
        } else {
            stopMoving()
        }
    }

    fun fire(level: ServerLevel, target: LivingEntity) {
        val crossbow = unit.mainHandItem
        if (shotDelay > 0) return
        if (Match.frozen(level) || !unit.isAlive || !crossbow.`is`(Items.CROSSBOW) || !CrossbowItem.isCharged(crossbow)) return
        if (!isEnemy(target) || !inFiringRange(target) || !unit.sensing.hasLineOfSight(target)) return
        if (unit.mind.shoot(level, target)) crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
    }

    fun save(output: ValueOutput) {
        if (shotDelay > 0) output.putInt("CrossbowShotDelay", shotDelay)
        if (retreatCooldown > 0) output.putInt("RetreatCooldown", retreatCooldown)
    }

    fun load(input: ValueInput) {
        retreatCooldown = input.getIntOr("RetreatCooldown", 0).coerceIn(0, MatchRules.PILLAGER_RETREAT_COOLDOWN_TICKS)
        shotDelay = if (CrossbowItem.isCharged(unit.mainHandItem)) {
            input.getIntOr("CrossbowShotDelay", 0).coerceIn(0, MAX_SHOT_DELAY)
        } else 0
    }

    fun cancelCharge() {
        if (!charging) return
        if (unit.isUsingItem && unit.useItem.`is`(Items.CROSSBOW)) unit.stopUsingItem()
        charging = false
        unit.setChargingCrossbow(false)
    }

    private fun advanceCharge(canStart: Boolean) {
        val crossbow = unit.mainHandItem
        if (charging) {
            if (!unit.isUsingItem || unit.useItem !== crossbow) {
                cancelCharge()
            } else if (unit.ticksUsingItem >= CrossbowItem.getChargeDuration(crossbow, unit)) {
                unit.releaseUsingItem()
                if (CrossbowItem.isCharged(crossbow)) {
                    shotDelay = MIN_SHOT_DELAY + unit.random.nextInt(MAX_SHOT_DELAY - MIN_SHOT_DELAY + 1)
                }
                cancelCharge()
            }
            return
        }
        if (!canStart || unit.isUsingItem || CrossbowItem.isCharged(crossbow)) return
        unit.startUsingItem(InteractionHand.MAIN_HAND)
        charging = unit.isUsingItem
        unit.setChargingCrossbow(charging)
    }

    private fun isEnemy(target: LivingEntity): Boolean {
        if (target === unit || !target.isAlive || target.isRemoved || target.level() !== unit.level() ||
            !unit.mind.canKeepFocus(target)
        ) return false
        return when (target) {
            is ServerPlayer -> Targeting.canTargetPlayer(target) && Targeting.hostile(unit.summonedTeam, target.team?.name.orEmpty())
            is HiveBee -> target.hostileTo(unit.summonedTeam)
            is SummonedUnit -> Targeting.hostile(unit.summonedTeam, target.summonedTeam)
            else -> false
        }
    }

    private fun inFiringRange(target: LivingEntity): Boolean = unit.distanceToSqr(target) <= SHOT_RANGE_SQR

    private fun nearbyThreat(level: ServerLevel, target: LivingEntity?): LivingEntity? {
        val nearby = level.getEntitiesOfClass(LivingEntity::class.java, unit.boundingBox.inflate(MatchRules.PILLAGER_RELOAD_RANGE), ::isEnemy)
        var nearest = target?.takeIf { unit.distanceToSqr(it) < RELOAD_RANGE_SQR }
        var distance = nearest?.let { unit.distanceToSqr(it) } ?: RELOAD_RANGE_SQR
        for (other in nearby) {
            val closer = unit.distanceToSqr(other)
            if (closer >= distance) continue
            nearest = other
            distance = closer
        }
        return nearest
    }

    private fun move(kind: Movement, target: LivingEntity, area: CombatArea?, speed: Double, findPath: () -> Path?) {
        movement = kind
        travel.move(kind to target.uuid, target.position(), speed, urgent = true, accept = travel::useful, validate = { path ->
            staysInArea(path, area) && (kind != Movement.RETREAT || safeRetreat(path, target))
        }, search = findPath)
    }

    private fun stopMoving() {
        travel.stop()
        movement = null
    }

    private fun safeRetreat(path: Path, threat: LivingEntity): Boolean {
        val from = threat.position()
        val minDistance = (unit.distanceTo(threat) - 0.75).coerceIn(0.0, MatchRules.PILLAGER_RETREAT_RANGE)
        return path.canReach() && (path.nextNodeIndex until path.nodeCount).all { index ->
            Vec3.atBottomCenterOf(path.getNodePos(index)).distanceToSqr(from) >= minDistance * minDistance
        }
    }

    private fun retreatPath(level: ServerLevel, threat: LivingEntity, area: CombatArea?): Path? {
        val from = threat.position()
        val away = awayFrom(threat)
        val stands = LinkedHashSet<BlockPos>()
        for (angle in RETREAT_ANGLES) {
            val goal = from.add(away.yRot(angle).scale(PREFERRED_FIRING_DISTANCE))
            val feet = standingPoint(level, BlockPos.containing(goal.x, unit.y, goal.z)) ?: continue
            val point = Vec3.atBottomCenterOf(feet)
            if (area?.contains(point) != false && point.distanceToSqr(from) > unit.distanceToSqr(threat)) stands.add(feet)
        }
        repeat(2) {
            val goal = LandRandomPos.getPosAway(unit, 8, 4, from) ?: return@repeat
            if (goal.distanceTo(from) < unit.distanceTo(threat) + 1.0 || area?.contains(goal) == false) return@repeat
            standingPoint(level, BlockPos.containing(goal))?.let(stands::add)
        }
        stands.remove(travel.rejectedTarget)
        return StandingTargets.path(unit, stands)
    }

    private fun approachPath(level: ServerLevel, target: LivingEntity, area: CombatArea?): Path? {
        val around = awayFrom(target)
        val eyes = target.eyePosition
        val stands = LinkedHashSet<BlockPos>()
        for (angle in APPROACH_ANGLES) {
            val goal = target.position().add(around.yRot(angle).scale(PREFERRED_FIRING_DISTANCE))
            val feet = standingPoint(level, BlockPos.containing(goal)) ?: continue
            val point = Vec3.atBottomCenterOf(feet)
            if (point.distanceToSqr(target.position()) > SHOT_RANGE_SQR || area?.contains(point) == false) continue
            val view = level.clip(ClipContext(point.add(0.0, unit.eyeHeight.toDouble(), 0.0), eyes, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, unit))
            if (view.type != HitResult.Type.MISS) continue
            stands.add(feet)
        }
        stands.remove(travel.rejectedTarget)
        if (stands.isNotEmpty() && travel.failures % 3 != 2) return StandingTargets.path(unit, stands)
        return unit.navigation.createPath(target, 0)?.takeIf { path ->
            path.nodeCount > 0 &&
                Vec3.atBottomCenterOf(path.getNodePos(path.nodeCount - 1)).distanceToSqr(target.position()) < unit.distanceToSqr(target)
        }
    }

    private fun staysInArea(path: Path, area: CombatArea?): Boolean =
        area == null || (path.nextNodeIndex until path.nodeCount).all { area.contains(Vec3.atBottomCenterOf(path.getNodePos(it))) }

    private fun awayFrom(other: LivingEntity): Vec3 {
        val line = unit.position().subtract(other.position()).multiply(1.0, 0.0, 1.0)
        return if (line.lengthSqr() > 0.001) line.normalize() else Vec3(1.0, 0.0, 0.0)
    }

    private fun standingPoint(level: ServerLevel, base: BlockPos): BlockPos? {
        if (!level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(base.x), SectionPos.blockToSectionCoord(base.z))) return null
        for (dy in HEIGHT_OFFSETS) {
            val feet = base.above(dy)
            if (!level.loadedAndEntityCanStandOn(feet.below(), unit) || !level.getFluidState(feet).isEmpty) continue
            val box = unit.boundingBox.move(Vec3.atBottomCenterOf(feet).subtract(unit.position()))
            if (!level.getBlockCollisions(unit, box).iterator().hasNext()) return feet
        }
        return null
    }

    private companion object {
        const val RETREAT_RANGE_SQR = MatchRules.PILLAGER_RETREAT_RANGE * MatchRules.PILLAGER_RETREAT_RANGE
        const val RELOAD_RANGE_SQR = MatchRules.PILLAGER_RELOAD_RANGE * MatchRules.PILLAGER_RELOAD_RANGE
        const val SHOT_RANGE_SQR = MatchRules.PILLAGER_SHOT_RANGE * MatchRules.PILLAGER_SHOT_RANGE
        const val PREFERRED_FIRING_DISTANCE = 6.75
        const val RETREAT_ATTEMPTS = 2
        const val MIN_SHOT_DELAY = 20
        const val MAX_SHOT_DELAY = 39
        val RETREAT_ANGLES = floatArrayOf(0f, 0.7f, -0.7f, 1.2f, -1.2f)
        val APPROACH_ANGLES = floatArrayOf(0f, 0.7f, -0.7f, 1.55f, -1.55f, 3.14f)
        val HEIGHT_OFFSETS = intArrayOf(0, 1, -1, 2, -2)
    }
}
