package shina.wallwarRebirth.monster.navigation

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaRuntime

/** Owns a custom navigation path for one action. The caller renews that action every tick. */
internal class SummonMovement(private val mob: Mob) {
    private var action: Any? = null
    private var ownedPath: Path? = null
    private var plannedGoal: Vec3? = null
    private var pathStart = Vec3.ZERO
    private var progressPosition = Vec3.ZERO
    private var progressAt = 0
    private var nextSearchAt = 0
    private var nextValidationAt = 0

    var destination: Vec3? = null
        private set
    var blockedAt: BlockPos? = null
        private set
    var rejectedTarget: BlockPos? = null
        private set
    var failures = 0
        private set

    fun isMoving(): Boolean = ownedPath?.let { !it.isDone && mob.navigation.path === it } == true

    fun failed(action: Any, limit: Int): Boolean = this.action == action && failures >= limit

    fun useful(path: Path): Boolean {
        if (path.canReach()) return true
        val end = path.endNode?.asBlockPos() ?: return false
        val previous = blockedAt
        return mob.position().distanceToSqr(Vec3.atBottomCenterOf(end)) > 4.0 &&
            (previous == null || previous.distSqr(end) > 2.0)
    }

    // Share the same refresh policy across work, siege and follow actions. Keep a
    // moving unit's intermediate target stable until it arrives or the path fails.
    fun waypoint(level: ServerLevel, goal: BlockPos, current: BlockPos?, refresh: Boolean): BlockPos? {
        val tick = mob.tickCount + mob.id
        if (!refresh) {
            if (current == null && isMoving() && tick % 10 != 0) return null
            if (current != null && isMoving() && tick % MatchRules.TICKS_PER_SECOND != 0 &&
                mob.position().distanceToSqr(Vec3.atCenterOf(current)) > WAYPOINT_ARRIVE_SQR
            ) return current
        }
        val next = ArenaRuntime.waypoint(level, mob.blockPosition(), goal)
        // A bank hand-off is a new leg, not a retry. Keep the current path
        // moving until the shared path budget can start the next one.
        if (current != null && current != next && !refresh) nextSearchAt = mob.tickCount
        return next
    }

    fun moveToWaypoint(level: ServerLevel, action: Any, point: BlockPos, speed: Double, urgent: Boolean = false) {
        move(action, Vec3.atCenterOf(point), speed, urgent, refreshDistance = 4.0, accept = ::useful) {
            val stand = StandingTargets.at(level, mob, point) ?: point
            mob.navigation.createPath(stand, 1)
                ?: StandingTargets.approach(level, mob, point, 2.5, rejectedTarget)
        }
    }

    fun move(
        action: Any,
        goal: Vec3,
        speed: Double,
        urgent: Boolean = false,
        refreshDistance: Double = 2.0,
        accept: (Path) -> Boolean = { true },
        validate: (Path) -> Boolean = { true },
        arrived: (() -> Boolean)? = null,
        search: () -> Path?,
    ) {
        if (this.action != action) {
            stop()
            this.action = action
        }
        destination = goal
        val now = mob.tickCount
        val existing = ownedPath
        if (existing != null) {
            if (existing.isDone || existing !== mob.navigation.path) {
                if (existing.isDone && existing.canReach() && arrived?.invoke() == false) {
                    rejectedTarget = existing.target
                    recordFailure()
                } else if (existing.isDone && !existing.canReach() && mob.position().distanceToSqr(pathStart) <= 4.0) {
                    recordFailure()
                }
                clearPath()
            } else {
                if (mob.position().distanceToSqr(progressPosition) >= PROGRESS_DISTANCE_SQR) {
                    progressPosition = mob.position()
                    progressAt = now
                    if (arrived == null) failures = 0
                }
                val stalled = now - progressAt >= MatchRules.STUCK_TICKS
                val invalid = now >= nextValidationAt && !validate(existing)
                if (now >= nextValidationAt) nextValidationAt = now + MatchRules.REPATH_TICKS
                if (stalled || invalid) {
                    rejectedTarget = existing.target
                    recordFailure()
                    clearPath()
                } else if (plannedGoal?.distanceToSqr(goal)?.let { it < refreshDistance * refreshDistance } == true) {
                    return
                }
            }
        }
        if (now < nextSearchAt) return
        SummonPathBudget.request(mob, this, urgent) {
            val path = search()
            val started = path != null && accept(path) && validate(path) && mob.navigation.moveTo(path, speed)
            val delay = if (started || urgent) MatchRules.REPATH_TICKS else FAILED_RETRY_TICKS
            nextSearchAt = now + delay + (mob.id and 3)
            if (started) {
                ownedPath = mob.navigation.path
                plannedGoal = goal
                pathStart = mob.position()
                progressPosition = pathStart
                progressAt = now
                nextValidationAt = now + MatchRules.REPATH_TICKS
            } else if (!isMoving()) {
                if (path != null) rejectedTarget = path.target
                recordFailure()
            }
        }
    }

    fun stop() {
        SummonPathBudget.cancel(mob, this)
        clearPath()
        action = null
        destination = null
        blockedAt = null
        rejectedTarget = null
        failures = 0
        nextSearchAt = 0
    }

    private fun clearPath() {
        if (ownedPath != null && mob.navigation.path === ownedPath) mob.navigation.stop()
        ownedPath = null
        plannedGoal = null
    }

    private fun recordFailure() {
        blockedAt = mob.blockPosition().immutable()
        failures++
    }

    private companion object {
        const val WAYPOINT_ARRIVE_SQR = 3.5 * 3.5
        const val FAILED_RETRY_TICKS = MatchRules.TICKS_PER_SECOND
        const val PROGRESS_DISTANCE_SQR = MatchRules.ESCAPE_STUCK_DISTANCE * MatchRules.ESCAPE_STUCK_DISTANCE
    }
}
