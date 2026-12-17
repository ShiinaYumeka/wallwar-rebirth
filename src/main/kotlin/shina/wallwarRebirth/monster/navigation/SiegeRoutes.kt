package shina.wallwarRebirth.monster.navigation

import shina.wallwarRebirth.world.ArenaBridges
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingMining
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.BuildingStyles
import shina.wallwarRebirth.building.SiteCoreBlockEntity

internal class SiegeRoutes(private val mob: Mob, private val movement: SummonMovement) {
    data class WallHit(val core: SiteCoreBlockEntity, val pos: BlockPos)

    private var site: BlockPos? = null
    private var bank: BlockPos? = null
    private var lastFailures = 0
    private var bypass: Bypass? = null
    private var triedDetour = false
    private var detours = 0
    private var closest = Double.POSITIVE_INFINITY

    fun isStalled(core: SiteCoreBlockEntity): Boolean =
        core.blockPos == site && !movement.isMoving() &&
            (movement.failures >= MAX_FAILURES || (detours >= MAX_DETOURS && !triedDetour && movement.failures > 0))

    fun approach(level: ServerLevel, core: SiteCoreBlockEntity, reach: Double, speed: Double) {
        if (site != core.blockPos) {
            site = core.blockPos
            bank = ArenaBridges.waypoint(level, mob.blockPosition(), core.blockPos)
            lastFailures = 0
            bypass = null
            triedDetour = false
            detours = 0
            closest = Double.POSITIVE_INFINITY
        }
        val failedNow = movement.failures > lastFailures
        lastFailures = movement.failures
        val current = bank
        if (failedNow) {
            bank = ArenaBridges.waypoint(level, mob.blockPosition(), core.blockPos)
        } else if (current == null) {
            if (!movement.isMoving() || (mob.tickCount + mob.id) % 10 == 0) {
                bank = ArenaBridges.waypoint(level, mob.blockPosition(), core.blockPos)
            }
        } else if (mob.position().distanceToSqr(Vec3.atCenterOf(current)) <= BANK_ARRIVE_SQR) {
            bank = ArenaBridges.waypoint(level, mob.blockPosition(), core.blockPos)
        } else if ((mob.tickCount + mob.id) % 20 == 0 &&
            ArenaBridges.waypoint(level, mob.blockPosition(), core.blockPos) == null
        ) {
            bank = null
        }
        val activeBank = bank
        if (activeBank != null) {
            movement.move(
                core.blockPos,
                Vec3.atCenterOf(activeBank),
                speed,
                refreshDistance = BANK_REFRESH_DISTANCE,
                accept = movement::useful,
            ) {
                val stand = StandingTargets.at(level, mob, activeBank) ?: activeBank
                mob.navigation.createPath(stand, 1)
                    ?: StandingTargets.approach(level, mob, activeBank, 2.5, movement.rejectedTarget)
            }
            return
        }
        val goal = Vec3.atCenterOf(core.blockPos)
        val distance = mob.position().distanceTo(goal)
        if (distance + 1.5 < closest) {
            closest = distance
            detours = 0
        }
        movement.move(core.blockPos, goal, speed, accept = ::advances) {
            if (movement.blockedAt != null && !triedDetour) {
                triedDetour = true
                detours++
                val route = bypass ?: startBypass(goal).also { bypass = it }
                detourPath(level, route)
            } else {
                triedDetour = false
                directPath(level, core, reach)?.also {
                    if (it.canReach()) bypass = null
                }
            }
        }
    }

    fun stop() {
        if (site != null) movement.stop()
        site = null
        bank = null
        lastFailures = 0
    }

    fun blockingWall(level: ServerLevel, core: SiteCoreBlockEntity, team: String, reach: Double): WallHit? {
        if (movement.blockedAt == null && mob.navigation.isInProgress && !mob.horizontalCollision) return null
        val gaze = StandingTargets.nextStep(mob) ?: Vec3.atCenterOf(core.blockPos)
        for (height in PROBE_HEIGHTS) {
            val at = obstruction(level, gaze, height, reach) ?: continue
            if (mob.position().distanceToSqr(Vec3.atCenterOf(at)) > reach * reach) continue
            val wall = BuildingMining.resolve(level, at, level.getBlockState(at)) ?: continue
            if (wall.buildingId == Buildings.WALL.id && wall.team != team && wall.health > 0 && !wall.isRemoved) {
                return WallHit(wall, at)
            }
        }
        return null
    }

