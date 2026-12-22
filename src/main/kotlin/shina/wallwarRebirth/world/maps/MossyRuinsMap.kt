package shina.wallwarRebirth.world.maps

import net.minecraft.core.BlockPos
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaLayout
import shina.wallwarRebirth.world.CityCell
import shina.wallwarRebirth.world.ArenaTheme
import shina.wallwarRebirth.world.BarrierStyle
import shina.wallwarRebirth.world.ArenaOres
import shina.wallwarRebirth.world.MapNoise
import shina.wallwarRebirth.world.CityGardens
import kotlin.math.abs
import kotlin.math.roundToInt

internal object MossyRuinsMap {
    const val LAND = 66

    const val STREET_WIDTH = 10
    const val ALLEY_WIDTH = 12
    private const val BELT = 8

    fun layout(size: Int, decorated: Boolean = true) = ArenaLayout(size, ArenaTheme.MOSSY_RUINS, decorated).apply {
        val grid = requireNotNull(city)
        val b = min + 1 + MatchRules.BASE_INSET
        val ring = -min - STREET_WIDTH - 1
        val plaza = (size / 7).coerceIn(22, 36)
        val half = ALLEY_WIDTH / 2
        val pocket = (ring + plaza) / 2
        val inner = half + 6
        val outer = inner + (size / 8).coerceIn(14, 26)
        val gate = (inner + outer) / 2 - 3
        val depth = ((ring - plaza - 12) / 2).coerceAtMost(17)

        val wear = MapNoise(seed + 84, -3)
        val faults = MapNoise(seed + 85, -4)
        // Keep the two temple wings independent of the broken walls along the four avenues.
        for (x in min..-1) for (z in min..max) {
            height(x, z, LAND)
            height(-1 - x, -1 - z, LAND)
            val u = -1 - x
            val v = maxOf(z, -1 - z)
            val near = minOf(u, v)
            val far = maxOf(u, v)
            grid[x, z] = when {
                far >= ring -> CityCell.STREET
                far < plaza -> CityCell.PLAZA
                near < half -> CityCell.ALLEY
                z < 0 && u in inner - 3..outer + 2 && abs(v - pocket) <= depth + 3 -> when {
                    u in inner until outer && abs(v - pocket) <= depth -> CityCell.POCKET
                    u in gate until gate + 6 -> CityCell.GATE
                    u < inner && v in pocket + 1..pocket + 6 -> CityCell.ALLEY
                    else -> CityCell.WALL
                }
                z < 0 && v >= plaza && u in gate until gate + 6 -> CityCell.GATE
                z < 0 && u < inner && v in pocket + 1..pocket + 6 -> CityCell.ALLEY
                // Separate fallen walls, piers and breaches rather than a closed rim.
                far in plaza + 3 until ring - 5 && near in half + 1 until half + BELT &&
                    abs(near - half - 4 - faults(x, z) * 1.8) < 1.9 + wear(x, z) &&
                    faults(x + 31, z - 17) > -0.22 -> CityCell.WALL
                far in plaza..plaza + 3 && near >= plaza - 6 &&
                    (near >= plaza - 2 || wear(x, z) > -0.45) -> CityCell.WALL
                else -> CityCell.COURT
            }
        }
        for ((id, v) in listOf("outer" to pocket + depth + 2, "inner" to pocket - depth - 2)) {
            barrierPair("gate_$id", "西北矿院栅栏" to "东南矿院栅栏", buildList {
                for (u in gate until gate + 6) for (dy in 1..MatchRules.RUINS_WALL_HEIGHT)
                    add(BlockPos(-1 - u, LAND + dy, -1 - v))
            }, BarrierStyle.FENCE)
        }
        // The south-west reactor opens west and south onto the ring, and east to its forecourt.
        val shrine = b + 3
        for (dx in -8..8) for (dz in -8..8) {
            if (maxOf(abs(dx), abs(dz)) != 8) continue
            if (abs(dx) == 8 && abs(dz) <= 3 || dz == 8 && abs(dx) <= 3) continue
            val edge = shrine + dx
            val row = -1 - shrine + dz
            if (grid[edge, row] != CityCell.STREET) grid[edge, row] = CityCell.WALL
        }
        for (x in min..-1) for (z in min..max) {
            val p = surface(x, z)
            when (grid[p]) {
                CityCell.WALL -> {
                    val h = (3.5 + faults(x, z) * 1.7 + wear(x, z) * 1.4).roundToInt()
                        .coerceIn(2, MatchRules.RUINS_WALL_HEIGHT)
                    forbidBuild(x, z)
                    indestructible(x, z, LAND - 1..LAND + h)
                    for (q in listOf(p, mirror(p))) {
                        walls += q
                        wallHeight[q] = h
                    }
                }
                CityCell.GROVE, CityCell.POOL -> forbidBuild(x, z)
                CityCell.STREET, CityCell.ALLEY, CityCell.GATE -> reserve(p)
                CityCell.PLAZA -> if (x >= -6 || z in -6..5 || maxOf(-1 - x, maxOf(z, -1 - z)) < 7) reserve(p)
                CityCell.POCKET -> if (-1 - z in pocket + 1..pocket + 6) reserve(p)
                CityCell.COURT -> if (z > 0 && (abs(x - shrine) <= 2 || abs(z + 1 + shrine) <= 2)) reserve(p)
            }
        }
        base = surface(b, b)
        reactor = surface(shrine, -1 - shrine)
        prepare()
        if (size == 120) {
            ArenaOres.deposit(this, b + 6, b + 5, 8, 9, 64)
            ArenaOres.deposit(this, b, b + 17, 6, 6, 64)
        } else {
            ArenaOres.deposit(this, b + 11, b, 7, 7, 64)
            ArenaOres.deposit(this, b, b + 11, 5, 5, 64)
        }
        // Leave the home deposits and reactor pads intact. Move both exposed caches
        // onto separate approaches so a single tower cannot cover both on large cities.
        val reach = if (decorated) (-shrine - plaza + 1).coerceIn(14, 32) else 13
        val vault = if (decorated) -outer + 6 else -gate - 3
        ArenaOres.deposit(this, vault, -pocket + 2, 9, 8, 80)
        if (decorated) {
            ArenaOres.deposit(this, shrine + reach, -1 - shrine - 6, 6, 5, 40)
            ArenaOres.deposit(this, shrine + 6, -1 - shrine - reach, 5, 6, 40)
        } else {
            for (sign in listOf(-1, 1)) ArenaOres.deposit(this, shrine + 13, -1 - shrine + sign * 6, 5, 3, 40)
        }
        val ringMine = if (decorated) plaza * 3 / 5 else 13
        for (z in listOf(-ringMine, ringMine - 1)) {
            ArenaOres.deposit(this, -ringMine, z, 8, 8, 96, deep = true)
        }
        // Seed small seams beside each district before filling the remaining scatter budget.
        for (z in listOf(-ring, ring - 1)) {
            scatterSeeds += surface(-ring + 2, z)
            scatterSeeds += surface(-plaza - 5, if (z < 0) -16 else 15)
            scatterSeeds += surface(b + 16, z)
        }
        scatterSeeds += surface(-outer + 2, -pocket + depth)
        scatterSeeds += surface(-outer - BELT - 2, -pocket)
        scatterSeeds += surface(b + 15, -b - 12)
        CityGardens.layout(this, grid)
        ArenaOres.scatter(this)
        if (decorated) scenery.plan(this)
    }
}
