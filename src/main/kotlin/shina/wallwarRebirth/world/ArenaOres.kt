package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import shina.wallwarRebirth.rules.MatchRules
import java.util.PriorityQueue
import java.util.Random
import kotlin.math.roundToInt

internal object ArenaOres {
    fun scaledAmount(base: Int, size: Int) = (base * size / (MatchRules.MAP_SIZE * 4.0)).roundToInt() * 4

    // Bounded deposits never spill into neighbouring gates, stairs or another elevation.
    fun deposit(plan: ArenaLayout, x: Int, z: Int, rx: Int, rz: Int, count: Int, deep: Boolean = false,
                elevation: Int? = null) {
        val edge = MapNoise(plan.seed + 24, -2)
        val seam = MapNoise(plan.seed + 25, -3)
        val angle = seam(x, z) * Math.PI
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        val district = plan.city?.get(x, z)
        val candidates = buildList {
            for (u in x - rx..x + rx) for (v in z - rz..z + rz) {
                if (u >= 0 || plan.island(u, v) == 0) continue
                val p = plan.surface(u, v)
                if (plan.city?.get(p) != district || elevation != null && p.y != elevation) continue
                if (!plan.reserved(p) && p !in plan.ores && !plan.isBuildForbidden(p)) add(p)
            }
        }
        // Follow a bent seam and grow its exposed edge. Noise changes the outline, never the budget.
        val score = candidates.associateWith { p ->
            val dx = (p.x - x).toDouble() / rx
            val dz = (p.z - z).toDouble() / rz
            val along = dx * c + dz * s
            val across = dz * c - dx * s + 0.24 * seam(p.x, p.z)
            val radial = dx * dx + dz * dz
            val rim = (radial - 0.52).coerceAtLeast(0.0)
            along * along * 0.65 + across * across * 1.45 + rim * rim * 1.9 +
                edge(p.x, p.z) * 0.47 * (radial * 4).coerceAtMost(1.0)
        }
        check(candidates.size >= count) { "Deposit at $x,$z on ${plan.theme} ${plan.size}: ${candidates.size}/$count" }
        val remaining = candidates.toMutableSet()
        val front = PriorityQueue(compareBy<BlockPos> { score.getValue(it) }.thenBy { it.x }.thenBy { it.z })
        repeat(count) {
            if (front.isEmpty()) {
                val start = remaining.minBy { p -> p.distSqr(BlockPos(x, p.y, z)) }
                remaining.remove(start)
                front.add(start)
            }
            val p = front.remove()
            plan.ores[p] = deep
            plan.ores[plan.mirror(p)] = deep
            for (q in listOf(p.north(), p.east(), p.south(), p.west())) {
                if (plan.island(q.x, q.z) == 0) continue
                val next = plan.surface(q.x, q.z)
                if (remaining.remove(next)) front.add(next)
            }
        }
    }

    /** Each column contains both ores. Select one half of the central deposit before rotating. */
    fun pile(plan: ArenaLayout, x: Int, z: Int, amount: Int, deep: Boolean = false,
             center: Boolean = false, groups: Int = 1) {
        val count = groups * scaledAmount(amount, plan.size)
        val island = plan.island(x, z)
        val radius = kotlin.math.sqrt(count * 2.0).toInt() + 1
        val edge = MapNoise(plan.seed + 4, -3)
        val cells = buildList {
            for (u in x - radius..x + radius) for (v in z - radius..z + radius) {
                if (center && u >= 0 || plan.island(u, v) != island) continue
                val p = plan.surface(u, v)
                if (!plan.reserved(p) && p !in plan.ores) add(p)
            }
        }.sortedBy {
            val dx = (it.x - x) * 2 + if (center) 1 else 0
            val dz = (it.z - z) * 2 + if (center) 1 else 0
            val roughness = edge(it.x, it.z) * radius * 3.0
            if (!plan.decorated) dx * dx + dz * dz + roughness
            else {
                // Volcanic ridges follow the long axis of the islands. In the
                // plains expose oblique seams with a much rougher outer edge.
                val across = if (plan.ocean) dz.toDouble() else (dx - dz) * 0.707
                val radial = dx * dx + dz * dz
                radial * 0.72 + across * across * 0.73 + roughness * 1.45
            }
        }
        check(cells.size >= count)
        for (p in cells.take(count)) {
            check(plan.ores.put(p, deep) == null && plan.ores.put(plan.mirror(p), deep) == null)
        }
    }

