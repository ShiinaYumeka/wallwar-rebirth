package shina.wallwarRebirth.world.maps

import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaLayout
import shina.wallwarRebirth.world.ArenaTheme
import shina.wallwarRebirth.world.ArenaOres
import shina.wallwarRebirth.world.BridgeSpan
import net.minecraft.server.level.ServerLevel
import shina.wallwarRebirth.world.MapNoise
import kotlin.math.abs
import kotlin.math.hypot

internal object CoralIslandsMap {
    fun layout(size: Int, level: ServerLevel? = null, decorated: Boolean = true) = ArenaLayout(size, ArenaTheme.CORAL_ISLANDS, decorated).apply {
        val edge = size / 2 - MatchRules.BUILDING_BORDER_CLEARANCE - 2
        val main = size / 6
        val center = size * 3 / 32
        val gap = if (size == 120) 10 else 12
        val x = -minOf(edge - main, main + center + gap + 1)
        val z = 0
        val front = -center - gap - 1
        val lane = center / 2
        val inner = main + gap + 1
        val middle = (inner + edge) / 2
        val cornerRadius = size / 12
        val port = -edge + cornerRadius
        val mineRadius = size / 5

        fun pair(u: Int, v: Int, id: Int) {
            mark(u, v, id)
            val opposite = when (id) {
                9 -> 9
                in 1..4 -> id + 4
                else -> id - 4
            }
            mark(-1 - u, -1 - v, opposite)
        }
        val shore = MapNoise(seed + 3, -4)
        fun inside(a: Int, b: Int, radius: Int, noise: Double): Boolean {
            // Round promontories and bays, with less erosion on small resource islands.
            val distance = hypot(a.toDouble(), b.toDouble())
            val coast = radius * 0.97 + noise.coerceIn(-1.1, 1.1) * minOf(radius * 0.24, 7.0)
            return distance <= coast
        }
        for (a in -center until center) for (b in -center until center) {
            if (!inside(a, b, center, shore.symmetric(a, b))) continue
            mark(a, b, 9)
            mark(-1 - a, -1 - b, 9)
        }
        for (a in -main..main) for (b in -main..main) {
            val u = x + a
            val v = z + b
            if (u > front && abs(v - lane) <= 3) continue
            // Reserve a broad interior on the smallest map, including the farm and library pads.
            val town = a in -12..14 && b in -6..18
            if (town || inside(a, b, main, shore(u, v))) pair(u, v, 1)
        }
        // Shape the outer islands between the two short-bridge landings and the map edge.
        // The gap along X is spanned by full-height causeways, so it can grow with the map.
        fun outerIsland(cx: Int, cz: Int, radius: Int, id: Int) {
            for (u in cx - radius..cx + radius) for (v in inner until edge) {
                val a = (u - cx).toDouble() / radius
                val b = (v - middle).toDouble() / (edge - middle)
                val actualZ = if (cz < 0) -v else v
                if (a * a + b * b < 0.94 + shore(u, actualZ) * 0.22) pair(u, actualZ, id)
            }
        }
        outerIsland(0, -middle, mineRadius, 2)
        outerIsland(port, -middle, cornerRadius, 3)
        outerIsland(port, middle, cornerRadius, 4)

        fun link(id: String, label: String, a: Int, b: Int, c: Int, d: Int,
                 from: Int, to: Int, fixed: Boolean = false, broken: Boolean = false) {
            val start = surface(a, b)
            val end = surface(c, d)
            val spans = if (fixed) fixedBridges else bridges
            val width = if (fixed) 4 else 2
            val span = BridgeSpan("red_$id", "红方$label", start, end, broken, width)
            spans += span
            spans += BridgeSpan("blue_$id", "蓝方$label", mirror(start), mirror(end), broken, width)

            // Extend the beach into a level apron at both ends, including the outer lanes.
            fun landing(step: Int, islandId: Int, depth: Int) {
                val radius = width + 1 + depth / 4
                for (side in -radius..radius) {
                    val p = span.at(step, side)
                    pair(p.x, p.z, islandId)
                }
            }
            for (i in 0..maxOf(5, main / 3)) {
                landing(-i, from, i)
                landing(span.length + 1 + i, to, i)
            }
        }
        link("front", "中央桥", front, lane, -center, lane, 1, 9)
        link("satellite", "分矿桥", port, -main, port, -inner, 1, 3)
        link("rear", "反应堆桥", port, main, port, inner, 1, 4, broken = true)
        link("center_mine", "中央石桥", 0, -center, 0, -inner, 9, 2, fixed = true)
        link("satellite_mine", "分矿石桥", port + cornerRadius, -middle, -mineRadius, -middle, 3, 2, fixed = true)
        link("rear_mine", "反应堆石桥", port + cornerRadius, middle, -1 - mineRadius, middle, 4, 6, fixed = true)

        base = surface(x + 2, z + 2).above()
        reactor = surface(port, middle).above()
        prepare(level)
        ArenaOres.pile(this, x + main / 2 + 1, z - 3, 48)
        ArenaOres.pile(this, port, -middle, 48)
        ArenaOres.pile(this, 0, -middle, 192, deep = true, groups = 2)
        ArenaOres.scatter(this)
        if (decorated) scenery.plan(this)
        validate()
    }

    private fun ArenaLayout.validate() {
        val spans = bridges + fixedBridges
        check(spans.flatMap { it.deck }.distinct().size == spans.sumOf { it.deck.size })
        for (bridge in spans) {
            if (bridge in bridges) check(bridge.length in 10..14 && bridge.length + 1 <= MatchRules.BUILDING_PLACE_NEAR)
            for (side in bridge.lanes) for (step in 0..bridge.length + 1) {
                val p = bridge.at(step, side)
                check((island(p.x, p.z) == 0) == (step in 1..bridge.length)) { "Bridge ${bridge.id} $size $p" }
            }
        }
        check(ores.keys.none { island(it.x, it.z) in listOf(0, 9) })
    }
}
