package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.maps.CanyonFortressMap

internal object ArenaTerrain {
    private const val SHORE = MatchRules.CORAL_SEA_LEVEL + 1

    fun generate(level: ServerLevel, plan: ArenaLayout) {
        val bed = plan.bed
        val cursor = BlockPos.MutableBlockPos()
        val pathCache = if (plan.gated) level.pathTypeCache else null
        fun put(x: Int, y: Int, z: Int, block: Block) {
            level.setBlock(cursor.set(x, y, z), block.defaultBlockState(), Block.UPDATE_NONE)
        }
        val sediment = MapNoise(plan.seed + 6, -4)
        val reefs = MapNoise(plan.seed + 7, -4)
        val pockets = MapNoise(plan.seed + 8, -2)
        val colors = listOf(Blocks.BRAIN_CORAL_BLOCK, Blocks.TUBE_CORAL_BLOCK, Blocks.FIRE_CORAL_BLOCK,
            Blocks.HORN_CORAL_BLOCK, Blocks.BUBBLE_CORAL_BLOCK)
        // Apply the same geology on opposite banks, including seabed and seams in the mineral deposits.
        for (x in plan.min..-1) for (z in plan.min..plan.max) {
            val floor = plan.surface(x, z)
            val opposite = plan.mirror(floor)
            for (p in listOf(floor, opposite)) {
                val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, p.x, p.z)
                for (y in bed + 1 until top) put(p.x, y, p.z, Blocks.AIR)
                // Bulk writes before chunks start ticking can leave the previous
                // arena's BLOCKED/FENCE entries at foot and head height (incl. ore).
                if (pathCache != null) for (y in p.y..p.y + 3) pathCache.invalidate(cursor.set(p.x, y, p.z))
            }
            fun pair(y: Int, block: Block) {
                put(x, y, z, block)
                put(opposite.x, y, opposite.z, block)
            }
            if (plan.theme != ArenaTheme.PLAINS && !plan.ocean) {
                themedColumn(plan, floor, sand = sediment(x, z), fleck = pockets(x, z), put = ::pair)
                continue
            }
            val sand = sediment(x, z)
            val causeway = plan.fixedAt(floor)
            if (causeway != null) {
                val lane = kotlin.math.abs((x - causeway.from.x) * causeway.dz - (z - causeway.from.z) * causeway.dx)
                for (y in bed until SHORE) pair(y, Blocks.STONE_BRICKS)
                pair(SHORE, when (lane) {
                    causeway.halfWidth -> Blocks.STONE_BRICKS
                    causeway.halfWidth - 1 -> Blocks.CUT_SANDSTONE
                    else -> Blocks.SMOOTH_SANDSTONE
                })
                continue
            }
            if (plan.island(x, z) == 0) {
                val reef = reefs(x, z)
                val fleck = pockets(x, z)
                pair(bed, when {
                    reef > 0.8 && fleck > 0.88 -> Blocks.SEA_LANTERN
                    reef > 0.52 && fleck > -0.45 -> colors[((sand + fleck * 0.6) * 3).toInt().mod(colors.size)]
                    sand < -0.77 -> Blocks.GRAVEL
                    else -> Blocks.SAND
                })
                val grass = reef < 0.28 && sand > 0.05 && fleck > 0.54
                pair(bed + 1, if (grass) Blocks.SEAGRASS else Blocks.WATER)
                for (y in bed + 2..MatchRules.CORAL_SEA_LEVEL) pair(y, Blocks.WATER)
                continue
            }
            val h = floor.y
            val width = (2.5 + sand * 1.8).toInt().coerceIn(1, 5)
            val coast = plan.ocean && h <= SHORE + 1 &&
                (plan.island(x - width, z) == 0 || plan.island(x + width, z) == 0 ||
                    plan.island(x, z - width) == 0 || plan.island(x, z + width) == 0)
            val depth = (3 + sand).toInt().coerceIn(2, 4)
            pair(bed, if (coast) Blocks.SANDSTONE else Blocks.STONE)
            for (y in bed + 1 until h) pair(y, when {
                coast -> Blocks.SANDSTONE
                y >= h - depth -> Blocks.DIRT
                else -> Blocks.STONE
            })
            pair(h, if (coast) Blocks.SAND else Blocks.GRASS_BLOCK)
        }
        // Each column supplies both resources, even in a small starting deposit.
        for ((p, deep) in plan.ores) {
            if (p.x >= 0) continue
            val iron = if (deep) Blocks.DEEPSLATE_IRON_ORE else Blocks.IRON_ORE
            val copper = if (deep) Blocks.DEEPSLATE_COPPER_ORE else Blocks.COPPER_ORE
            val ironOnTop = pockets(p.x, p.z) > 0
            for (q in listOf(p, plan.mirror(p))) {
                put(q.x, q.y, q.z, if (ironOnTop) copper else iron)
                put(q.x, q.y + 1, q.z, if (ironOnTop) iron else copper)
            }
        }
        for ((p, iron) in plan.scatter) put(p.x, p.y, p.z, if (iron) Blocks.IRON_ORE else Blocks.COPPER_ORE)
        ArenaEcology.geology(level, plan)
        ArenaVegetation.generate(level, plan)
        ArenaEcology.understory(level, plan)
        plan.scenery.generate(level, plan)
    }

    private fun themedColumn(plan: ArenaLayout, p: BlockPos, sand: Double, fleck: Double, put: (Int, Block) -> Unit) {
        val bed = plan.bed
        val h = p.y
        val pattern = ((sand + fleck) * 9).toInt()
        when (plan.theme) {
            ArenaTheme.FROZEN_HIGHLANDS -> {
                val ice = plan.scenery.ice(p)
                for (y in bed until h) put(y, when {
                    ice != null && y >= 64 && p !in plan.paths -> if (ice && y > 66) Blocks.BLUE_ICE else Blocks.PACKED_ICE
                    y <= 65 || (y + pattern / 4).mod(6) < 2 -> Blocks.DEEPSLATE
                    y in 69..70 || y == 75 || sand > 0.72 -> Blocks.PACKED_ICE
                    fleck > 0.4 -> Blocks.TUFF
                    else -> Blocks.STONE
                })
                put(h, when {
                    h == 64 -> Blocks.BLUE_ICE
                    p in plan.paths -> when (pattern.mod(5)) {
                        0 -> Blocks.COBBLESTONE
                        1, 2 -> Blocks.TUFF
                        else -> Blocks.SMOOTH_STONE
                    }
                    ice != null -> if (ice) Blocks.BLUE_ICE else Blocks.PACKED_ICE
                    h == 65 -> Blocks.PACKED_ICE
                    h == 72 && sand > 0.8 -> Blocks.PACKED_ICE
                    h in 70..76 && h != 72 && fleck + sand * 0.5 > 0.6 -> Blocks.PACKED_ICE
                    h in 70..76 && h != 72 && fleck < -0.47 -> Blocks.ANDESITE
                    h in 70..77 && h != 72 && sand + fleck * 0.4 < -0.25 -> Blocks.COBBLED_DEEPSLATE
                    h in 70..77 && h != 72 && sand > 0.24 -> Blocks.PACKED_ICE
                    (h == 72 || h == 78) && listOf(p.north(), p.south(), p.east(), p.west()).any {
                        plan.surface(it.x, it.z).y < h - 1
                    } -> if (sand > 0) Blocks.PACKED_ICE else Blocks.COBBLED_DEEPSLATE
                    else -> Blocks.SNOW_BLOCK
                })
            }
            ArenaTheme.CANYON_FORTRESS -> {
                val land = CanyonFortressMap.LAND
                for (y in bed until h) put(y, when (y - bed) {
                    1, 4 -> Blocks.ORANGE_TERRACOTTA
                    2 -> Blocks.BROWN_TERRACOTTA
                    5 -> Blocks.WHITE_TERRACOTTA
                    6 -> Blocks.RED_TERRACOTTA
                    else -> Blocks.RED_SANDSTONE
                })
                put(h, when {
                    p in plan.paths -> if (pattern.mod(4) == 0) Blocks.CUT_RED_SANDSTONE else Blocks.SMOOTH_RED_SANDSTONE
                    h == bed -> when {
                        sand < -0.55 -> Blocks.BLACKSTONE
                        fleck < -0.52 -> Blocks.BASALT
                        sand > 0.65 -> Blocks.RED_TERRACOTTA
                        sand + fleck * 0.38 > 0.13 -> Blocks.GRAVEL
                        else -> Blocks.COBBLED_DEEPSLATE
                    }
                    h < land -> when {
                        h <= land - 5 && fleck < -0.26 -> Blocks.BROWN_TERRACOTTA
                        h == land - 2 && sand > 0.0 -> Blocks.ORANGE_TERRACOTTA
                        sand < 0.2 -> Blocks.RED_SANDSTONE
                        else -> Blocks.TERRACOTTA
                    }
                    h >= land + 3 && sand > -0.25 -> Blocks.SMOOTH_RED_SANDSTONE
                    sand + fleck * 0.33 > 0.45 -> Blocks.RED_SAND
                    sand < -0.52 -> Blocks.ORANGE_TERRACOTTA
                    sand < 0.28 -> Blocks.RED_SANDSTONE
                    else -> Blocks.SMOOTH_RED_SANDSTONE
                })
                val span = plan.crossings.firstOrNull { p.x in it.span && p.z in it.rows }
                if (span != null) {
                    val rim = p.z == span.rows.first || p.z == span.rows.last
                    val arch = minOf(p.x - span.span.first, span.span.last - p.x)
                    if (span.pier(p.x)) for (y in bed..land - 2) {
                        put(y, if (span.main && y % 3 == 0) Blocks.BRICKS else Blocks.RED_SANDSTONE)
                    }
                    if (arch < 3) put(land - 2, Blocks.CUT_RED_SANDSTONE)
                    if (!span.main && rim && (arch + p.z).mod(3) == 0)
                        put(land - 1, Blocks.CHISELED_RED_SANDSTONE)
                    else put(land - 1, if (span.main) Blocks.CUT_RED_SANDSTONE else Blocks.RED_SANDSTONE)
                    put(land, when {
                        span.main && rim -> if (arch % 3 == 0) Blocks.BRICKS else Blocks.POLISHED_BLACKSTONE
                        span.main -> if (pattern.mod(5) == 0) Blocks.CUT_RED_SANDSTONE else Blocks.SMOOTH_RED_SANDSTONE
                        rim && pattern.mod(3) == 0 -> Blocks.BRICKS
                        rim -> Blocks.CUT_RED_SANDSTONE
                        else -> Blocks.SMOOTH_RED_SANDSTONE
                    })
                }
            }
            ArenaTheme.MOSSY_RUINS -> {
                for (y in bed until h) put(y, if (y < h - 2) Blocks.STONE else Blocks.DIRT)
                val tile = requireNotNull(plan.city)[p]
                val patina = sand + fleck * 0.46
                val u = -1 - p.x
                val v = maxOf(p.z, -1 - p.z)
                val edge = plan.size / 2 - maxOf(u, v)
                val pavement = when {
                    patina < -0.7 -> Blocks.MOSSY_COBBLESTONE
                    patina > 0.84 -> Blocks.MOSSY_STONE_BRICKS
                    pattern.mod(5) == 0 -> Blocks.CRACKED_STONE_BRICKS
                    else -> Blocks.STONE_BRICKS
                }
                put(h, when (tile) {
                    CityCell.STREET, CityCell.ALLEY, CityCell.GATE -> {
                        val verge = when (tile) {
                            CityCell.STREET -> kotlin.math.abs(edge - 6.5)
                            CityCell.GATE -> 1.0
                            else -> minOf(u, v) * 0.7
                        }
                        val overgrowth = patina * 1.15 + verge * 0.18
                        when {
                            overgrowth > 1.05 -> Blocks.GRASS_BLOCK
                            overgrowth > 0.67 -> Blocks.MOSS_BLOCK
                            overgrowth > 0.32 -> Blocks.MOSSY_COBBLESTONE
                            overgrowth < -0.4 -> Blocks.ANDESITE
                            else -> pavement
                        }
                    }
                    CityCell.PLAZA -> when {
                        maxOf(u, v) <= 6 -> when {
                            u == v || u + v == 6 || maxOf(u, v) == 1 -> Blocks.CHISELED_STONE_BRICKS
                            maxOf(u, v) == 6 || u + v == 5 -> Blocks.MOSSY_STONE_BRICKS
                            minOf(u, v) == 0 || maxOf(u, v) == 4 -> Blocks.POLISHED_ANDESITE
                            else -> Blocks.STONE_BRICKS
                        }
                        minOf(u, v) < 5 -> pavement
                        maxOf(u, v) % 9 == 1 -> Blocks.MOSSY_STONE_BRICKS
                        patina > 0.3 -> Blocks.MOSS_BLOCK
                        else -> Blocks.ANDESITE
                    }
                    CityCell.WALL -> Blocks.MOSSY_COBBLESTONE
                    CityCell.POOL -> Blocks.WATER
                    CityCell.GROVE -> if (patina < -0.5) Blocks.PODZOL else Blocks.MOSS_BLOCK
                    else -> when {
                        patina > 0.36 -> Blocks.MOSS_BLOCK
                        patina < -0.95 -> Blocks.ROOTED_DIRT
                        else -> Blocks.GRASS_BLOCK
                    }
                })
                if (p in plan.walls) for (y in 1..plan.wallHeight.getValue(p)) {
                    put(h + y, when ((pattern + y * 3).mod(7)) {
                        0 -> Blocks.CRACKED_STONE_BRICKS
                        1, 2 -> Blocks.MOSSY_COBBLESTONE
                        3 -> if (y == plan.wallHeight[p]) Blocks.MOSS_BLOCK else Blocks.CHISELED_STONE_BRICKS
                        else -> Blocks.MOSSY_STONE_BRICKS
                    })
                }
            }
            else -> error("Unexpected terrain ${plan.theme}")
        }
    }
}