    /** The old map averaged one surface ore per 32 cells. Scale the scatter budget with the playable area. */
    fun scatter(plan: ArenaLayout) = with(plan) {
        val themed = theme != ArenaTheme.PLAINS && !ocean
        val buffer = HashSet<BlockPos>()
        if (themed) for (p in ores.keys) for (dx in -1..1) for (dz in -1..1) {
            buffer += p.offset(dx, 0, dz).atY(0)
        }
        val vein = MapNoise(seed + 5, -3)
        val random = Random(seed + size)
        val candidates = HashSet<BlockPos>()
        val starts = ArrayList<BlockPos>()
        for (x in min + 3..-1) for (z in min + 3..max - 3) {
            val id = island(x, z)
            if (id == 0 || id == 9) continue
            val p = surface(x, z)
            if (reserved(p) || p in ores) continue
            if (themed && (p.atY(0) in buffer || isBuildForbidden(p) || protected(p))) continue
            if (theme == ArenaTheme.FROZEN_HIGHLANDS && (p.y !in 66..69 || x < min + 10 || z !in min + 10..max - 10)) continue
            if (ocean && (island(x - 1, z) == 0 || island(x + 1, z) == 0 ||
                    island(x, z - 1) == 0 || island(x, z + 1) == 0)) continue
            candidates.add(p)
            if (vein(x, z) > 0.12) starts.add(p)
        }
        java.util.Collections.shuffle(starts, random)
        // Keep the vein centres dispersed. Grow each one along coherent noise contours.
        val spaced = HashSet<BlockPos>()
        val quota = (size - 6) * (size - 6) / 128 * (if (city != null) 2 else 1)
        val left = intArrayOf(quota, quota)
        fun grow(start: BlockPos) {
            if (!candidates.remove(start)) return
            val kind = if (left[0] >= left[1]) 0 else 1
            val amount = minOf(left[kind], if (themed) 4 + random.nextInt(13) else 8 + random.nextInt(25))
            val byNoise = compareByDescending<BlockPos> {
                vein(it.x, it.z) - if (themed) it.distSqr(start) * 0.055 else 0.0
            }
            val frontier = PriorityQueue(if (themed) byNoise.thenBy { it.x }.thenBy { it.z } else byNoise)
            frontier.add(start)
            var placed = 0
            while (frontier.isNotEmpty() && placed < amount) {
                val p = frontier.remove()
                scatter[p] = kind == 0
                scatter[mirror(p)] = kind == 0
                placed++
                for (next in listOf(p.north(), p.south(), p.west(), p.east())) {
                    if (next.x >= 0) continue
                    val q = surface(next.x, next.z)
                    if (themed && kotlin.math.abs(p.y - q.y) > 1) continue
                    if (candidates.remove(q)) {
                        frontier.add(q)
                    }
                }
            }
            candidates.addAll(frontier)
            left[kind] -= placed
        }
        for (seedPos in scatterSeeds) {
            val nearest = candidates.asSequence().filter { it.distSqr(seedPos) <= 64 }
                .minWithOrNull(compareBy<BlockPos> { it.distSqr(seedPos) }.thenBy { it.x }.thenBy { it.z })
            if (nearest != null) grow(nearest)
        }
        for (start in starts) {
            if (left.sum() == 0) break
            if (start in spaced || start !in candidates) continue
            grow(start)
            for (x in start.x - 6..start.x + 6) for (z in start.z - 6..start.z + 6) {
                if (island(x, z) != 0) spaced.add(surface(x, z))
            }
        }
        // Small islands may have too little room between deposits for the preferred spacing.
        if (left.sum() > 0) for (p in candidates.sortedByDescending { vein(it.x, it.z) }) {
            if (left.sum() == 0) break
            grow(p)
        }
        check(left.sum() == 0) { "Insufficient land for scatter ores at $size" }
    }
}
