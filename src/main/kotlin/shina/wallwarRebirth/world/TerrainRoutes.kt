package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import kotlin.math.abs
import shina.wallwarRebirth.world.maps.CanyonFortressMap

/** Long trips need bends outside a mob's normal path search radius. Vanilla navigation
 * still handles the last stretch, players' buildings, mining and local collisions. */
internal class TerrainRoutes(private val plan: ArenaLayout) {
    private val n = plan.size
    private val area = n * n
    private val queue = IntArray(if (plan.canyon) area * 2 else area)
    private val neighbors = intArrayOf(-1, 1, -n, n)
    private val routes = LinkedHashMap<Int, IntArray>(16, 0.75f, true)
    private var layers: IntArray? = null
    private var openBridges = emptyList<BridgeSpan>()
    private val component = IntArray(queue.size)
    private val localDistance = IntArray(queue.size) { -1 }

    fun updateBridges(open: List<BridgeSpan>) {
        if (openBridges == open) return
        openBridges = open
        invalidate()
    }

    fun invalidate() {
        layers = null
        routes.clear()
        component.fill(0)
    }

    private fun index(x: Int, z: Int) = (x - plan.min) * n + z - plan.min
    private fun x(i: Int) = i % area / n + plan.min
    private fun z(i: Int) = i % n + plan.min

    // Index the valley floor and overhead spans independently. A boulder blocks the deck only.
    private fun elevations(): IntArray {
        layers?.let { return it }
        val h = IntArray(queue.size)
        for (x in plan.min + 1 until plan.max) for (z in plan.min + 1 until plan.max) {
            val p = plan.surface(x, z)
            if (p in plan.scenery.solid) continue
            when (plan.city?.get(p)) {
                CityCell.GROVE, CityCell.WALL, CityCell.POOL -> continue
                else -> if (!plan.canyon && plan.blocked(p)) continue
            }
            // Ore deposits rise one block above the ground column.
            h[index(x, z)] = if (p in plan.ores) p.y + 1 else p.y
        }
        for (span in plan.crossings) for (x in span.span) for (z in span.rows) {
            val i = index(x, z)
            if (span.pier(x)) h[i] = 0
            if (!plan.blocked(plan.surface(x, z))) h[i + area] = CanyonFortressMap.LAND
        }
        if (plan.canyon) for (span in openBridges) for (p in span.deck) h[index(p.x, p.z) + area] = p.y
        layers = h
        return h
    }

    private fun node(p: BlockPos, h: IntArray): Int {
        val i = index(p.x, p.z)
        return if (plan.canyon && h[i + area] > 0 && p.y >= h[i + area]) i + area else i
    }

    private fun step(i: Int, delta: Int, h: IntArray): Int {
        val j = i + delta
        if (abs(h[i] - h[j]) <= 1) return j
        if (!plan.canyon) return -1
        val other = if (j >= area) j - area else j + area
        return if (abs(h[i] - h[other]) <= 1) other else -1
    }

    private fun distances(target: Int, h: IntArray): IntArray {
        routes[target]?.let { return it }
        val distance = IntArray(h.size) { -1 }
        distance[target] = 0
        queue[0] = target
        var head = 0
        var tail = 1
        while (head < tail) {
            val at = queue[head++]
            for (delta in neighbors) {
                val next = step(at, delta, h)
                if (next >= 0 && distance[next] < 0) {
                    distance[next] = distance[at] + 1
                    queue[tail++] = next
                }
            }
        }
        if (routes.size == 16) routes.remove(routes.keys.first())
        routes[target] = distance
        return distance
    }

    fun distance(source: BlockPos, goal: BlockPos): Int {
        if (plan.island(source.x, source.z) == 0 || plan.island(goal.x, goal.z) == 0) return -1
        val h = elevations()
        val start = node(source, h)
        val end = node(goal, h)
        if (h[start] == 0 || h[end] == 0) return -1
        return distances(end, h)[start]
    }

    // Mining can inspect hundreds of candidate ore columns. Label each connected
    // region once, without building (and evicting) a distance field per ore block.
    fun reachable(source: BlockPos, goal: BlockPos): Boolean {
        if (plan.island(source.x, source.z) == 0 || plan.island(goal.x, goal.z) == 0) return false
        val h = elevations()
        val start = node(source, h)
        val end = node(goal, h)
        if (h[start] == 0 || h[end] == 0) return false
        if (component[start] == 0) {
            val id = start + 1
            component[start] = id
            queue[0] = start
            var head = 0
            var tail = 1
            while (head < tail) {
                val at = queue[head++]
                for (delta in neighbors) {
                    val next = step(at, delta, h)
                    if (next < 0 || component[next] != 0) continue
                    component[next] = id
                    queue[tail++] = next
                }
            }
        }
        return component[start] == component[end]
    }

