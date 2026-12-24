package shina.wallwarRebirth.world.maps

import net.minecraft.core.BlockPos
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaLayout
import shina.wallwarRebirth.world.ArenaTheme
import shina.wallwarRebirth.world.BarrierStyle
import shina.wallwarRebirth.world.ArenaOres
import shina.wallwarRebirth.world.MapNoise
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal object FrozenHighlandsMap {
    @JvmOverloads
    fun layout(size: Int, decorated: Boolean = true, gated: Boolean = decorated) = ArenaLayout(
        size, ArenaTheme.FROZEN_HIGHLANDS, decorated, gated,
    ).apply {
        val b = min + 1 + MatchRules.BASE_INSET
        val foot = 35 + (size - 120) / 5
        val peak = 18 + (size - 120) / 15
        val extra = (foot - peak - 21).coerceAtLeast(0)
        val drift = MapNoise(seed + 62, -5)
        val rock = MapNoise(seed + 61, -4)
        val crags = MapNoise(seed + 63, -3)
        for (x in min..-1) for (z in min..max) {
            val angle = atan2(z + 0.5, x + 0.5)
            val r = hypot(x + 0.5, z + 0.5)
            // Sample along the contour, not independently on either bank of the river.
            fun contour(radius: Int): Double {
                val a = (radius * kotlin.math.cos(angle) - 0.5).roundToInt()
                val b = (radius * sin(angle) - 0.5).roundToInt()
                return (3.8 * rock.symmetric(a, b) + crags.symmetric(a, b)).coerceIn(-4.5, 4.5)
            }
            val ridge = kotlin.math.cos(2 * angle + 0.45)
            val spur = ridge * ridge * ridge * ridge
            val toe = foot + (spur - 0.35) * (foot * 0.19) + contour(foot)
            val mouth = ((abs(z + 0.5) - 13) / 8).coerceIn(0.0, 1.0)
            val bank = r - (foot + (toe - foot) * mouth)
            // Stagger the summit ledges. Keep the north/south gate cuts and the
            // narrowest part of the bench fixed, fan out the two windward ridges.
            val fold = if (decorated) {
                val ridgeLine = abs(sin(angle + 0.64 + 0.09 * contour(peak)))
                maxOf(0.0, 1.0 - ridgeLine * 4.2) * (peak * 0.24) -
                    (1.0 - abs(sin(2 * angle + 0.35))) * 1.7
            } else 0.0
            val high = peak + contour(peak) * 0.68 + (spur - 0.4) * 3 + fold
            val upper = r - minOf(high, toe - 15.5)

            // Larger maps give the ridges longer scree fans, while the road mouths and
            // the continuous bench between the two slopes keep their clearances.
            val fan = extra * (0.23 + 0.48 * spur) * mouth
            val talus = crags.symmetric(x, z)
            val shelf = -bank + talus * 0.8
            val distance = maxOf(abs(x - b), minOf(abs(z - b), abs(z + b + 1)))
            val pad = distance <= 10 + talus * 2
            val plain = if (pad) 67 else 67 + (drift.symmetric(x, z) * 1.8).roundToInt().coerceIn(-1, 2)
            // A winding icefall follows the fall line across both steps. Store the
            // channel here so its surface and the exposed cliff faces agree.
            if (decorated && bank < 0 && upper > -3.0) {
                val channel = x - z * 0.57 + sin(r / 4.8) * 1.8 + talus * 1.6
                val width = 1.4 + (r / foot) * 2.3 + 0.6 * talus
                if (abs(channel) < width || abs(channel - 5.5) < 0.9 + talus) {
                    scenery.icefall(x, z, abs(channel) < width * 0.52)
                }
            }
            val y = when {
                bank >= 5.6 -> minOf(plain, 65 + ((bank - 5.6) * 0.55).toInt())
                bank >= 0 -> 64
                upper < 0 -> 78
                upper < 1.6 + talus * 0.55 + fan * 0.18 -> 76
                upper < 3.5 + talus + fan * 0.42 -> 74
                shelf < 1.8 + fan * 0.22 -> 66
                shelf < 3.7 + fan * 0.55 -> 68
                shelf < 5.2 + fan -> 70
                else -> 72
            }
            height(x, z, y)
            height(-1 - x, -1 - z, y)
        }

        fun set(x: Int, z: Int, y: Int, trail: Boolean = false) {
            height(x, z, y)
            height(-1 - x, -1 - z, y)
            val p = surface(x, z)
            if (trail) path(p) else reserve(p)
        }
        // Traverse the western slope obliquely, with flat shoulders for two intermediate relays.
        for (i in 0..24) {
            val z = i - 12
            val cx = -foot + 5 + (i / 3.0 + 1.5 * sin(i * Math.PI / 12)).roundToInt()
            val y = 65 + ((i - 1) / 3.0).roundToInt().coerceIn(0, 7)
            for (dx in -2..2) set(cx + dx, z, y, true)
            for (dx in 3..4) {
                val outer = surface(cx - dx, z)
                if (outer.y != 64) set(outer.x, z, y - (dx - 2).coerceAtMost(y - 65))
                val inner = surface(cx + dx, z)
                if (inner.y < 72) set(inner.x, z, minOf(72, y + dx - 2))
            }
        }
        for (z in -13..-9) for (x in -foot..-foot + 4) {
            if (surface(x, z).y != 64) set(x, z, 65, true)
        }
        for (x in -foot - 9..-foot - 7) for (z in -12..-10) set(x, z, 66)
        // Cut a landing through any spur crossing the entrance and carry the trail onto solid summit.
        for (z in -peak - 11 - extra / 3..-peak - 3) for (x in -9..-5) {
            if (surface(x, z).y >= 72) set(x, z, 72)
        }
        for (z in -peak + 7..-peak + 10) for (x in -14..-8) {
            if (surface(x, z).y < 78) set(x, z, 78)
        }
        // The summit entry is on the next face. A high lip on both sides prevents shortcuts.
        for (i in 0..10) {
            val cx = -7 - (5 * (0.5 - 0.5 * kotlin.math.cos(Math.PI * i / 10))).roundToInt()
            val z = -peak - 3 + i
            val y = 72 + (i - 2).coerceIn(0, 6)
            for (side in -2..2) set(cx + side, z, y, true)
            if (i >= 3) for (side in listOf(-3, 3)) set(cx + side, z, 78)
        }
        for (x in min..-1) for (z in min..max) {
            val p = surface(x, z)
            if (p.y == 64) forbidBuild(x, z)
            if (p.y == 64 || p in paths) {
                indestructible(x, z, 64..p.y)
            } else if (p.y >= 70) {
                // Keep cliff walls, rims, ramp edges, ice-wall side lips, and the deep core intact,
                // while leaving the top 2 layers of open mid-terrace (72) and summit (78) interiors diggable.
                val openPlateau = (p.y == 72 || p.y == 78) && (-1..1).all { dx ->
                    (-1..1).all { dz ->
                        val nx = x + dx
                        val nz = z + dz
                        nx in min..max && nz in min..max &&
                            surface(nx, nz).let { it.y >= p.y - 1 && it !in paths }
                    }
                }
                indestructible(x, z, 64..(if (openPlateau) p.y - 2 else p.y))
            }
            if (p.y <= 69 && abs(x - b) <= 10 && abs(z - b) <= 10 &&
                (x <= b || z <= b - 5)) reserve(p)
        }
        base = surface(b, b)
        reactor = surface(b, -1 - b)
        val gate = paths.filter { it.z == -peak + 1 && it.y == 74 }.sortedBy { it.x }
        barrierPair("ice", "西北冰墙" to "东南冰墙", buildList {
            for (p in gate) for (dy in 1..4) add(p.above(dy))
        }, BarrierStyle.ICE)
        prepare()
        ArenaOres.deposit(this, b + 12, b, 5, 5, 48)
        ArenaOres.deposit(this, b, b + 12, 5, 5, 48)
        ArenaOres.deposit(this, b + 11, -1 - b, 7, 6, 88)
        val shoulder = ((foot + peak) / 2.0 / kotlin.math.sqrt(2.0)).roundToInt()
        ArenaOres.deposit(this, -shoulder, shoulder, 10, 10, 96, elevation = 72)
        ArenaOres.deposit(this, -1, 0, 15, 15, 200, deep = true, elevation = 78)
        ArenaOres.scatter(this)
        if (decorated) scenery.plan(this)
    }
}
