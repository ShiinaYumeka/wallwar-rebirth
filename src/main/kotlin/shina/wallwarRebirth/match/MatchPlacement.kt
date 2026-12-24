package shina.wallwarRebirth.match

import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.ArenaRuntime
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingDefinition
import shina.wallwarRebirth.building.BuildingFootprints
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.tutorial.TutorialManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

object MatchPlacement {
    /** 教学场地共享维度，工人落脚点和指派目标必须属于本队的场地。 */
    internal fun insideTeamMap(level: Level, team: String, pos: BlockPos): Boolean {
        if (TutorialManager.isTutorialWorld(level)) {
            return TutorialManager.sessionByTeam(team)?.bounds?.contains(pos) == true
        }
        if (!Match.isArena(level)) return true
        val min = -Match.mapSize / 2
        val max = min + Match.mapSize
        return pos.x in min until max && pos.z in min until max
    }

    fun rejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        facing: Direction,
        team: String,
        independent: Boolean = false,
        farmSpacing: Double = MatchRules.FARMLAND_PLACEMENT_SPACING,
    ): String? {
        if (!Match.isArena(level)) return null
        if (TutorialManager.isTutorialWorld(level)) {
            return tutorialRejection(level, origin, definition, facing, team)
        }
        if (Match.phase != Match.Phase.LOBBY && !Match.isFight()) return "现在不能放置"
        if (team != WallwarTeams.RED && team != WallwarTeams.BLUE) return "没有队伍"
        val cells = BuildingFootprints.cells(definition, origin, facing)
        if (cells.any { ArenaRuntime.restricted(level, it) }) {
            return "该地形区域不能放置建筑"
        }
        val border = level.worldBorder
        val first = -Match.mapSize / 2
        val last = first + Match.mapSize - 1
        val clearance = MatchRules.BUILDING_BORDER_CLEARANCE
        val minX = maxOf(border.minX, first + 1.0) + clearance
        val minZ = maxOf(border.minZ, first + 1.0) + clearance
        val maxX = minOf(border.maxX, last.toDouble()) - clearance
        val maxZ = minOf(border.maxZ, last.toDouble()) - clearance
        if (cells.any { it.x < minX || it.x + 1 > maxX || it.z < minZ || it.z + 1 > maxZ }) {
            return "建筑须与边界至少间隔${clearance}格"
        }
        if (definition.id == Buildings.FARMLAND.id && SiteCores.inLevel(level).any {
                it.buildingId == Buildings.FARMLAND.id && it.health > 0 && it.blockPos != origin &&
                    Match.horizontal(origin, it.blockPos) <= farmSpacing
            }) {
            return "${farmSpacing.toInt()}格内已有其他农田"
        }
        val bases = Match.bases()
        if (bases.isEmpty()) return "基地尚未就位"
        for (cell in cells) {
            if (bases.any { chebyshev(cell, it.second) <= MatchRules.BASE_FORBID }) return "离基地太近"
        }
        if (bases.none { it.first == team }) return "没有队伍"
        if (independent) return null
        val terrain = ArenaRuntime.constructionTerrain(level)
        if (terrain != null && terrain.crossesSummit(origin, cells)) return "建筑占地不能横跨峰顶断崖"
        var obstructed = false
        val connected = hasNearbyBuilding(level, origin, { core ->
            val reachable = terrain == null || terrain.canExtend(core.blockPos, origin)
            if (!reachable) obstructed = true
            reachable
        }) { friendly(it, team) }
        if (!connected) {
            if (obstructed) return if (terrain?.city != null) "请绕过残墙或击破腐木栅栏，沿通路延伸建筑"
                else "请沿山路延伸建筑，登顶需击碎冰墙"
            val landing = ArenaBridges.nearLanding(level, origin)
            if (!landing || cells.none { hasFriendlyNearby(level, it, team) }) return "只能放在己方建筑 16 格内"
        }
        return null
    }

    private fun friendly(core: SiteCoreBlockEntity, team: String) =
        core.team == team && core.buildingId != Buildings.MINERAL_REACTOR.id && !core.commandPost

    fun hasFriendlyNearby(level: ServerLevel, origin: BlockPos, team: String): Boolean =
        hasNearbyBuilding(level, origin) { friendly(it, team) }

    internal fun hasHostileNearby(level: ServerLevel, origin: BlockPos, team: String): Boolean =
        team.isNotEmpty() && hasNearbyBuilding(level, origin) {
            it.team.isNotEmpty() && WallwarTeams.hostile(team, it.team)
        }

    internal fun deploymentTicks(level: ServerLevel, origin: BlockPos, team: String): Int {
        if (team.isEmpty()) return 0
        val range = MatchRules.BUILDING_PLACE_NEAR
        val center = origin.center
        var friendlyWeight = 0.0
        var hostileWeight = 0.0
        var hasHostile = false
        for (core in SiteCores.inLevel(level)) {
            if (core.buildingId.isEmpty() || core.health <= 0 || core.isRemoved || core.team.isEmpty()) continue
            val distance = nearestDistance(origin, center, core, range) ?: continue
            val weight = deploymentWeight(distance, range)
            when {
                core.team == team -> friendlyWeight += weight
                WallwarTeams.hostile(team, core.team) -> {
                    hasHostile = true
                    hostileWeight += weight
                }
            }
        }
        if (!hasHostile) return 0
        return calculateDeploymentTicks(friendlyWeight, hostileWeight)
    }

    internal fun deploymentWeight(distance: Double, range: Double = MatchRules.BUILDING_PLACE_NEAR): Double =
        0.5 + 0.5 * (1.0 - (distance / range).coerceIn(0.0, 1.0))

    internal fun calculateDeploymentTicks(friendlyWeight: Double, hostileWeight: Double): Int {
        val delta = ((hostileWeight - friendlyWeight) * MatchRules.BUILDING_DEPLOYMENT_STEP_TICKS).roundToInt()
        return (MatchRules.BUILDING_DEPLOYMENT_TICKS + delta).coerceIn(
            MatchRules.BUILDING_DEPLOYMENT_MIN_TICKS,
            MatchRules.BUILDING_DEPLOYMENT_MAX_TICKS,
        )
    }

    private fun nearestDistance(origin: BlockPos, center: Vec3, core: SiteCoreBlockEntity, range: Double): Double? {
        val limitSq = range * range
        var bestSq = footprintDistanceSq(origin, core)
        if (core.partBounds.distanceToSqr(center) <= minOf(bestSq, limitSq)) {
            for (part in core.partPositions) bestSq = minOf(bestSq, origin.distSqr(part))
        }
        return if (bestSq <= limitSq) sqrt(bestSq) else null
    }

    private fun footprintDistanceSq(origin: BlockPos, core: SiteCoreBlockEntity): Double {
        val shape = Buildings.byId(core.buildingId)?.footprint ?: return origin.distSqr(core.blockPos)
        return BuildingFootprints.distanceSq(shape, core.blockPos, core.facingDirection(), origin)
    }

    // Parts can supply the vanilla 3D range, but the walk must start at
    // that same building's ground column. Check at most once per nearby core.
    private inline fun hasNearbyBuilding(
        level: ServerLevel,
        origin: BlockPos,
        connected: (SiteCoreBlockEntity) -> Boolean = { true },
        matches: (SiteCoreBlockEntity) -> Boolean,
    ): Boolean {
        val rangeSq = MatchRules.BUILDING_PLACE_NEAR * MatchRules.BUILDING_PLACE_NEAR
        val center = origin.center
        for (core in SiteCores.inLevel(level)) {
            if (core.buildingId.isEmpty() || core.health <= 0 || !matches(core)) continue
            val nearby = footprintDistanceSq(origin, core) <= rangeSq ||
                (core.partBounds.distanceToSqr(center) <= rangeSq &&
                    core.partPositions.any { origin.distSqr(it) <= rangeSq })
            if (nearby && connected(core)) return true
        }
        return false
    }

    private fun tutorialRejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        facing: Direction,
        team: String,
    ): String? {
        val session = TutorialManager.sessionByTeam(team) ?: return "没有队伍"
        if (!session.isFighting()) return "现在不能放置"
        val cells = BuildingFootprints.cells(definition, origin, facing)
        val clearance = MatchRules.BUILDING_BORDER_CLEARANCE
        val minX = session.bounds.minX + 1 + clearance
        val maxX = session.bounds.maxX - clearance
        val minZ = session.bounds.minZ + 1 + clearance
        val maxZ = session.bounds.maxZ - clearance
        if (cells.any { it.x < minX || it.x > maxX || it.z < minZ || it.z > maxZ }) {
            return "建筑须与边界至少间隔${clearance}格"
        }
        val bases = session.bases()
        for (cell in cells) {
            if (bases.any { chebyshev(cell, it.second) <= MatchRules.BASE_FORBID }) return "离基地太近"
        }
        if (!hasFriendlyNearby(level, origin, team)) return "只能放在己方建筑 16 格内"
        return null
    }

    fun ownHalf(level: ServerLevel, pos: BlockPos, team: String): Boolean {
        if (!Match.isArena(level)) return true
        if (TutorialManager.isTutorialWorld(level)) {
            val session = TutorialManager.sessionByTeam(team) ?: return false
            val own = if (team == session.redTeam) session.redBasePos else session.blueBasePos
            val enemy = if (team == session.redTeam) session.blueBasePos else session.redBasePos
            return Match.horizontal(pos, own) < Match.horizontal(pos, enemy)
        }
        val bases = Match.bases()
        val own = bases.firstOrNull { it.first == team }?.second ?: return false
        val enemy = bases.firstOrNull { it.first != team }?.second ?: return false
        return Match.horizontal(pos, own) < Match.horizontal(pos, enemy)
    }

    private fun chebyshev(a: BlockPos, b: BlockPos): Int = max(abs(a.x - b.x), abs(a.z - b.z))
}
