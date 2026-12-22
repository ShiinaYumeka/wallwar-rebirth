package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import shina.wallwarRebirth.world.maps.CanyonFortressMap
import kotlin.math.abs

/** Surface details use the actual forest floor, slope and ore boundary. No extra
 * ore or change in walkable heights, including around the four plaza deposits. */
internal object ArenaEcology {
    fun geology(level: ServerLevel, plan: ArenaLayout) = with(plan) {
        val grain = MapNoise(seed + 101, -2)
        val margin = mutableMapOf<BlockPos, Int>()
        for (p in ores.keys) {
            for (dx in -3..3) for (dz in -3..3) {
                val d = dx * dx + dz * dz
                if (d == 0 || d > 10) continue
                val x = p.x + dx
                val z = p.z + dz
                if (x >= 0 || island(x, z) == 0) continue
                val q = surface(x, z)
                if (q in ores || q in scatter || reserved(q) || isBuildForbidden(q) || abs(p.y - q.y) > 1) continue
                if (d < (margin[q] ?: Int.MAX_VALUE)) margin[q] = d
            }
        }
        for ((p, d) in margin) {
            val seam = grain(p.x, p.z)
            if (d > 3 + seam * 6) continue
            val rock = when (theme) {
                ArenaTheme.PLAINS -> if (seam < 0.26) Blocks.ANDESITE else Blocks.TUFF
                ArenaTheme.CORAL_ISLANDS -> if (seam < 0.36) Blocks.TUFF else Blocks.BASALT
                ArenaTheme.FROZEN_HIGHLANDS -> if (seam < 0.38) Blocks.COBBLED_DEEPSLATE else Blocks.PACKED_ICE
                ArenaTheme.CANYON_FORTRESS -> if (seam < 0.47) Blocks.TERRACOTTA else Blocks.LIGHT_GRAY_TERRACOTTA
                ArenaTheme.MOSSY_RUINS -> if (seam < 0.35) Blocks.CRACKED_STONE_BRICKS else Blocks.MOSSY_COBBLESTONE
            }
            pair(level, plan, p, rock.defaultBlockState())
        }
    }

    fun understory(level: ServerLevel, plan: ArenaLayout) = with(plan) {
        val shade = MapNoise(seed + 115, -3)
        val grain = MapNoise(seed + 116, -2)
        val roots = hashSetOf<BlockPos>()
        // Use the trunks actually placed by vanilla features, not a second tree roll.
        for (x in min + 3..-1) for (z in min + 3..max - 3) {
            if (island(x, z) == 0) continue
            val p = surface(x, z)
            if (!level.getBlockState(p.above()).`is`(BlockTags.LOGS)) continue
            for (a in -3..3) for (b in -3..3) {
                val q = surface(x + a, z + b)
                if (a*a + b*b <= 7 + grain(q.x, q.z) * 4 && abs(q.y - p.y) <= 1)
                    roots.add(if (q.x < 0) q else mirror(q))
            }
        }
        for (x in min + 2..-1) for (z in min + 2..max - 2) {
            if (island(x, z) == 0) continue
            val p = surface(x, z)
            if (reserved(p) || p in ores || p in scatter || isBuildForbidden(p)) continue
            if (city != null && city[p] != CityCell.COURT) continue
            if (p.distSqr(base) < 100 || p.distSqr(reactor) < 64) continue
            val ground = level.getBlockState(p).block
            val plant = p.above()
            if (!level.getBlockState(plant).isAir) continue
            val patch = shade(x, z)
            val speck = grain(x, z)
            val nearbyTree = p in roots
            fun soil(block: Block) = pair(level, plan, p, block.defaultBlockState())
            fun grow(block: Block) {
                val state = block.defaultBlockState()
                if (state.canSurvive(level, plant) && state.getCollisionShape(level, plant).isEmpty)
                    pair(level, plan, plant, state)
            }
            when (theme) {
                ArenaTheme.PLAINS, ArenaTheme.CORAL_ISLANDS -> when {
                    nearbyTree && ground == Blocks.GRASS_BLOCK -> {
                        if (speck > -0.22) soil(if (patch > 0.2) Blocks.ROOTED_DIRT else Blocks.COARSE_DIRT)
                        if (speck < -0.32) grow(Blocks.FERN) else if (patch < 0.1) grow(Blocks.LEAF_LITTER)
                    }
                    ocean && ground == Blocks.SAND && speck + patch > 1.12 -> soil(Blocks.GRAVEL)
                    ocean && ground == Blocks.GRASS_BLOCK && patch > 0.62 && speck > 0.1 -> grow(Blocks.FERN)
                    !ocean && ground == Blocks.GRASS_BLOCK && patch > 0.82 && speck > -0.2 ->
                        grow(if (patch > 1.05) Blocks.CORNFLOWER else Blocks.OXEYE_DAISY)
                }
                ArenaTheme.FROZEN_HIGHLANDS -> {
                    if (ground != Blocks.SNOW_BLOCK || p.y !in 66..69) continue
                    if (nearbyTree && speck > 0.28) soil(Blocks.PODZOL)
                    if (nearbyTree || patch + speck * 0.4 > 0.63) grow(Blocks.SNOW)
                }
                ArenaTheme.CANYON_FORTRESS -> {
                    if (p.y < CanyonFortressMap.LAND || protected(p)) continue
                    if (patch + 0.45 * speck > 0.73) {
                        soil(Blocks.RED_SAND)
                        if (speck > 0.63) grow(Blocks.SHORT_DRY_GRASS)
                    } else if (patch < -0.68 && speck > 0.65) grow(Blocks.DEAD_BUSH)
                }
                ArenaTheme.MOSSY_RUINS -> {
                    if (ground != Blocks.GRASS_BLOCK && ground != Blocks.MOSS_BLOCK) continue
                    val edge = p.north() in walls || p.south() in walls || p.west() in walls || p.east() in walls
                    if (nearbyTree || edge) {
                        soil(if (nearbyTree && speck < -0.45) Blocks.ROOTED_DIRT else Blocks.MOSS_BLOCK)
                        if (speck > 0.25) grow(Blocks.FERN) else if (patch > 0.08) grow(Blocks.BUSH)
                    } else if (patch > 0.74 && speck < -0.25) grow(Blocks.SHORT_GRASS)
                }
            }
        }
    }

    private fun pair(level: ServerLevel, plan: ArenaLayout, p: BlockPos, state: BlockState) {
        level.setBlock(p, state, Block.UPDATE_NONE)
        level.setBlock(plan.mirror(p), state, Block.UPDATE_NONE)
    }
}
