package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import net.minecraft.world.level.levelgen.synth.PerlinNoise
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.world.maps.CanyonFortressMap
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.roundToInt

/** Independent Minecraft octaves. Sampling at cell centres keeps the rotation axis between blocks. */
internal class MapNoise(seed: Long, octave: Int) {
    private val noise = PerlinNoise.create(XoroshiroRandomSource(seed), octave, 1.0, 0.8, 0.5, 0.25)

    operator fun invoke(x: Int, z: Int) = noise.getValue(x + 0.5, 0.0, z + 0.5) * 2.5
    fun symmetric(x: Int, z: Int) = (invoke(x, z) + invoke(-1 - x, -1 - z)) * 0.70710678
}

internal object ArenaRelief {
    private const val SHORE = MatchRules.CORAL_SEA_LEVEL + 1

    // Use the old arena noise router without modifying the live chunk generator or its seed.
    // Sample the zero crossing on its native 4 x 8 x 4 lattice, then interpolate between columns.
    private fun oldSurface(level: ServerLevel, plan: ArenaLayout): (Int, Int) -> Double {
        val registry = level.registryAccess()
        val settings = registry.lookupOrThrow(Registries.NOISE_SETTINGS)
            .getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, WallwarMod.idOf("plains"))).value()
        val density = RandomState.create(settings, registry.lookupOrThrow(Registries.NOISE), plan.seed)
            .router().finalDensity()
        fun sample(x: Int, z: Int): Double {
            fun at(y: Int) = density.compute(DensityFunction.SinglePointContext(x, y, z))
            var upper = at(80)
            for (y in 72 downTo 48 step 8) {
                val lower = at(y)
                if (lower > 0) return y + 8 * lower / (lower - upper).coerceAtLeast(lower) - 64
                upper = lower
            }
            return -16.0
        }
        val n = (plan.size + 3) / 4 + 1
        val grid = Array(n) { i -> DoubleArray(n) { j -> sample(plan.min + i * 4, plan.min + j * 4) } }
        return { x, z ->
            val i = (x - plan.min) / 4
            val j = (z - plan.min) / 4
            val u = (x - plan.min) % 4 * 0.25
            val v = (z - plan.min) % 4 * 0.25
            val a = grid[i][j] * (1 - u) + grid[i + 1][j] * u
            val b = grid[i][j + 1] * (1 - u) + grid[i + 1][j + 1] * u
            a * (1 - v) + b * v
        }
    }

    // A wind-cut escarpment grows from each corner. Two wide saddles merge into its rim.
    fun canyon(plan: ArenaLayout, corner: Int) = with(plan) {
        val wind = MapNoise(seed + 42, -4)
        val dunes = MapNoise(seed + 43, -5)
        val reach = 32 + (size - 120) / 8
        for (x in min..-1) for (z in min..max) {
            val p = surface(x, z)
            if (p.y != CanyonFortressMap.LAND || reserved(p) || x >= -16) continue
            val a = x - min
            val b = minOf(z - min, max - z)
            val edge = maxOf(a, b) + minOf(a, b) * 0.46 - reach
            val grain = wind(x, z)
            val saddle = minOf(a, b) - 14 + 2.5 * dunes(x, z)
            val ramp = kotlin.math.abs(saddle) <= 3.8 && edge in -4.0..8.0
            val apron = kotlin.math.hypot((x - corner).toDouble(), z.toDouble())
            val blend = minOf((apron - 13) / 9.0, (-x - 20) / 14.0).coerceIn(0.0, 1.0)
            val rise = when {
                ramp -> ((7.0 - edge) / 2.8).roundToInt().coerceIn(0, 4)
                edge < -4 -> 4
                edge < 6 -> (3.5 - edge * 0.96 + grain * 2.8).roundToInt().coerceIn(0, 4)
                (dunes(x, z) + grain * 0.23) * blend > 0.49 -> 1
                else -> 0
            }
            height(x, z, CanyonFortressMap.LAND + rise)
            height(-1 - x, -1 - z, CanyonFortressMap.LAND + rise)
            if (ramp) path(surface(x, z))
        }
    }

    fun shape(plan: ArenaLayout, level: ServerLevel?) = with(plan) {
        // Standalone geometry checks need no server registries.
        val terrain = level?.let { oldSurface(it, plan) }
        val hills = MapNoise(seed + 1, if (ocean) -4 else -5)
        val detail = MapNoise(seed + 2, -3)
        fun relief(x: Int, z: Int): Double {
            val natural = if (terrain == null) 0.0 else (terrain(x, z) + terrain(-1 - x, -1 - z)) * 0.45
            return natural + hills.symmetric(x, z) * (if (ocean) 3.6 else 5.4) + detail.symmetric(x, z) * 1.25
        }

        val heights = IntArray(size * size) { SHORE }
        fun idx(x: Int, z: Int) = (x - min) * size + z - min
        for (x in min..-1) for (z in min..max) {
            val island = island(x, z)
            if (island == 0) continue
            val h = relief(x, z)
            val y = if (ocean) {
                val rise = when (island) {
                    1, 5 -> 4.0 + h
                    9 -> 1.0 + h * 0.35
                    else -> 2.0 + h * 0.65
                }
                SHORE + rise.roundToInt().coerceIn(0, 10)
            } else 69 + (h * 0.53).roundToInt().coerceIn(-4, 5)
            heights[idx(x, z)] = y
            heights[idx(-1 - x, -1 - z)] = y
        }
        fun pad(p: BlockPos, radius: Int) {
            val h = heights[idx(p.x, p.z)].coerceAtMost(if (!ocean) 76 else if (p == reactor) SHORE else SHORE + 3)
            for (dx in -radius..radius) for (dz in -radius..radius) {
                val i = idx(p.x + dx, p.z + dz)
                heights[i] = h
                heights[heights.lastIndex - i] = h
            }
        }
        pad(base, 5)
        pad(reactor, 3)
        if (ocean) {
            for (x in min..max) for (z in min..max) {
                if (island(x, z) == 0) continue
                if (island(x - 1, z) == 0 || island(x + 1, z) == 0 ||
                    island(x, z - 1) == 0 || island(x, z + 1) == 0
                ) heights[idx(x, z)] = SHORE
            }
            for (span in bridges + fixedBridges) for (step in 0..4) for (lane in span.landingLanes) {
                for (p in listOf(span.at(-step, lane), span.at(span.length + 1 + step, lane))) {
                    heights[idx(p.x, p.z)] = SHORE
                }
            }
        }

        // The two passes bound even diagonal steps. Pin the building pads after cutting peaks
        // and blend low ground into them, so neither platform ever overhangs a slope.
        smooth(heights, size, 1)
        pad(base, 5)
        pad(reactor, 3)
        smooth(heights, size, -1)
        for (x in min..max) for (z in min..max) height(x, z, heights[idx(x, z)])
    }

    private fun smooth(heights: IntArray, size: Int, sign: Int) {
        for (dir in intArrayOf(1, -1)) {
            val order = if (dir > 0) 0 until size else size - 1 downTo 0
            for (i in order) for (j in order) {
                val k = i * size + j
                var h = heights[k] * sign
                if (j - dir in 0 until size) h = minOf(h, heights[k - dir] * sign + 1)
                if (i - dir in 0 until size) for (offset in -1..1) {
                    if (j + offset in 0 until size) h = minOf(h, heights[k - dir * size + offset] * sign + 1)
                }
                heights[k] = h * sign
            }
        }
    }
}