    // Moving targets rarely reuse a cached destination. Stop at the aggro radius
    // and clear only the visited cells. All searches run on the server thread.
    fun within(source: BlockPos, goal: BlockPos, limit: Int): Boolean {
        if (abs(source.x - goal.x) + abs(source.z - goal.z) > limit || !reachable(source, goal)) return false
        val h = elevations()
        val start = node(source, h)
        val end = node(goal, h)
        routes[end]?.let { return it[start] in 0..limit }
        queue[0] = start
        localDistance[start] = 0
        var head = 0
        var tail = 1
        while (head < tail && localDistance[end] < 0) {
            val at = queue[head++]
            if (localDistance[at] >= limit) break
            for (delta in neighbors) {
                val next = step(at, delta, h)
                if (next < 0 || localDistance[next] >= 0) continue
                localDistance[next] = localDistance[at] + 1
                queue[tail++] = next
            }
        }
        val reached = localDistance[end] >= 0
        for (i in 0 until tail) localDistance[queue[i]] = -1
        return reached
    }

    private fun blockedSides(cell: Int, h: IntArray): Int {
        var blocked = 0
        for (delta in neighbors) {
            if (step(cell, delta, h) < 0) blocked++
        }
        return blocked
    }

    private fun hasTallOre(cell: Int): Boolean =
        plan.surface(x(cell), z(cell)) in plan.ores

    private fun onPath(cell: Int): Boolean =
        plan.paths.isNotEmpty() && plan.surface(x(cell), z(cell)) in plan.paths

    fun waypoint(source: BlockPos, goal: BlockPos): BlockPos? {
        if (plan.island(source.x, source.z) == 0 || plan.island(goal.x, goal.z) == 0) return null
        val h = elevations()
        var at = node(source, h)
        val target = node(goal, h)
        if (h[at] == 0 || h[target] == 0) return null
        val dx = goal.x - source.x
        val dz = goal.z - source.z
        val length = maxOf(abs(dx), abs(dz))
        var previous = at
        var prevX = source.x
        var prevZ = source.z
        var clearLine = true
        for (i in 1..length) {
            val nx = source.x + dx * i / length
            val nz = source.z + dz * i / length
            val stepX = nx - prevX
            val stepZ = nz - prevZ
            // Diagonal shortcuts must also clear both orthogonal corners so mobs never cut across cliff steps.
            if (stepX != 0 && stepZ != 0) {
                if (step(previous, stepX * n, h) < 0 || step(previous, stepZ, h) < 0) {
                    clearLine = false
                    break
                }
            }
            previous = step(previous, stepX * n + stepZ, h)
            if (previous < 0) {
                clearLine = false
                break
            }
            prevX = nx
            prevZ = nz
        }
        if (clearLine && previous == target) return null
        val dist = distances(target, h)
        val startDist = dist[at]
        if (startDist < 0 || startDist <= 10) return null
        // Advance in stable buckets while steering away from cliff edges and 2-high ore blocks.
        val stop = ((startDist - 8) / 8 * 8).coerceAtLeast(0)
        fun bestStep(from: Int): Int {
            var best = -1
            var score = Int.MAX_VALUE
            for (delta in neighbors) {
                val next = step(from, delta, h)
                if (next < 0 || dist[next] != dist[from] - 1) continue
                val a = x(next) - goal.x
                val b = z(next) - goal.z
                val orePenalty = if (hasTallOre(next)) 500_000 else 0
                val cliffPenalty = blockedSides(next, h) * 200_000
                val pathPenalty = if (plan.paths.isNotEmpty() && !onPath(next)) 20_000 else 0
                val cost = a * a + b * b + orePenalty + cliffPenalty + pathPenalty
                if (cost < score) {
                    best = next
                    score = cost
                }
            }
            return best
        }
        while (dist[at] > stop) {
            val best = bestStep(at)
            if (best < 0) return null
            at = best
        }
        while (hasTallOre(at) && dist[at] > 1) {
            val best = bestStep(at)
            if (best < 0) break
            at = best
        }
        return BlockPos(x(at), h[at] + 1, z(at))
    }
}
