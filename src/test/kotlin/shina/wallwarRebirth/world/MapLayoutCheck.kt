package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.maps.CoralIslandsMap
import shina.wallwarRebirth.world.maps.PlainsMap
import shina.wallwarRebirth.world.maps.CanyonFortressMap
import shina.wallwarRebirth.world.maps.FrozenHighlandsMap
import shina.wallwarRebirth.world.maps.MossyRuinsMap
import kotlin.math.abs

class MapLayoutCheck {
    @ParameterizedTest
    @ValueSource(ints = [120, 160, 300])
    fun leaveBridgeBeforeTheOneBlockPathToleranceStopsMovement(size: Int) {
        val plan = CoralIslandsMap.layout(size)
        val nav = ArenaNavigation(plan)
        nav.update(plan.bridges)
        for (span in plan.bridges + plan.fixedBridges) {
            for (lane in span.lanes) {
                val first = span.at(1, lane).above()
                val last = span.at(span.length, lane).above()
                check(nav.waypoint(first, span.from) == null)
                check(nav.waypoint(last, span.to) == null)
                check(nav.waypoint(first, span.to) == span.to.above())
                check(nav.waypoint(last, span.from) == span.from.above())
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [120, 160, 300])
    fun recycledDistanceFieldsKeepBridgeAndFloorSeparate(size: Int) {
        val map = CanyonFortressMap.layout(size)
        val routes = requireNotNull(map.terrainRoutes)
        val bridge = map.bridges.single()
        val start = bridge.from.above()
        val goal = bridge.to.above()
        routes.updateBridges(listOf(bridge))
        val floor = map.surface(0, 0)
        val floorWaypoint = routes.waypoint(start, floor)
        val floorDistance = routes.distance(start, floor)
        check(routes.waypoint(start, floor) == floorWaypoint)
        check(floorDistance > bridge.length)
        val distance = routes.distance(start, goal)
        val waypoint = routes.waypoint(start, goal)
        val targets = (-24..24).map { map.surface(24, it) }.filter { routes.reachable(start, it) }
        check(targets.size > 16)
        for (target in targets) {
            val local = routes.waypoint(start, target)
            check(routes.distance(start, target) > 0)
            check(routes.waypoint(start, target) == local)
        }
        check(routes.distance(start, goal) == distance)
        check(routes.waypoint(start, goal) == waypoint)
        check(routes.distance(start, floor) == floorDistance)
        routes.updateBridges(emptyList())
        check(routes.distance(start, goal) > distance)
        check(routes.reachable(floor, map.reactor))
    }

    @ParameterizedTest
    @ValueSource(ints = [120, 160, 300])
    fun islandRoutesTrackDeckConnectivity(size: Int) {
        val plan = CoralIslandsMap.layout(size)
        val nav = ArenaNavigation(plan)
        val fixed = plan.fixedBridges.first { it.id == "red_center_mine" }
        val front = plan.bridges.first { it.id == "red_front" }
        val mid = fixed.at(fixed.length / 2).above()
        val short = front.at(front.length / 2).above()
        nav.update(emptyList())
        check(!nav.reachable(plan.base, mid) && !nav.reachable(mid, plan.base))
        check(nav.reachable(mid, fixed.to))
        check(nav.waypoint(mid, fixed.to) == fixed.to.above())
        check(nav.repairHead(front, mid) == front.to)
        check(nav.repairHead(front, plan.base) == front.from)
        nav.update(listOf(front))
        check(nav.reachable(plan.base, mid) && nav.reachable(short, mid))
        check(nav.waypoint(plan.base, mid) == front.from.above())
        nav.update(emptyList())
        check(!nav.reachable(short, mid) && !nav.reachable(plan.base, mid))
    }

    @ParameterizedTest
    @ValueSource(ints = [120, 160, 300])
    fun bridgeAndBarrierChangesInvalidateRoutes(size: Int) {
        val plan = CanyonFortressMap.layout(size)
        val routes = requireNotNull(plan.terrainRoutes)
        val bridge = plan.bridges.single()
        val start = bridge.from.above()
        val goal = bridge.to.above()
        val width = bridge.length + 1
        // A cached short miss must allow a longer detour and vice versa.
        check(!routes.within(start, goal, width))
        check(routes.within(start, goal, size * 3))
        check(!routes.within(start, goal, width))
        routes.updateBridges(listOf(bridge))
        check(routes.within(start, goal, width))
        check(!routes.within(goal, start, width - 1))
        check(routes.distance(start, goal) == width)
        check(routes.reachable(plan.surface(0, 0), plan.reactor))
        routes.updateBridges(emptyList())
        check(!routes.within(start, goal, width))
        check(routes.distance(start, goal) > width)

        val snow = FrozenHighlandsMap.layout(size)
        val mountain = requireNotNull(snow.terrainRoutes)
        val summit = snow.surface(0, 0)
        check(!mountain.reachable(snow.base, summit))
        snow.open(snow.barriers.first())
        check(mountain.reachable(snow.base, summit))
        val distance = mountain.distance(snow.base, summit)
        check(!mountain.within(summit, snow.base, distance - 1))
        check(mountain.within(summit, snow.base, distance))
    }

    @org.junit.jupiter.api.Test
    fun oldMatchesKeepTheirOriginalResourceAndCollisionLayout() {
        val old = MossyRuinsMap.layout(300, decorated = false)
        val fresh = MossyRuinsMap.layout(300)
        check(old.scenery.sites.isEmpty() && old.ores[old.surface(-13, -13)] == true)
        check(old.base == fresh.base && old.reactor == fresh.reactor)
        check(old.ores.size == fresh.ores.size && old.scatter.size == fresh.scatter.size)
        check(old.ores.filterKeys { it.distSqr(old.base) <= 18 * 18 } ==
            fresh.ores.filterKeys { it.distSqr(fresh.base) <= 18 * 18 })
        check(fresh.scenery.sites == MossyRuinsMap.layout(300).scenery.sites)
    }

    @org.junit.jupiter.api.Test
    fun preGateMatchesKeepTheirRoutesAndDecorations() {
        val previous = MossyRuinsMap.layout(160, decorated = true, gated = true, temple = false)
        check(previous.ores.count { (p, deep) -> deep && previous.city?.get(p) == CityCell.PLAZA } == 288)
        check(previous.scenery.sites.none { it.model == Landmark.TEMPLE })
        val old = MossyRuinsMap.layout(160, decorated = true, gated = false)
        val pocket = old.ores.keys.first { old.city?.get(it) == CityCell.POCKET }
        check(old.ores[pocket] == false && old.barriers.all { it.maxHealth == 40 })
        check(requireNotNull(old.terrainRoutes).reachable(old.base, pocket))
        old.checkScenery()
        val snow = FrozenHighlandsMap.layout(160, decorated = true, gated = false)
        check(snow.barriers.all { it.maxHealth == 50 })
        snow.checkScenery()
    }

    @org.junit.jupiter.api.Test
    fun hostileDeploymentDurationScalesWithControlAndDistance() {
        val near = shina.wallwarRebirth.match.MatchPlacement.deploymentWeight(2.0)
        val far = shina.wallwarRebirth.match.MatchPlacement.deploymentWeight(14.0)
        check(near > far && near <= 1.0 && far >= 0.5)
        check(shina.wallwarRebirth.match.MatchPlacement.calculateDeploymentTicks(near, near) == MatchRules.BUILDING_DEPLOYMENT_TICKS)
        check(shina.wallwarRebirth.match.MatchPlacement.calculateDeploymentTicks(near * 2, far) < MatchRules.BUILDING_DEPLOYMENT_TICKS)
        check(shina.wallwarRebirth.match.MatchPlacement.calculateDeploymentTicks(far, near * 2) > MatchRules.BUILDING_DEPLOYMENT_TICKS)
        check(shina.wallwarRebirth.match.MatchPlacement.calculateDeploymentTicks(10.0, 0.5) == MatchRules.BUILDING_DEPLOYMENT_MIN_TICKS)
        check(shina.wallwarRebirth.match.MatchPlacement.calculateDeploymentTicks(0.5, 10.0) == MatchRules.BUILDING_DEPLOYMENT_MAX_TICKS)
    }

    @org.junit.jupiter.api.Test
    fun largerCitiesReleaseLand() {
        var previous = 1.0
        for (size in 120..300 step 20) {
            val plan = MossyRuinsMap.layout(size)
            val grid = requireNotNull(plan.city)
            val cells = (plan.min..plan.max).sumOf { x ->
                (plan.min..plan.max).count { z -> grid[x, z] == CityCell.GROVE }
            }
            val ratio = cells.toDouble() / (size * size)
            check(ratio < previous) { "Grove coverage grew at $size" }
            previous = ratio
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [120, 140, 160, 180, 200, 220, 240, 260, 280, 300])
    fun checkLayout(size: Int) {
        val plain = PlainsMap.layout(size)
        val coral = CoralIslandsMap.layout(size)
        plain.checkRepeat(PlainsMap.layout(size))
        coral.checkRepeat(CoralIslandsMap.layout(size))
        check(plain.ores.size == coral.ores.size) { "Unequal ore budgets at $size" }
        check(plain.ores.none { (p, deep) -> deep && p.x in -3..2 && abs(p.z) < size / 5 })
        val split = size / 9 + 1
        check(plain.ores[plain.surface(-split, -split)] == true)
        check(plain.ores[plain.surface(split - 1, split - 1)] == true)
        plain.checkScenery()
        coral.checkScenery()
        plain.checkTerrain()
        coral.checkTerrain()
        coral.checkLandings()
        FrozenHighlandsMap.layout(size).checkHighlands()
        CanyonFortressMap.layout(size).checkCanyon()
        MossyRuinsMap.layout(size).checkRuins()
    }
}

private fun ArenaLayout.checkRepeat(other: ArenaLayout) {
    check(ores == other.ores && scatter == other.scatter && scenery.sites == other.scenery.sites)
    val perKind = (size - 6) * (size - 6) / 128 * 2
    check(scatter.size == perKind * 2 && scatter.values.count { it } == perKind)
    for ((p, iron) in scatter) {
        check(scatter[mirror(p)] == iron && p == surface(p.x, p.z))
        check(p !in ores && !reserved(p) && island(p.x, p.z) !in listOf(0, 9))
    }
    for (x in min..max) for (z in min..max) {
        check(island(x, z) == other.island(x, z) && surface(x, z) == other.surface(x, z))
    }
}

private fun ArenaLayout.checkTerrain() {
    check(ores.all { (p, deep) -> ores[mirror(p)] == deep })
    val islands = mutableSetOf<Int>()
    for (x in min..max) for (z in min..max) {
        val p = surface(x, z)
        val q = mirror(p)
        val id = island(x, z)
        check((id == 0) == (island(q.x, q.z) == 0) && q == surface(q.x, q.z))
        if (id == 0) continue
        islands += id
        for (next in listOf(p.east(), p.south(), p.south().east(), p.south().west())) {
            val other = island(next.x, next.z)
            if (other == 0) continue
            check(id == other && abs(p.y - surface(next.x, next.z).y) <= 1) { "Touching islands or cliff at $size $p" }
        }
    }
    check(islands.size == if (ocean) 9 else 1)
}

private fun ArenaLayout.checkLandings() {
    val spans = bridges + fixedBridges
    // Every landing must physically connect to its island, not just share its numeric ID.
    for ((id, heads) in spans.flatMap { it.heads }.groupBy { island(it.x, it.z) }) {
        val queue = ArrayDeque(listOf(heads.first()))
        val seen = mutableSetOf(heads.first())
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            for (n in listOf(p.north(), p.east(), p.south(), p.west())) {
                if (island(n.x, n.z) != id) continue
                val cell = surface(n.x, n.z)
                if (seen.add(cell)) queue.add(cell)
            }
        }
        check(heads.all { it in seen }) { "Detached landing $id at $size" }
        check(ores.keys.filter { island(it.x, it.z) == id }.all { it in seen })
    }
    val occupied = spans.flatMap { it.heads }.toMutableSet()
    fun reserve(center: BlockPos, rx: Int, rz: Int, id: Int) {
        for (x in -rx..rx) for (z in -rz..rz) {
            val p = center.offset(x, 0, z)
            check(island(p.x, p.z) == id && p !in ores && occupied.add(p)) { "No space at $size $p" }
        }
    }

    val home = base.below()
    reserve(home, 3, 3, 1)
    reserve(home.offset(-10, 0, 8), 3, 3, 1)
    reserve(home.offset(6, 0, 11), 5, 4, 1)
    reserve(reactor.below(), 3, 3, 4)
    reserve(surface(0, 0), 4, 4, 9)
    check(bridges.filter { it.startsBroken }.map { it.id }.toSet() == setOf("red_rear", "blue_rear"))
    fun edge(span: BridgeSpan) = island(span.from.x, span.from.z) to island(span.to.x, span.to.z)
    check(bridges.map(::edge).toSet() == setOf(1 to 9, 1 to 3, 1 to 4, 5 to 9, 5 to 7, 5 to 8))
    check(fixedBridges.map(::edge).toSet() == setOf(9 to 2, 9 to 6, 3 to 2, 4 to 6, 7 to 6, 8 to 2))
    check(spans.size == 12 && spans.distinctBy { it.id }.size == 12)
    val deposits = ores.keys.groupingBy { island(it.x, it.z) }.eachCount()
    check(deposits.keys == setOf(1, 2, 3, 5, 6, 7) && deposits[1] == deposits[3])
    for (span in fixedBridges) {
        check(!span.startsBroken && span.length > 0 && span.deck.size == span.length * 9)
        check(fixedBridges.any { it.from == mirror(span.from) && it.to == mirror(span.to) })
        check(span.deck.all { fixedAt(it) == span && !isBuildForbidden(it.above()) &&
            protected(it) && protected(it.below(5)) && !protected(it.above()) })
    }
    check(bridges.all { span -> span.deck.all { isBuildForbidden(it) && !protected(it) } })
    check(isBuildForbidden(surface(min + 2, min + 2)))
    val reachable = mutableSetOf(island(base.x, base.z))
    val ends = spans.filterNot { it.startsBroken }.map(::edge)
    do {
        val before = reachable.size
        for ((a, b) in ends) {
            if (a in reachable) reachable.add(b)
            if (b in reachable) reachable.add(a)
        }
    } while (reachable.size > before)
    check(reachable == (1..9).toSet()) { "Unreachable island at $size" }
    for (span in bridges) {
        check(bridges.any { it.from == mirror(span.from) && it.to == mirror(span.to) })
        val from = island(span.from.x, span.from.z)
        val to = island(span.to.x, span.to.z)
        check(from != to && span.deck.size == 5 * span.length)
        // 3×3 footprints behind both protected heads. Placement measures to the nearest friendly part.
        val far = span.at(span.length + 3)
        check(span.at(-1).distSqr(far) <= MatchRules.BUILDING_PLACE_NEAR * MatchRules.BUILDING_PLACE_NEAR)
        for (side in -1..1) for (step in 1..3) {
            val a = span.at(-step, side)
            val b = span.at(span.length + 1 + step, side)
            check(island(a.x, a.z) == from && island(b.x, b.z) == to && a !in ores && b !in ores) {
                "Blocked landing at $size ${span.id} $a $b"
            }
        }
    }
}

private fun ArenaLayout.checkScenery() {
    check(scenery.sites.isNotEmpty()) { "No scenery on $theme $size" }
    val occupied = hashSetOf<BlockPos>()
    val deck = (bridges + fixedBridges).flatMap { it.deck }.map { it.atY(0) }.toSet()
    for (site in scenery.sites) {
        check(site.model.submerged == ocean)
        for (offset in site.model.blocks.keys) {
            val p = site.at(offset)
            for (q in listOf(p, mirror(p))) {
                val floor = surface(q.x, q.z)
                check(occupied.add(q) && protected(q) == !gated && isBuildForbidden(q) == !gated)
                check(q.atY(0) !in deck && floor !in ores && floor !in scatter && floor !in paths)
                check(reserved(q) && !blocked(q))
                if (ocean) check(island(q.x, q.z) == 0)
                if (city != null) check(city[q] == if (site.model == Landmark.TEMPLE) CityCell.PLAZA else CityCell.COURT)
                if (!ocean && q.y <= floor.y + 2) check(floor in scenery.solid)
            }
        }
    }
    if (ocean) check(scenery.sites.any { it.model == Landmark.WRECK }) { "Missing wreck $size" }
}

private fun ArenaLayout.checkExpansion(count: Int, hp: Int) {
    checkScenery()
    val budget = (size - 6) * (size - 6) / 128 * if (city != null) 4 else 2
    check(scatter.size == 2 * budget && scatter.values.count { it } == budget)
    for ((p, iron) in scatter) {
        check(scatter[mirror(p)] == iron && !reserved(p) && !isBuildForbidden(p))
        check(p !in ores && p == surface(p.x, p.z))
    }
    if (!gated && size in listOf(120, 160, 300)) checkBuildingChain()
    check(ores.size == 960 && ores.all { (p, deep) -> ores[mirror(p)] == deep && !reserved(p) })
    check(ores.keys.none { protected(it) || protected(it.above()) })
    check(barriers.size == count && barriers.all { it.maxHealth == hp })
    val parts = barriers.flatMap { it.blocks }.toSet()
    check(parts.all { mirror(it) in parts && isBuildForbidden(it) && !protected(it) })
    for (x in min..-1) for (z in min..max) {
        val p = surface(x, z)
        check(mirror(p) == surface(-1 - x, -1 - z))
    }
    if (canyon) {
        check(base.x == min + 1 + MatchRules.BASE_INSET && base.z == 0 && mirror(base).z == -1)
        check(reactor.x == 0 && reactor.z - min == 20 && reactor.y == 61)
    }
    if (city != null) {
        val travel = requireNotNull(terrainRoutes)
        check(travel.waypoint(base, mirror(base)) != null)
        for (g in listOf(reactor, mirror(reactor), mirror(base), surface(0, 0), ores.keys.first { city[it] == CityCell.POCKET })) {
            var p = base
            val steps = mutableSetOf<BlockPos>()
            while (true) {
                p = travel.waypoint(p, g) ?: break
                check(steps.add(p) && !isBuildForbidden(p)) { "Street loop $p to $g" }
                check(p.x != g.x || p.z != g.z) { "Waypoint inside destination $g at $size" }
            }
        }
    }
    val routes = requireNotNull(terrainRoutes)
    check(routes.reachable(base, reactor) && routes.reachable(mirror(base), reactor))
    check(routes.reachable(base, mirror(base)))
    if (theme == ArenaTheme.FROZEN_HIGHLANDS) {
        check(!routes.reachable(base, surface(0, 0))) { "Unsealed summit $size" }
    }
    if (gated) checkGateAccess()
    val preOpenDist = if (canyon) routes.distance(base, mirror(base)) else -1
    for (span in barriers) {
        if (!gated) open(span)
        check(span.blocks.none(::blocked))
        if (!canyon) check(span.blocks.none(::isBuildForbidden))
    }
    if (gated) checkBuildingChain()
    if (canyon) {
        val postOpenDist = routes.distance(base, mirror(base))
        check(postOpenDist in 1 until preOpenDist) { "Main bridge barrier did not shorten canyon route at $size ($preOpenDist -> $postOpenDist)" }
    }
}

// Check both directions against the same terrain service used by MatchPlacement.
// Breaking the first gate must not authorize a shortcut through the opposite one.
private fun ArenaLayout.checkGateAccess() {
    val routes = requireNotNull(terrainRoutes)
    val grid = city
    if (grid != null) {
        for (left in listOf(true, false)) {
            val room = (min..max).flatMap { x ->
                if ((x < 0) != left) emptyList() else (min..max).filter { z -> grid[x, z] == CityCell.POCKET }
                    .map { z -> surface(x, z) }
            }
            check(room.size >= 380)
            check(room.count { ores[it] == true } == 96)
            check(room.none { routes.reachable(base, it) || routes.reachable(mirror(base), it) })
            val lanes = barriers.first { (it.blocks.first().x < 0) == left }.blocks.map { it.x }.toSet()
            check(lanes.size == 6 && room.filter { it.x in lanes }.none { it in ores || it in scatter })
            check(room.all { p ->
                listOf(p.north(), p.south(), p.east(), p.west()).all { q ->
                    grid[q] in setOf(CityCell.POCKET, CityCell.GATE) || (wallHeight[q] ?: 0) >= 4
                }
            })
        }
    }
    fun endpoints(span: BarrierSpan): Pair<BlockPos, BlockPos> {
        if (grid == null) {
            val peak = 18 + (size - 120) / 15
            val a = surface(-7, -peak - 2)
            val b = surface(-12, -peak + 6)
            return if (span.blocks.first().x < 0) a to b else mirror(a) to mirror(b)
        }
        val mid = span.blocks[span.blocks.size / 2]
        val dir = if ((mid.z < 0) != span.id.contains("inner")) 1 else -1
        return surface(mid.x, mid.z - 4 * dir) to surface(mid.x, mid.z + 6 * dir)
    }
    for (gate in barriers) {
        val (a, b) = endpoints(gate)
        check(a.distSqr(b) <= 256 && !isBuildForbidden(a) && !isBuildForbidden(b)) { "Blocked gate approach ${gate.id} $size $a $b" }
        check(!canExtend(a, b) && !canExtend(b, a)) { "Leaking gate ${gate.id} $size" }
        open(gate)
        check(canExtend(a, b) && canExtend(b, a)) { "Blocked entrance ${gate.id} $size" }
        check(routes.reachable(base, b) && routes.reachable(mirror(base), b))
        if (grid != null) {
            check(ores.keys.filter { grid[it] == CityCell.POCKET && (it.x < 0) == (b.x < 0) }
                .all { routes.reachable(base, it) })
        }
    }
}

// Find a continuous chain of non-overlapping 3x3 relay sites, measuring centre to centre
// in all three axes. Sample ordinary ground on a grid and include the narrow landing pads.
private fun ArenaLayout.checkBuildingChain() {
    val pending = mutableSetOf<BlockPos>()
    val buildings = listOf(base, mirror(base), reactor, mirror(reactor))
    fun site(p: BlockPos) {
        if (buildings.any { maxOf(abs(p.x - it.x), abs(p.z - it.z)) <= 5 }) return
        for (dx in -1..1) for (dz in -1..1) {
            val q = p.offset(dx, 0, dz)
            if (q != surface(q.x, q.z) || q in ores || q in scatter || isBuildForbidden(q.above())) return
        }
        if (gated && p in scenery.solid) return
        pending += p
    }
    for (x in min + 5..max - 5 step 4) for (z in min + 5..max - 5 step 4) site(surface(x, z))
    for (span in crossings) {
        site(surface(span.span.first - 2, span.z))
        site(surface(span.span.last + 2, span.z))
    }
    for (p in paths) site(p)
    val queue = ArrayDeque(listOf(base.below()))
    val seen = mutableSetOf<BlockPos>()
    while (queue.isNotEmpty()) {
        val a = queue.removeFirst()
        seen += a
        val candidates = pending.iterator()
        while (candidates.hasNext()) {
            val b = candidates.next()
            if (a.distSqr(b) > MatchRules.BUILDING_PLACE_NEAR * MatchRules.BUILDING_PLACE_NEAR ||
                maxOf(abs(a.x - b.x), abs(a.z - b.z)) < 3) continue
            if (!canExtend(a, b)) continue
            queue.addLast(b)
            candidates.remove()
        }
    }
    check(seen.any { it.distSqr(mirror(base).below()) <= 256 }) { "Broken expansion chain $theme $size" }
    if (theme == ArenaTheme.FROZEN_HIGHLANDS) check(seen.any { it.y == 78 })
    if (city != null) {
        check(seen.any { city[it] == CityCell.PLAZA })
        for (left in listOf(true, false)) {
            check(seen.any { city[it] == CityCell.POCKET && (it.x < 0) == left }) { "No 3x3 mining relay at $size" }
        }
    }
}

private fun ArenaLayout.checkHighlands() {
    val ramp = paths.first { it.y == 76 && it.x == -10 }
    val step = surface(ramp.x, ramp.z + 1)
    check(step.y == 77 && !crossesSummit(ramp, setOf(ramp, step)))
    val ledge = paths.filter { it.y == 75 }.minBy { it.x }
    check(surface(ledge.x - 1, ledge.z).y == 78)
    check(crossesSummit(ledge, setOf(ledge, ledge.west())))
    checkExpansion(2, 30)
    check(base.y == 68 && reactor.y == 68 && surface(0, 0).y == 78)
    val routes = requireNotNull(terrainRoutes)
    check(routes.reachable(base, surface(0, 0))) {
        val row = paths.filter { it.y in listOf(65, 69, 72, 74, 78) && it.x < 0 }.groupBy { it.y }
        "No summit access $size " + row.mapValues { (_, ps) -> ps.count { routes.reachable(it, base) } }
    }
    check(ores.filterValues { it }.keys.all { it.y == 78 } && ores[surface(0, 0)] == true)
    check(ores.keys.count { it.y == 72 } == 192)
    for (h in listOf(66, 68, 70, 72, 74, 76)) {
        check((min..-1).any { x -> (min..max).any { z ->
            val p = surface(x, z)
            p.y == h && p !in paths && p !in ores && scenery.ice(p) != null
        } }) { "Discontinuous glacier at height $h on $size" }
    }
    val ice = mutableSetOf<BlockPos>()
    for (x in min..max) for (z in min..max) {
        val p = surface(x, z)
        if (p.y == 64) ice += p
    }
    fun continuous(cells: Set<BlockPos>): Boolean {
        val left = cells.toMutableSet()
        val queue = ArrayDeque(listOf(cells.first()))
        left.remove(cells.first())
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            for (q in listOf(p.east(), p.west(), p.south(), p.north())) if (left.remove(q)) queue.addLast(q)
        }
        return left.isEmpty()
    }
    check(continuous(ice)) { "Broken ice loop at $size" }
    check(continuous(ores.filterValues { it }.keys)) { "Split summit vein at $size" }
    check(barriers.all { it.blocks.size == 20 })
    var diggableMid = 0
    var diggableSummit = 0
    for (x in min..-1) for (z in min..max) {
        val p = surface(x, z)
        if (p.y == 64) check(isBuildForbidden(p) && protected(p) && x >= min + 12)
        if (p.y >= 72) check(p !in scatter)
        if (p in paths || p.y in listOf(70, 74, 76)) check(protected(p)) { "Unprotected slope/path at $size $p" }
        if ((p.y == 72 || p.y == 78) && p !in ores && !protected(p)) {
            check(!protected(p.below()) && protected(p.below(2))) { "Unexpected plateau depth at $size $p" }
            if (p.y == 72) diggableMid++ else diggableSummit++
        }
    }
    check(diggableMid > 100 && diggableSummit > 100) { "Too few diggable plateau cells at $size ($diggableMid / $diggableSummit)" }
    for (span in barriers) {
        val row = span.blocks.map { it.x to it.z }.distinct()
        val xs = row.map { it.first }
        val z = row.first().second
        for (edgeX in listOf(xs.min() - 1, xs.max() + 1)) {
            val lip = surface(edgeX, z)
            check(lip.y == 78 && protected(lip)) { "Unprotected ice-wall lip at $size $lip" }
        }
    }
    check((min..-1).count { surface(it, 0).y == 64 } in 5..6)
    val foot = 35 + (size - 120) / 5
    val peak = 18 + (size - 120) / 15
    for (i in 0..24) {
        val row = paths.filter { it.z == i - 12 && it.x <= -foot + 15 }
        check(row.size >= 5 && row.all { it.y in 65..72 })
        if (i > 0) check(row.count { p ->
            val prev = surface(p.x, p.z - 1)
            prev in paths && p.y - prev.y in 0..1
        } >= 4)
    }
    checkRelay(surface(-foot - 8, -11), surface(-foot + 6, -11))
    checkRelay(surface(-foot + 6, -11), surface(-foot + 9, 1))
    checkRelay(surface(-foot + 9, 1), surface(-foot + 12, 11))
    checkRelay(surface(-7, -peak - 2), surface(-12, -peak + 6))
    val midOre = ores.keys.first { it.y == 72 }
    for (goal in listOf(midOre, surface(0, 0), mirror(base))) {
        var cur = base
        val seen = mutableSetOf<BlockPos>()
        while (true) {
            val next = routes.waypoint(cur, goal) ?: break
            check(seen.add(next)) { "Highlands waypoint loop at $size $next -> $goal" }
            check(surface(next.x, next.z) !in ores) { "Highlands waypoint landed on tall ore at $size $next" }
            cur = next
        }
    }
}

private fun ArenaLayout.checkRelay(a: BlockPos, b: BlockPos) {
    check(a.distSqr(b) <= MatchRules.BUILDING_PLACE_NEAR * MatchRules.BUILDING_PLACE_NEAR)
    for (p in listOf(a, b)) for (dx in -1..1) for (dz in -1..1) {
        val q = p.offset(dx, 0, dz)
        check(!isBuildForbidden(q.above()) && q == surface(q.x, q.z) && q !in ores && q !in scatter) {
            "Blocked relay at $size $q from $a to $b"
        }
    }
}

private fun ArenaLayout.checkCanyon() {
    checkExpansion(2, 45)
    check(!ocean && base.x <= -43 && base.y == 69)
    val span = bridges.single()
    check(span.startsBroken && span.length == 12 && span.deck.size == 60 && span.deck.all { it.z in -2..2 && isBuildForbidden(it) })
    check(island(span.from.x, 0) == 1 && island(span.to.x, 0) == 2)
    check(crossings.size == 2 && crossings.all { it.main && it.barrierId != null })
    for (span in crossings) for (z in span.rows) {
        for (x in span.span) check(protected(BlockPos(x, 68, z))) { "Missing bridge $x $z" }
        val a = surface(span.span.first - 2, z)
        val b = surface(span.span.last + 2, z)
        check(a.y == 68 && b.y == 68 && a.distSqr(b) <= 256 && a !in ores && b !in ores)
    }
    for (x in -6..5) check(surface(x, 0).y == 60 && isBuildForbidden(surface(x, 0)))
    for (span in crossings) checkRelay(surface(span.span.first - 2, span.z), surface(span.span.last + 2, span.z))
    check(ores.filterValues { it }.keys.all { it.y == 72 } && ores.keys.count { it.y == 72 } == 512)
    check(ores.filterValues { !it }.size == 448)
    for (side in listOf(-1, 1)) {
        for (u in 5..24) {
            val x = if (side < 0) -u - 1 else u
            val row = paths.filter { it.x == x && it.z < 0 && it.z <= reactor.z + 2 && it.z >= reactor.z - 10 }.sortedBy { it.z }
            check(row.size == 5 && row.last().z - row.first().z == 4)
            check(row.all { it.y == row.first().y })
            if (u > 5) check(row.count { it.offset(-side, 0, 0).let { q ->
                val prev = surface(q.x, q.z)
                prev in paths && it.y - prev.y in 0..1
            } } >= 4)
        }
    }
    for (z in listOf(min + 2, max - 2)) {
        check(surface(min + 2, z).y == 72)
        check(surface(min + 19, z).y == 72 && surface(min + 2, if (z < 0) min + 19 else max - 19).y == 72)
    }
    for (z in reactor.z - 3..reactor.z + 3) {
        check((-8..7).all { x -> surface(x, z).y == 60 })
    }
    for (z in reactor.z + 4..-1) {
        val floor = (min..max).count { x -> surface(x,z).y == 60 }
        check(floor in 10..12) { "Valley floor $size $z $floor" }
        val width = (min..max).count { x -> surface(x,z).y < 68 }
        if (z < -8 && crossings.all { abs(z - it.z) > 9 }) check(width in 18..22)
    }
    for (span in crossings) {
        check(span.rows.count() == if (span.main) 7 else 4)
        for (row in span.rows) check((min..max).count { x -> surface(x, row).y < 68 } == 12)
    }
    val route = requireNotNull(terrainRoutes)
    for (x in listOf(base.x - 3, mirror(base).x + 3)) for (z in listOf(base.x - 2, -1 - base.x + 2)) {
        val ore = surface(x, z)
        check(ores[ore] == true && ore.y == 72 && route.reachable(if (x < 0) base else mirror(base), ore)) {
            "Inaccessible deep mesa at $size $ore"
        }
    }
    check(route.reachable(surface(0, 0), base) && route.reachable(surface(0, 0), mirror(reactor)))
    check(route.reachable(base, mirror(reactor)) && route.reachable(mirror(base), mirror(reactor)))
}

private fun ArenaLayout.checkRuins() {
    checkExpansion(4, 20)
    val grid = requireNotNull(city)
    check(base.x == base.z && reactor.x == base.x + 3 && reactor.z == -1 - reactor.x)
    val roads = setOf(CityCell.STREET, CityCell.ALLEY, CityCell.GATE)
    for (x in min + 1 until max) for (z in min + 1 until max) {
        val p = surface(x, z)
        check(grid[p] == grid[mirror(p)])
        check(p.y == MossyRuinsMap.LAND || (grid[p] == CityCell.COURT || grid[p] == CityCell.GROVE) && p.y == MossyRuinsMap.LAND + 1)
        if (grid[p] in roads) check(p !in ores && p !in scatter && p !in walls)
        if (grid[p] == CityCell.WALL) {
            val h = wallHeight.getValue(p)
            check(h in 2..5 && isBuildForbidden(p.above(4)) && (1..h).all { protected(p.above(it)) } && !protected(p.above(h+1)))
        }
    }
    for (i in min + 1 until max) {
        for (j in min + 1..min + 10) check(grid[i, j] == CityCell.STREET && grid[j, i] == CityCell.STREET)
        if (i in min + 11 until -(size / 7).coerceIn(22, 36)) {
            for (j in -6..5) {
                val bay = i in min + 11..min + 17 && j in -5..4
                check(grid[i, j] == (if (bay) CityCell.COURT else CityCell.ALLEY))
                check(grid[j, i] == CityCell.ALLEY)
            }
        }
    }
    val shrine = scenery.sites.single { it.model == Landmark.TEMPLE }
    check(shrine.anchor == surface(0, 0))
    check(shrine.model.blocks.keys.all { it.y > 5 || (it.x <= -5 && it.z !in -4..3) })
    check(shrine.model.blocks.keys.maxOf { it.y } == 12)
    val deep = ores.filterValues { it }.keys
    check(deep.size == 288)
    check(deep.count { it.x in min + 11..min + 17 && it.z in -5..4 } == 48)
    for (x in min + 11..min + 22) for (z in -11..10) {
        if (z !in -5..4) check(grid[x, z] == CityCell.ALLEY)
    }
    check(ores.none { (p, rich) -> grid[p] == CityCell.PLAZA && rich })
    check(ores.count { (p, deep) -> deep && grid[p] == CityCell.POCKET } == 192)
    check(barriers.all { it.blocks.size == MatchRules.RUINS_WALL_HEIGHT * 6 })
    for (x in listOf(-1, 1)) for (z in listOf(-1, 1)) {
        check(ores.count { (p, rich) -> !rich && grid[p] == CityCell.PLAZA && p.x * x > 0 && p.z * z > 0 } == 32)
    }
    val dead = (min..max).sumOf { x -> (min..max).count { z -> grid[x,z] in setOf(CityCell.GROVE, CityCell.POOL, CityCell.WALL) } }
    check(dead * 100 <= size * size * (if (size >= 300) 15 else 25)) { "Sealed area $size $dead" }
    for (x in -7..6) for (z in -7..6) check(surface(x, z) !in ores && surface(x,z) !in scatter)
    val mine = (size / 7).coerceIn(22, 36) * 3 / 5
    for (x in listOf(-mine, mine - 1)) for (z in listOf(-mine, mine - 1)) {
        check(ores[surface(x,z)] == false)
    }
    check((1..7).all { grid[reactor.x, reactor.z - it] != CityCell.WALL || it == 7 })
    check(grid[reactor.x, reactor.z - 8] == CityCell.WALL)
    check(listOf(reactor.west(8), reactor.east(8), reactor.south(8)).none { grid[it] == CityCell.WALL })
    check((base.x..-1).any { grid[it, it] == CityCell.WALL })
    check(wallHeight.values.toSet() == (2..5).toSet())
    check((min..-1).any { x -> (min..max).any { z -> grid[x,z] == CityCell.POOL } })
}
