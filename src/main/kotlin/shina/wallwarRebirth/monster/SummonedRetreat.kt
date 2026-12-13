package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.PathfinderMob
import net.minecraft.world.entity.ai.util.LandRandomPos
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingCombat
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.monster.navigation.LongRangeTravel
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal class SummonedRetreat(
    private val mob: PathfinderMob,
    private val unit: SummonedUnit,
    private val noticeRange: Double,
    private val pursuitRange: Double,
) {
    private enum class Route { COVER, ORBIT, OPEN_GROUND }

    private val movement = SummonMovement(mob)
    private val longTravel = LongRangeTravel(mob, movement)
    private val deferredShelters = HashMap<BlockPos, Int>()
    var pursuer: LivingEntity? = null
        private set
    private var arrowFrom: Vec3? = null
    private var arrowEscapeUntil = 0
    private var shelterPos: BlockPos? = null
    private var searchShelterAt = 0
    private var orbitDirection = 0
    private var orbitGoal: Vec3? = null
    private var retreatEndsAt = 0
    private var waitingForSeparation = false

    private val escapingArrow: Boolean get() = arrowFrom != null && mob.tickCount < arrowEscapeUntil
    val active: Boolean get() = pursuer != null || escapingArrow

    fun hurtBy(attacker: LivingEntity) {
        if (!isEnemy(attacker)) return
        if (!isWithinPursuitRange(attacker)) {
            evadeDanger(attacker.position())
            return
        }
        val current = pursuer
        if (current == null || !isWithinPursuitRange(current) || mob.distanceToSqr(attacker) < mob.distanceToSqr(current)) {
            track(attacker)
        }
    }

    fun evadeDanger(dangerPos: Vec3, durationTicks: Int = DANGER_ESCAPE_TICKS) {
        if (!escapingArrow) mob.navigation.stop()
        arrowFrom = dangerPos
        arrowEscapeUntil = maxOf(arrowEscapeUntil, mob.tickCount + durationTicks)
        restartPath()
    }

    fun evadeArrow(away: Vec3) {
        if (!escapingArrow) mob.navigation.stop()
        arrowFrom = mob.position().subtract(away.scale(FLEE_STEP.toDouble()))
        arrowEscapeUntil = mob.tickCount + ARROW_ESCAPE_TICKS
        restartPath()
    }

    fun detect(level: ServerLevel) {
        val now = mob.tickCount
        val scanDue = (now + mob.id) % SCAN_TICKS == 0
        if (mob is SummonedWitch) {
            if (now >= retreatEndsAt && pursuer?.let(::isWithinPursuitRange) == true) {
                track(null)
                waitingForSeparation = true
            }
            if (waitingForSeparation) {
                if (scanDue && level.getEntitiesOfClass(
                        LivingEntity::class.java, mob.boundingBox.inflate(pursuitRange), ::isWithinPursuitRange,
                    ).isEmpty()
                ) waitingForSeparation = false
                return
            }
        }
        if (arrowFrom != null && !escapingArrow) {
            arrowFrom = null
            mob.navigation.stop()
            restartPath()
        }
        val current = pursuer
        val valid = current?.takeIf(::isWithinPursuitRange)
        val closeFocus = mob is SummonedWitch && current == null && mob.target?.let(::isWithinNoticeRange) == true
        if (scanDue || current !== valid || closeFocus) {
            val nearby = level.getEntitiesOfClass(LivingEntity::class.java, mob.boundingBox.inflate(noticeRange), ::isWithinNoticeRange)
                .asSequence()
            val threat = nearby.minByOrNull(mob::distanceToSqr)
            track(if (valid == null || (threat != null && mob.distanceToSqr(threat) < mob.distanceToSqr(valid))) threat else valid)
        }
    }

    private fun track(threat: LivingEntity?) {
        if (pursuer === threat) return
        if (mob is SummonedWitch && pursuer == null && threat != null) {
            retreatEndsAt = mob.tickCount + MatchRules.WITCH_RETREAT_MAX_TICKS
        }
        if (!escapingArrow && (pursuer == null) != (threat == null)) {
            selectShelter(null)
            searchShelterAt = 0
            movement.stop()
            mob.navigation.stop()
        }
        pursuer = threat
    }

    fun tick(level: ServerLevel, canMove: Boolean) {
        (mob as? SummonedMiner)?.defense?.counterNearby(level)
        if (!canMove) return
        val threat = pursuer?.position() ?: arrowFrom ?: return
        val now = mob.tickCount
        var shelter = shelterPos?.let { SiteCores.find(level, it) }?.takeIf(::isShelter)
        if (shelter != null && movement.failed(Route.COVER to shelter.blockPos, 3)) {
            deferredShelters[shelter.blockPos.immutable()] = now + SHELTER_SEARCH_TICKS
            shelter = null
        }
        if (shelterPos != null && shelter == null) {
            selectShelter(null)
            searchShelterAt = now
            movement.stop()
        }
        if (shelter != null) {
            useShelter(level, shelter, threat)
            return
        }
        if (now >= searchShelterAt) {
            searchShelterAt = now + SHELTER_SEARCH_TICKS
            deferredShelters.values.removeIf { now >= it }
            val candidates = SiteCores.inLevel(level).asSequence()
                .filter(::isShelter)
                .filter { it.blockPos !in deferredShelters }
                .toList()
            val nearDefense = candidates.asSequence()
                .filter { Buildings.isCombatDefense(it.buildingId) }
                .filter { mob.distanceToSqr(Vec3.atCenterOf(it.blockPos)) <= SHELTER_SEARCH_RANGE * SHELTER_SEARCH_RANGE }
                .minWithOrNull(compareBy<SiteCoreBlockEntity> { shelterPriority(it, threat) }
                    .thenBy { mob.distanceToSqr(Vec3.atCenterOf(it.blockPos)) })
            val fallbackHome = if (mob is SummonedMiner || mob is SummonedVillager) {
                candidates.asSequence()
                    .filter { it.buildingId == Buildings.BASE.id || it.buildingId == Buildings.RELAY.id }
                    .minWithOrNull(compareBy<SiteCoreBlockEntity> { shelterPriority(it, threat) }
                        .thenBy { mob.distanceToSqr(Vec3.atCenterOf(it.blockPos)) })
            } else {
                null
            }
            shelter = if (mob is SummonedMiner && unit.mind.callDestination() != null) {
                val calledRelay = candidates.firstOrNull {
                    it.blockPos == unit.mind.callDestination() &&
                        Vec3.atCenterOf(it.blockPos).horizontalDistanceToSqr(threat) >= mob.position().horizontalDistanceToSqr(threat)
                }
                calledRelay ?: nearDefense ?: fallbackHome
            } else {
                nearDefense ?: fallbackHome
            }
            if (shelter != null) {
                selectShelter(shelter.blockPos)
                useShelter(level, shelter, threat)
                return
            }
        }
        flee(level, arrowFrom ?: threat)
    }

    fun escapeGoal(): Vec3? {
        val threat = arrowFrom?.takeIf { escapingArrow } ?: pursuer?.position() ?: return null
        orbitGoal?.let { return it }
        val away = mob.position().subtract(threat).multiply(1.0, 0.0, 1.0).normalize()
        return mob.position().add(away.scale(FLEE_STEP.toDouble()))
    }

    private fun isEnemy(target: LivingEntity): Boolean {
        if (target === mob || target.level() !== mob.level() || !target.isAlive || target.isRemoved) return false
        if (mob is SummonedMiner || mob is SummonedVillager) {
            return when (target) {
                is ServerPlayer -> Targeting.canTargetPlayer(target) &&
                    Targeting.hostile(unit.summonedTeam, target.team?.name.orEmpty())
                is SummonedUnit -> {
                    if (!Targeting.canSeek(target) || !Targeting.hostile(unit.summonedTeam, target.summonedTeam)) return false
                    val def = Monsters.byId(target.kindId)
                    def != null && !def.civilian && !def.miner
                }
                else -> false
            }
        }
        if (!Targeting.canSeek(target)) return false
        val team = when (target) {
            is ServerPlayer -> target.team?.name.orEmpty()
            is SummonedUnit -> target.summonedTeam
            else -> return false
        }
        return Targeting.hostile(unit.summonedTeam, team)
    }

    private fun isWithinNoticeRange(target: LivingEntity): Boolean =
        isEnemy(target) && mob.distanceToSqr(target) <= noticeRange * noticeRange

    private fun isWithinPursuitRange(target: LivingEntity): Boolean =
        isEnemy(target) && mob.distanceToSqr(target) <= pursuitRange * pursuitRange

    fun restartPath() {
        longTravel.reset()
    }

    private fun isShelter(site: SiteCoreBlockEntity): Boolean {
        if (site.health <= 0 || site.isRemoved || unit.summonedTeam.isEmpty() || site.team != unit.summonedTeam) return false
        if (Buildings.isCombatDefense(site.buildingId)) return true
        return (mob is SummonedMiner || mob is SummonedVillager) &&
            (site.buildingId == Buildings.BASE.id || site.buildingId == Buildings.RELAY.id)
    }

    private fun shelterPriority(site: SiteCoreBlockEntity, threat: Vec3): Int {
        if (mob is SummonedMiner && unit.mind.callDestination() == site.blockPos) return 0
        val awayPenalty = if (Vec3.atCenterOf(site.blockPos).horizontalDistanceToSqr(threat) < mob.position().horizontalDistanceToSqr(threat)) 10 else 0
        val base = when (site.buildingId) {
            Buildings.TESLA.id -> 1
            Buildings.QUAKE.id -> 2
            Buildings.TOWER.id -> 3
            Buildings.CANNON.id -> 4
            Buildings.RELAY.id -> 5
            Buildings.BASE.id -> 6
            else -> 7
        }
        return base + awayPenalty
    }

    private fun useShelter(level: ServerLevel, site: SiteCoreBlockEntity, threat: Vec3) {
        val core = site.blockPos
        val center = Vec3.atCenterOf(core)
        val range = if (Buildings.isCombatDefense(site.buildingId)) BuildingCombat.attackRange(site) else 10.0
        val position = mob.position()
        if (inRange(position, center, range)) {
            if (Buildings.isCombatDefense(site.buildingId)) {
                orbitShelter(level, core, center, range, threat)
            } else {
                // Near base or relay: stay safely behind it relative to threat.
                orbitShelter(level, core, center, range, threat)
            }
            return
        }
        orbitGoal = null
        if (position.distanceToSqr(center) > 26.0 * 26.0) {
            longTravel.travelTo(
                action = Route.COVER to core,
                level = level,
                goal = core,
                reach = range.coerceAtMost(8.0),
                speed = speed(),
                urgent = true,
            ) { inRange(mob.position(), center, range) }
            return
        }
        movement.move(Route.COVER to core, center, speed(), urgent = true, accept = movement::useful, validate = { path ->
            protectsFrom(Vec3.atBottomCenterOf(path.target), center, range, threat) && avoidsThreat(path, threat)
        }) {
            val stands = LinkedHashSet<BlockPos>()
            for ((dx, dz) in SHELTER_OFFSETS) {
                val feet = standingPoint(level, core.x + dx, core.z + dz) ?: continue
                val point = Vec3.atBottomCenterOf(feet)
                if (point.distanceToSqr(position) < PATROL_STEP * PATROL_STEP) continue
                if (feet != movement.rejectedTarget && protectsFrom(point, center, range, threat)) stands.add(feet)
            }
            StandingTargets.path(mob, stands)
        }
    }

    private fun selectShelter(pos: BlockPos?) {
        if (shelterPos == pos) return
        shelterPos = pos
        orbitDirection = 0
        orbitGoal = null
    }

    private fun orbitShelter(level: ServerLevel, core: BlockPos, center: Vec3, range: Double, threat: Vec3) {
        val position = mob.position()
        val innerRadius = minOf(3.0, sqrt(position.horizontalDistanceToSqr(center)) - 0.75).coerceAtLeast(0.0)
        val relative = position.subtract(center)
        val sector = (atan2(relative.z, relative.x) * OUTER_RING.size / (2.0 * Math.PI)).roundToInt()
        val direction = if (orbitDirection != 0) orbitDirection else {
            val clockwise = ringPoint(core, OUTER_RING, sector + 1)
            val counterclockwise = ringPoint(core, OUTER_RING, sector - 1)
            if (Vec3.atBottomCenterOf(clockwise).horizontalDistanceToSqr(threat) >=
                Vec3.atBottomCenterOf(counterclockwise).horizontalDistanceToSqr(threat)
            ) 1 else -1
        }
        val nearThreat = sqrt(position.distanceToSqr(threat))
        val clearance = if (movement.failures == 0) SHELTER_CLEARANCE else minOf(nearThreat, 1.5)
        movement.move(Route.ORBIT to core, center, speed(), urgent = true, validate = { path ->
            staysInCover(path, center, range, innerRadius) && avoidsThreat(path, threat, clearance)
        }) {
            val stands = LinkedHashMap<BlockPos, Int>()
            for (turn in intArrayOf(direction, -direction, direction * 2, -direction * 2)) {
                for (ring in RINGS) {
                    val column = ringPoint(core, ring, sector + turn)
                    val feet = standingPoint(level, column.x, column.z) ?: continue
                    val point = Vec3.atBottomCenterOf(feet)
                    if (!inRange(point, center, range) || point.distanceToSqr(position) < MIN_ORBIT_STEP * MIN_ORBIT_STEP) continue
                    if (feet == movement.rejectedTarget) continue
                    stands[feet] = if (turn > 0) 1 else -1
                }
            }
            StandingTargets.path(mob, stands.keys)?.also { path ->
                if (staysInCover(path, center, range, innerRadius) && avoidsThreat(path, threat, clearance)) {
                    orbitDirection = stands[path.target] ?: direction
                    orbitGoal = Vec3.atBottomCenterOf(path.target)
                }
            }
        }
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
        if (!level.loadedAndEntityCanStandOn(feet.below(), mob) || !level.getFluidState(feet).isEmpty) return null
        val box = mob.boundingBox.move(Vec3.atBottomCenterOf(feet).subtract(mob.position()))
        return feet.takeUnless { level.getBlockCollisions(mob, box).iterator().hasNext() }
    }

    private fun flee(level: ServerLevel, threat: Vec3) {
        val currentDistance = mob.distanceToSqr(threat)
        movement.move(Route.OPEN_GROUND, threat, speed(), urgent = true, validate = { path ->
            path.canReach() && Vec3.atBottomCenterOf(path.target).distanceToSqr(threat) > currentDistance &&
                avoidsThreat(path, threat)
        }) {
            val stands = LinkedHashSet<BlockPos>()
            val straight = escapeGoal()?.let(BlockPos::containing)
            if (straight != null) {
                val direct = standingPoint(level, straight.x, straight.z)
                if (direct != null && abs(direct.y - mob.y) <= FLEE_HEIGHT &&
                    Vec3.atBottomCenterOf(direct).distanceToSqr(threat) > currentDistance
                ) stands.add(direct)
            }
            repeat(MAX_FLEE_OPTIONS) {
                val goal = LandRandomPos.getPosAway(mob, FLEE_STEP, FLEE_HEIGHT, threat) ?: return@repeat
                if (goal.distanceToSqr(threat) <= currentDistance) return@repeat
                StandingTargets.at(level, mob, BlockPos.containing(goal))?.let(stands::add)
            }
            stands.remove(movement.rejectedTarget)
            StandingTargets.path(mob, stands)
        }
    }

    private fun speed(): Double = when {
        mob is SummonedVillager -> VILLAGER_FLEE_SPEED
        escapingArrow -> MatchRules.MINER_BREAKAWAY_SPEED
        else -> FLEE_SPEED
    }

    private fun avoidsThreat(path: Path, threat: Vec3, clearance: Double = SHELTER_CLEARANCE): Boolean {
        val distance = sqrt(mob.distanceToSqr(threat))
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
        const val SHELTER_SEARCH_TICKS = 2 * MatchRules.TICKS_PER_SECOND
        const val SHELTER_SEARCH_RANGE = 48.0
        const val SHELTER_CLEARANCE = 4.0
        const val PATROL_STEP = 4.0
        const val MIN_ORBIT_STEP = 2.0
        const val MAX_FLEE_OPTIONS = 3
        const val ARROW_ESCAPE_TICKS = 2 * MatchRules.TICKS_PER_SECOND
        const val DANGER_ESCAPE_TICKS = 4 * MatchRules.TICKS_PER_SECOND
        const val FLEE_STEP = 12
        const val FLEE_HEIGHT = 5
        const val FLEE_SPEED = 1.35
        const val VILLAGER_FLEE_SPEED = 0.72
        val INNER_RING = listOf(5 to 0, 4 to 4, 0 to 5, -4 to 4, -5 to 0, -4 to -4, 0 to -5, 4 to -4)
        val OUTER_RING = listOf(8 to 0, 6 to 6, 0 to 8, -6 to 6, -8 to 0, -6 to -6, 0 to -8, 6 to -6)
        val RINGS = listOf(OUTER_RING, INNER_RING)
        val SHELTER_OFFSETS = RINGS.flatten()
    }
}