    fun obstruction(level: ServerLevel, core: SiteCoreBlockEntity): BlockPos? =
        PROBE_HEIGHTS.asSequence().mapNotNull {
            obstruction(level, Vec3.atCenterOf(core.blockPos), it, 3.0)
        }.firstOrNull()

    private fun obstruction(level: ServerLevel, gaze: Vec3, height: Double, reach: Double): BlockPos? {
        val direction = gaze.subtract(mob.position()).multiply(1.0, 0.0, 1.0).normalize()
        if (direction.lengthSqr() < 0.01) return null
        val start = mob.position().add(0.0, height, 0.0)
        val hit = level.clip(
            ClipContext(start, start.add(direction.scale(reach)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob),
        )
        return hit.blockPos.takeIf { hit.type == HitResult.Type.BLOCK }
    }

    private fun directPath(level: ServerLevel, core: SiteCoreBlockEntity, reach: Double): Path? {
        val origin = mob.position()
        val nearParts = buildList {
            add(core.blockPos)
            if (!BuildingStyles.monsterCoreOnly(core.buildingId)) addAll(core.partPositions)
        }.asSequence()
            .filter { origin.distanceToSqr(Vec3.atCenterOf(it)) <= LOCAL_RANGE * LOCAL_RANGE }
            .sortedBy { origin.distanceToSqr(Vec3.atCenterOf(it)) }
            .take(6)
            .toList()
        if (nearParts.isEmpty()) return mob.navigation.createPath(core.blockPos, 1)
        return StandingTargets.path(mob, StandingTargets.interaction(level, mob, nearParts, reach))
    }

    private fun startBypass(goal: Vec3): Bypass {
        val origin = mob.position()
        val forward = goal.subtract(origin).multiply(1.0, 0.0, 1.0).normalize()
        val side = if (mob.random.nextBoolean()) 1.0 else -1.0
        return Bypass(forward, Vec3(-forward.z, 0.0, forward.x).scale(side))
    }

    private fun detourPath(level: ServerLevel, route: Bypass): Path? {
        val origin = mob.position()
        val stands = LinkedHashSet<BlockPos>()
        for (width in DETOUR_WIDTHS) {
            for (depth in DETOUR_DEPTHS) {
                val point = origin.add(route.side.scale(width)).add(route.forward.scale(depth))
                StandingTargets.at(level, mob, BlockPos.containing(point))?.let(stands::add)
            }
        }
        val path = StandingTargets.path(mob, stands)
        if (path == null || !path.canReach()) {
            bypass = route.copy(side = route.side.scale(-1.0))
            return null
        }
        return path
    }

    private fun advances(path: Path): Boolean {
        if (!movement.useful(path)) return false
        val route = bypass ?: return true
        if (path.canReach()) return true
        val end = path.endNode?.asBlockPos() ?: return false
        val step = Vec3.atBottomCenterOf(end).subtract(mob.position())
        return step.dot(route.forward) >= 2.0 || step.dot(route.side) >= -1.0
    }

    private data class Bypass(val forward: Vec3, val side: Vec3)

    private companion object {
        const val LOCAL_RANGE = 12.0
        const val BANK_REFRESH_DISTANCE = 4.0
        const val BANK_ARRIVE_SQR = 3.5 * 3.5
        const val MAX_FAILURES = 4
        const val MAX_DETOURS = 3
        val PROBE_HEIGHTS = doubleArrayOf(0.5, 1.2)
        val DETOUR_WIDTHS = doubleArrayOf(6.0, 8.0, 10.0)
        val DETOUR_DEPTHS = doubleArrayOf(0.0, 3.0, -3.0)
    }
}
