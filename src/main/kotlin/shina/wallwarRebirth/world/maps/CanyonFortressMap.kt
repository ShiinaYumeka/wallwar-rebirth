package shina.wallwarRebirth.world.maps

import kotlin.math.roundToInt
import shina.wallwarRebirth.world.MapNoise
import net.minecraft.core.BlockPos
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaLayout
import shina.wallwarRebirth.world.ArenaRelief
import shina.wallwarRebirth.world.ArenaTheme
import shina.wallwarRebirth.world.BarrierStyle
import shina.wallwarRebirth.world.ArenaOres
import shina.wallwarRebirth.world.BridgeSpan
import shina.wallwarRebirth.world.Crossing

internal object CanyonFortressMap {
    const val LAND = 68
    const val FLOOR = LAND - MatchRules.CANYON_DEPTH
    const val HALF = MatchRules.CANYON_WIDTH / 2

    fun layout(size: Int, decorated: Boolean = true) = ArenaLayout(size, ArenaTheme.CANYON_FORTRESS, decorated).apply {
        val b = min + 1 + MatchRules.BASE_INSET
        val main = -size / 4
        val basin = min + 20
        fun crossing(center: Int, z: Int, wall: String? = null) {
            crossings += Crossing(center, z, wall, main = true)
            crossings += Crossing(-center, -1 - z, wall?.plus("_opposite"), main = true)
        }
        crossing(-5, main, "rock")
        val erosion = MapNoise(seed + 41, -4)
        // Smoothly approach the flat bridge abutments from both directions.
        fun ease(t: Double) = 0.5 - 0.5 * kotlin.math.cos(Math.PI * t.coerceIn(0.0, 1.0))
        for (z in min..-1) {
            val center = when {
                z < main -> -5 * ease((z - basin - 3.0) / (main - basin - 7))
                else -> -5 + 5 * ease((z - main - 4.0) / (-main - 9))
            }.roundToInt()
            val span = crossings.firstOrNull { z in it.rows.first - 1..it.rows.last + 1 }
            val shoulder = minOf(kotlin.math.abs(z - main) - 4, -z - 5)
            val open = (10 + erosion(0, z) * 1.7).roundToInt().coerceIn(9, 11)
            val half = minOf(open, HALF + shoulder.coerceAtLeast(0))
            val bed = if (erosion(8, z) > 0.1 || half == HALF) 6 else 5
            for (x in min..max) {
                val side = maxOf(x - center, center - 1 - x)
                val inset = half - side
                val weather = erosion(x, z)
                val u = maxOf(x, -1 - x)
                val bend = (8 * ease((u - 6) / 17.0)).roundToInt()
                val ramp = u in 5..24 && kotlin.math.abs(z - basin + bend) <= 2
                val bowl = kotlin.math.hypot(u * 1.1, (z - basin).toDouble()) + weather * 1.1
                val h = when {
                    ramp -> FLOOR + ((u - 6) * 8.0 / 17).roundToInt().coerceIn(0, 8)
                    z < basin - 3 -> when {
                        bowl < 9 -> FLOOR
                        bowl < 11 -> 63
                        bowl < 13 -> 65
                        else -> LAND
                    }
                    kotlin.math.abs(z - basin) <= 3 && u <= 7 -> FLOOR
                    inset <= 0 -> LAND
                    side < bed -> FLOOR
                    inset == 1 -> 66
                    inset <= 3 + weather -> 64
                    else -> 62
                }
                height(x, z, h)
                height(-1 - x, -1 - z, h)
                if (ramp) path(surface(x, z))
                if (h < LAND || inset == 0 || ramp || z < basin - 3 && bowl < 14) {
                    indestructible(x, z, FLOOR..h)
                    reserve(surface(x, z))
                }
                if (span != null && z in span.rows && x in span.span) {
                    val depth = minOf(x - span.span.first, span.span.last - x)
                    val support = when {
                        span.pier(x) -> FLOOR
                        depth < 3 -> LAND - 2
                        else -> LAND - 1
                    }
                    indestructible(x, z, support..LAND)
                    forbidBuild(x, z)
                }
                if (span != null && inset in -4..0) reserve(surface(x, z))
            }
        }
        val arch = crossings.first { it.barrierId == "rock" }
        barrierPair("rock", "北侧崩岩" to "南侧崩岩", buildList {
            // Block the full 7-block width of each wide bridge with a jagged rockslide tapering on both approaches.
            for (dx in -2..1) for (dz in -3..3) {
                val edge = kotlin.math.abs(dz) == 3
                val height = when (dx) {
                    -2 -> if (edge) 1 else 2 - (dz and 1)
                    1 -> if (edge) 1 else 1 + ((dz + 3) and 1)
                    else -> (if (edge) 2 else 3) + (dx + dz + 5).mod(3)
                }
                for (dy in 1..height) add(BlockPos(arch.center + dx, LAND + dy, main + dz))
            }
        }, BarrierStyle.ROCK)
        bridges += BridgeSpan("middle", "中央窄桥", BlockPos(-HALF - 1, LAND, 0), BlockPos(HALF, LAND, 0), startsBroken = true)
        base = surface(b, 0)
        reactor = surface(0, basin)
        prepare()
        ArenaRelief.canyon(this, b)
        val midOffset = (-main / 2 - 7).coerceAtLeast(8)
        for (z in listOf(b, -1 - b)) {
            val sign = if (z < 0) -1 else 1
            ArenaOres.deposit(this, b + 11, sign * 8, 4, 4, 40)
            ArenaOres.deposit(this, b - 3, z + sign * 2, 11, 11, 128, deep = true, elevation = 72)
            ArenaOres.deposit(this, -22, sign * midOffset, 8, 7, 72, deep = false, elevation = LAND)
        }
        ArenaOres.scatter(this)
        if (decorated) scenery.plan(this)
    }
}
