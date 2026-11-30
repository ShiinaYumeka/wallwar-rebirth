package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.ai.util.LandRandomPos
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingCombat
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal class MinerRetreat(private val miner: SummonedMiner) {
    private var pursuer: ServerPlayer? = null
    private var arrowFrom: Vec3? = null
    private var arrowEscapeUntil = 0
    private var shelterPos: BlockPos? = null
    private var repathAt = 0
    private var searchShelterAt = 0
    private var orbitDirection = 0
    private var orbitGoal: Vec3? = null

    private val escapingArrow: Boolean get() = arrowFrom != null && miner.tickCount < arrowEscapeUntil
    val active: Boolean get() = pursuer != null || escapingArrow

    fun hurtBy(player: ServerPlayer) {
        if (!isWithinPursuitRange(player)) return
        val current = pursuer
        if (current == null || !isWithinPursuitRange(current) || miner.distanceToSqr(player) < miner.distanceToSqr(current)) {
            track(player)
        }
    }

    fun evadeArrow(away: Vec3) {
        if (!escapingArrow) miner.navigation.stop()
        arrowFrom = miner.position().subtract(away.scale(FLEE_STEP.toDouble()))
        arrowEscapeUntil = miner.tickCount + ARROW_ESCAPE_TICKS
        restartPath()
    }

    fun detect(level: ServerLevel) {
        val now = miner.tickCount
        if (arrowFrom != null && !escapingArrow) {
            arrowFrom = null
            miner.navigation.stop()
            restartPath()
        }
        val current = pursuer
        val valid = current?.takeIf(::isWithinPursuitRange)
        if ((now + miner.id) % SCAN_TICKS == 0 || current !== valid) {
            val radius = MatchRules.MINER_RETREAT_NOTICE_RANGE
            val threat = level.players().asSequence()
                .filter { isEnemy(it) && miner.distanceToSqr(it) <= radius * radius }
                .minByOrNull { miner.distanceToSqr(it) }
            track(if (valid == null || (threat != null && miner.distanceToSqr(threat) < miner.distanceToSqr(valid))) threat else valid)
        }
    }

    private fun track(player: ServerPlayer?) {
        if (pursuer === player) return
        if (!escapingArrow && (pursuer == null) != (player == null)) {
            selectShelter(null)
            searchShelterAt = 0
            miner.navigation.stop()
        }
        pursuer = player
        repathAt = 0
    }

    fun tick(level: ServerLevel, canMove: Boolean) {
        miner.defense.counterNearby(level)
        if (!canMove) return
        val threat = pursuer?.position() ?: arrowFrom ?: return
        val now = miner.tickCount
        val shelter = shelterPos?.let { SiteCores.find(level, it) }?.takeIf(::isShelter)
        if (shelterPos != null && shelter == null) {
            selectShelter(null)
            repathAt = now
            searchShelterAt = now
            miner.navigation.stop()
        }
        if (now < repathAt) return
        repathAt = now + REPATH_TICKS
        if (shelter != null && useShelter(level, shelter, threat)) return
        if (now >= searchShelterAt) {
            searchShelterAt = now + SHELTER_SEARCH_TICKS
            val options = SiteCores.inLevel(level).asSequence()
                .filter(::isShelter)
                .filter { it !== shelter }
                .filter { miner.distanceToSqr(Vec3.atCenterOf(it.blockPos)) <= SHELTER_SEARCH_RANGE * SHELTER_SEARCH_RANGE }
                .sortedWith(compareBy<SiteCoreBlockEntity> { shelterPriority(it) }
                    .thenBy { miner.distanceToSqr(Vec3.atCenterOf(it.blockPos)) })
            for (site in options) {
                if (useShelter(level, site, threat)) return
            }
        }
        selectShelter(null)
        flee(level, arrowFrom ?: threat)
    }

    fun escapeGoal(): Vec3? {
        val threat = arrowFrom?.takeIf { escapingArrow } ?: pursuer?.position() ?: return null
        orbitGoal?.let { return it }
        val away = miner.position().subtract(threat).multiply(1.0, 0.0, 1.0).normalize()
        return miner.position().add(away.scale(FLEE_STEP.toDouble()))
    }

    private fun isEnemy(player: ServerPlayer): Boolean =
        player.level() === miner.level() && player.isAlive && !player.isRemoved && Targeting.canTargetPlayer(player) &&
            Targeting.hostile(miner.summonedTeam, player.team?.name.orEmpty())

    private fun isWithinPursuitRange(player: ServerPlayer): Boolean {
        val range = MatchRules.MINER_RETREAT_LOSE_RANGE
        return isEnemy(player) && miner.distanceToSqr(player) <= range * range
    }

    fun restartPath() {
        repathAt = 0
    }

    private fun isShelter(site: SiteCoreBlockEntity): Boolean =
        site.health > 0 && miner.summonedTeam.isNotEmpty() &&
            site.team == miner.summonedTeam && Buildings.isCombatDefense(site.buildingId)

    private fun shelterPriority(site: SiteCoreBlockEntity): Int = when (site.buildingId) {
        Buildings.TESLA.id -> 0
        Buildings.QUAKE.id -> 1
        Buildings.TOWER.id -> 2
        else -> 3
    }

    private fun useShelter(level: ServerLevel, site: SiteCoreBlockEntity, threat: Vec3): Boolean {
        val core = site.blockPos
        val center = Vec3.atCenterOf(core)
        val range = BuildingCombat.attackRange(site)
        val position = miner.position()
        if (inRange(position, center, range)) {
            selectShelter(core)
            orbitShelter(level, core, center, range, threat)
            return true
        }
        orbitGoal = null

        val currentPath = miner.navigation.path
        if (shelterPos == core && currentPath != null && !currentPath.isDone &&
            protectsFrom(Vec3.atBottomCenterOf(currentPath.target), center, range, threat) &&
            currentPath.canReach() && avoidsThreat(currentPath, threat)
        ) return true

        val destinations = HashSet<BlockPos>()
        for ((dx, dz) in SHELTER_OFFSETS) {
            val feet = standingPoint(level, core.x + dx, core.z + dz) ?: continue
            val point = Vec3.atBottomCenterOf(feet)
            if (point.distanceToSqr(position) < PATROL_STEP * PATROL_STEP) continue
            if (protectsFrom(point, center, range, threat)) destinations.add(feet)
        }
        repeat(MAX_PATROL_ROUTES) {
            if (destinations.isEmpty()) return false
            val path = miner.navigation.createPath(destinations, 0) ?: return false
            if (followSafePath(path, threat)) {
                selectShelter(core)
                return true
            }
            if (!destinations.remove(path.target)) return false
        }
        return false
    }

    private fun selectShelter(pos: BlockPos?) {
        if (shelterPos == pos) return
        shelterPos = pos
        orbitDirection = 0
        orbitGoal = null
    }

    private fun orbitShelter(level: ServerLevel, core: BlockPos, center: Vec3, range: Double, threat: Vec3) {
        val position = miner.position()
        val currentPath = miner.navigation.path
        val innerRadius = minOf(3.0, sqrt(position.horizontalDistanceToSqr(center)) - 0.75).coerceAtLeast(0.0)
        if (orbitDirection != 0 && currentPath != null && !currentPath.isDone &&
            staysInCover(currentPath, center, range, innerRadius) && avoidsThreat(currentPath, threat)
        ) return

        val relative = position.subtract(center)
        val sector = (atan2(relative.z, relative.x) * OUTER_RING.size / (2.0 * Math.PI)).roundToInt()
        val direction = if (orbitDirection != 0) orbitDirection else {
            val clockwise = ringPoint(core, OUTER_RING, sector + 1)
            val counterclockwise = ringPoint(core, OUTER_RING, sector - 1)
            if (Vec3.atBottomCenterOf(clockwise).horizontalDistanceToSqr(threat) >=
                Vec3.atBottomCenterOf(counterclockwise).horizontalDistanceToSqr(threat)
            ) 1 else -1
        }
        orbitGoal = Vec3.atBottomCenterOf(ringPoint(core, OUTER_RING, sector + direction))
        val nearThreat = sqrt(position.distanceToSqr(threat))
        for (clearance in listOf(SHELTER_CLEARANCE, minOf(nearThreat, 1.5))) {
            for (turn in listOf(direction, -direction)) {
                for (ring in RINGS) {
                    val column = ringPoint(core, ring, sector + turn)
                    val feet = standingPoint(level, column.x, column.z) ?: continue
                    val point = Vec3.atBottomCenterOf(feet)
                    if (!inRange(point, center, range) || point.distanceToSqr(position) < MIN_ORBIT_STEP * MIN_ORBIT_STEP) continue
                    val path = miner.navigation.createPath(feet, 0) ?: continue
                    if (!staysInCover(path, center, range, innerRadius) || !avoidsThreat(path, threat, clearance)) continue
                    if (moveTo(path)) {
                        orbitDirection = turn
                        orbitGoal = point
                        return
                    }
                }
            }
        }
        miner.navigation.stop()
    }

    private fun ringPoint(core: BlockPos, ring: List<Pair<Int, Int>>, sector: Int): BlockPos {
        val (dx, dz) = ring[Math.floorMod(sector, ring.size)]
        return core.offset(dx, 0, dz)
    }

    private fun staysInCover(path: Path, center: Vec3, range: Double, innerRadius: Double): Boolean =
        path.canReach() && (path.nextNodeIndex until path.nodeCount).all { index ->
            val point = Vec3.atBottomCenterOf(path.getNodePos(index))
            inRange(point, center, range) && point.horizontalDistanceToSqr(center) >= innerRadius * innerRadius
        }

    private fun protectsFrom(point: Vec3, center: Vec3, range: Double, threat: Vec3): Boolean =
        inRange(point, center, range) &&
        point.horizontalDistanceToSqr(threat) >= center.horizontalDistanceToSqr(threat) &&
            point.distanceToSqr(threat) >= SHELTER_CLEARANCE * SHELTER_CLEARANCE

    private fun inRange(point: Vec3, center: Vec3, range: Double): Boolean =
        point.distanceToSqr(center) <= range * range

    private fun standingPoint(level: ServerLevel, x: Int, z: Int): BlockPos? {
        if (!level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z))) return null
        val feet = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)
        if (!level.loadedAndEntityCanStandOn(feet.below(), miner) || !level.getFluidState(feet).isEmpty) return null
        val box = miner.boundingBox.move(Vec3.atBottomCenterOf(feet).subtract(miner.position()))
        return feet.takeUnless { level.getBlockCollisions(miner, box).iterator().hasNext() }
    }

    private fun flee(level: ServerLevel, threat: Vec3) {
        val currentDistance = miner.distanceToSqr(threat)
        val path = miner.navigation.path
        if (path != null && !path.isDone &&
            Vec3.atBottomCenterOf(path.target).distanceToSqr(threat) > currentDistance &&
            avoidsThreat(path, threat)
        ) return
        val straight = BlockPos.containing(escapeGoal() ?: return)
        val direct = standingPoint(level, straight.x, straight.z)
        if (direct != null && abs(direct.y - miner.y) <= FLEE_HEIGHT &&
            followSafePath(miner.navigation.createPath(direct, 0), threat)
        ) return
        repeat(MAX_FLEE_OPTIONS) {
            val goal = LandRandomPos.getPosAway(miner, FLEE_STEP, FLEE_HEIGHT, threat) ?: return@repeat
            val target = BlockPos.containing(goal)
            if (goal.distanceToSqr(threat) <= currentDistance ||
                !level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(target.x), SectionPos.blockToSectionCoord(target.z))
            ) return@repeat
            if (followSafePath(miner.navigation.createPath(target, 0), threat)) return
        }
        if (path != null) miner.navigation.stop()
    }

    private fun followSafePath(path: Path?, threat: Vec3): Boolean =
        path != null && path.canReach() && avoidsThreat(path, threat) && moveTo(path)

    private fun moveTo(path: Path): Boolean =
        miner.navigation.moveTo(path, if (escapingArrow) MatchRules.MINER_BREAKAWAY_SPEED else FLEE_SPEED)

    private fun avoidsThreat(path: Path, threat: Vec3, clearance: Double = SHELTER_CLEARANCE): Boolean {
        val distance = sqrt(miner.distanceToSqr(threat))
        val limit = (distance - 0.75).coerceIn(0.0, clearance)
        return (path.nextNodeIndex until path.nodeCount).all { index ->
            val point = Vec3.atBottomCenterOf(path.getNodePos(index))
            point.distanceToSqr(threat) >= limit * limit
        }
    }

    private fun Vec3.horizontalDistanceToSqr(other: Vec3): Double =
        (x - other.x) * (x - other.x) + (z - other.z) * (z - other.z)

    private companion object {
        const val SCAN_TICKS = 10
        const val REPATH_TICKS = 12
        const val SHELTER_SEARCH_TICKS = 2 * MatchRules.TICKS_PER_SECOND
        const val SHELTER_SEARCH_RANGE = 48.0
        const val SHELTER_CLEARANCE = 4.0
        const val PATROL_STEP = 4.0
        const val MIN_ORBIT_STEP = 2.0
        const val MAX_PATROL_ROUTES = 3
        const val MAX_FLEE_OPTIONS = 3
        const val ARROW_ESCAPE_TICKS = 2 * MatchRules.TICKS_PER_SECOND
        const val FLEE_STEP = 12
        const val FLEE_HEIGHT = 5
        const val FLEE_SPEED = 1.35
        val INNER_RING = listOf(5 to 0, 4 to 4, 0 to 5, -4 to 4, -5 to 0, -4 to -4, 0 to -5, 4 to -4)
        val OUTER_RING = listOf(8 to 0, 6 to 6, 0 to 8, -6 to 6, -8 to 0, -6 to -6, 0 to -8, 6 to -6)
        val RINGS = listOf(OUTER_RING, INNER_RING)
        val SHELTER_OFFSETS = RINGS.flatten()
    }
}
