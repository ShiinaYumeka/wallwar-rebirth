package shina.wallwarRebirth.monster.navigation

import shina.wallwarRebirth.world.ArenaBridges
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Drives multi-segment waypoint navigation for long-distance summon calls and work routes.
 * Avoids vanilla FOLLOW_RANGE truncation and performs lateral detours when blocked.
 */
internal class LongRangeTravel(
    private val mob: Mob,
    private val movement: SummonMovement,
) {
    private var currentAction: Any? = null
    private var currentBank: BlockPos? = null
    private var closestDist: Double = Double.POSITIVE_INFINITY
    private var stalledSteps: Int = 0
    private var lastObservedFailures: Int = 0
    private var detourSide: Double = 1.0

    fun reset() {
        currentAction = null
        currentBank = null
        closestDist = Double.POSITIVE_INFINITY
        stalledSteps = 0
        lastObservedFailures = 0
        movement.stop()
    }

    fun isStalled(action: Any, maxStalls: Int): Boolean =
        currentAction == action && stalledSteps >= maxStalls

    fun travelTo(
        action: Any,
        level: ServerLevel,
        goal: BlockPos,
        reach: Double,
        speed: Double,
        urgent: Boolean = true,
        partialFloor: Boolean = false,
        approachParts: List<BlockPos>? = null,
        arrived: () -> Boolean,
    ) {
        if (currentAction != action) {
            currentAction = action
            currentBank = ArenaBridges.waypoint(level, mob.blockPosition(), goal)
            closestDist = Double.POSITIVE_INFINITY
            stalledSteps = 0
            lastObservedFailures = 0
            detourSide = if (mob.random.nextBoolean()) 1.0 else -1.0
            movement.stop()
        }
        val failedNow = movement.failures > lastObservedFailures
        if (failedNow) {
            stalledSteps += movement.failures - lastObservedFailures
            detourSide = -detourSide
        }
        lastObservedFailures = movement.failures

        val existingBank = currentBank
        if (failedNow) {
            val nextBank = ArenaBridges.waypoint(level, mob.blockPosition(), goal)
            if (nextBank != existingBank) {
                currentBank = nextBank
                closestDist = Double.POSITIVE_INFINITY
            }
        } else if (existingBank == null) {
            if (!movement.isMoving() || (mob.tickCount + mob.id) % 10 == 0) {
                val nextBank = ArenaBridges.waypoint(level, mob.blockPosition(), goal)
                if (nextBank != null) {
                    currentBank = nextBank
                    closestDist = Double.POSITIVE_INFINITY
                }
            }
        } else {
            val arrivedAtBank = mob.position().distanceToSqr(Vec3.atCenterOf(existingBank)) <= WAYPOINT_ARRIVE_SQR
            if (arrivedAtBank) {
                val nextBank = ArenaBridges.waypoint(level, mob.blockPosition(), goal)
                if (nextBank != existingBank) {
                    currentBank = nextBank
                    closestDist = Double.POSITIVE_INFINITY
                }
            } else if ((mob.tickCount + mob.id) % 20 == 0) {
                if (ArenaBridges.waypoint(level, mob.blockPosition(), goal) == null) {
                    currentBank = null
                    closestDist = Double.POSITIVE_INFINITY
                }
            }
        }

        val bank = currentBank
        val target = bank ?: goal
        val goalVec = Vec3.atCenterOf(target)
        val dist = mob.position().distanceTo(goalVec)
        if (dist + PROGRESS_EPSILON < closestDist) {
            closestDist = dist
            stalledSteps = 0
        }

        if (bank != null && dist <= DIRECT_RANGE) {
            movement.move(
                action = action,
                goal = goalVec,
                speed = speed,
                urgent = urgent,
                refreshDistance = BANK_REFRESH_DISTANCE,
                accept = movement::useful,
            ) {
                val stand = StandingTargets.at(level, mob, bank) ?: bank
                mob.navigation.createPath(stand, 1)
                    ?: StandingTargets.approach(level, mob, bank, 2.5, movement.rejectedTarget)
            }
            return
        }
        if (dist <= DIRECT_RANGE) {
            val parts = approachParts ?: listOf(goal)
            movement.move(
                action = action,
                goal = goalVec,
                speed = speed,
                urgent = urgent,
                accept = movement::useful,
                arrived = arrived,
            ) {
                if (stalledSteps > 0 && stalledSteps % 2 == 1) {
                    detourPath(level, goalVec)?.let { return@move it }
                }
                val stands = StandingTargets.interaction(level, mob, parts, reach, movement.rejectedTarget, partialFloor)
                StandingTargets.path(mob, stands)
                    ?: StandingTargets.approach(level, mob, goal, reach + 1.5, movement.rejectedTarget, partialFloor)
                    ?: mob.navigation.createPath(goal, 1)
            }
            return
        }

        // Long-distance waypoint mode: move in segments so vanilla FOLLOW_RANGE never truncates the trip.
        movement.move(
            action = action,
            goal = goalVec,
            speed = speed,
            urgent = urgent,
            refreshDistance = WAYPOINT_REFRESH_DISTANCE,
            accept = movement::useful,
            arrived = null,
        ) {
            if (stalledSteps > 0 && stalledSteps % 2 == 1) {
                detourPath(level, goalVec)?.let { return@move it }
            }
            waypointPath(level, goalVec, target)
                ?: detourPath(level, goalVec)
                ?: mob.navigation.createPath(target, 1)
        }
    }

    private fun waypointPath(level: ServerLevel, goalVec: Vec3, goal: BlockPos): Path? {
        val origin = mob.position()
        val delta = goalVec.subtract(origin).multiply(1.0, 0.0, 1.0)
        val horiz = delta.horizontalDistance()
        if (horiz < 1.0) return mob.navigation.createPath(goal, 1)
        val forward = delta.scale(1.0 / horiz)
        val stands = LinkedHashSet<BlockPos>()
        for (step in WAYPOINT_STEPS) {
            val length = minOf(step, horiz)
            for (angle in FORWARD_ANGLES) {
                val dir = rotateY(forward, angle * detourSide)
                val target = origin.add(dir.scale(length))
                val feet = StandingTargets.at(level, mob, BlockPos.containing(target)) ?: continue
                if (feet == movement.rejectedTarget) continue
                if (Vec3.atBottomCenterOf(feet).distanceToSqr(origin) < MIN_STEP_SQR) continue
                stands.add(feet)
                if (stands.size >= MAX_WAYPOINTS) break
            }
            if (stands.size >= MAX_WAYPOINTS) break
        }
        return StandingTargets.path(mob, stands)
    }

    private fun detourPath(level: ServerLevel, goalVec: Vec3): Path? {
        val origin = mob.position()
        val delta = goalVec.subtract(origin).multiply(1.0, 0.0, 1.0)
        val horiz = delta.horizontalDistance()
        if (horiz < 0.5) return null
        val forward = delta.scale(1.0 / horiz)
        val side = Vec3(-forward.z, 0.0, forward.x).scale(detourSide)
        val stands = LinkedHashSet<BlockPos>()
        for (width in DETOUR_WIDTHS) {
            for (depth in DETOUR_DEPTHS) {
                val point = origin.add(side.scale(width)).add(forward.scale(depth))
                val feet = StandingTargets.at(level, mob, BlockPos.containing(point)) ?: continue
                if (feet == movement.rejectedTarget) continue
                if (Vec3.atBottomCenterOf(feet).distanceToSqr(origin) < MIN_STEP_SQR) continue
                stands.add(feet)
                if (stands.size >= MAX_WAYPOINTS) break
            }
            if (stands.size >= MAX_WAYPOINTS) break
        }
        return StandingTargets.path(mob, stands)
    }

    private fun rotateY(vec: Vec3, radians: Double): Vec3 {
        val c = cos(radians)
        val s = sin(radians)
        return Vec3(vec.x * c - vec.z * s, 0.0, vec.x * s + vec.z * c)
    }

    private companion object {
        const val DIRECT_RANGE = 24.0
        const val PROGRESS_EPSILON = 1.5
        const val WAYPOINT_REFRESH_DISTANCE = 6.0
        const val BANK_REFRESH_DISTANCE = 4.0
        const val WAYPOINT_ARRIVE_SQR = 3.5 * 3.5
        const val MIN_STEP_SQR = 9.0
        const val MAX_WAYPOINTS = 8
        val WAYPOINT_STEPS = doubleArrayOf(20.0, 15.0, 10.0)
        val FORWARD_ANGLES = doubleArrayOf(0.0, 0.35, -0.35, 0.7, -0.7, 1.05, -1.05)
        val DETOUR_WIDTHS = doubleArrayOf(7.0, 11.0, 15.0)
        val DETOUR_DEPTHS = doubleArrayOf(6.0, 1.0, -4.0)
    }
}
