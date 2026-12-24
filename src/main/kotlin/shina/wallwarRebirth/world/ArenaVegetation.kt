package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.data.worldgen.features.TreeFeatures
import net.minecraft.data.worldgen.features.VegetationFeatures
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration
import net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration
import kotlin.math.abs

internal object ArenaVegetation {
    fun generate(level: ServerLevel, plan: ArenaLayout) {
        if (plan.city != null) {
            CityGardens.generate(level, plan, plan.city)
            return
        }
        if (!plan.ocean && plan.theme != ArenaTheme.PLAINS) {
            themed(level, plan)
            return
        }
        val features = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
        val flowers = features.getOrThrow(VegetationFeatures.FLOWER_PLAIN).value().config() as? RandomPatchConfiguration
        val flower = flowers?.feature()?.value()?.feature()?.value()?.config() as? SimpleBlockConfiguration
        val random = XoroshiroRandomSource(plan.seed + 9)
        val meadow = MapNoise(plan.seed + 10, -4)
        val grove = MapNoise(plan.seed + 11, -5)
        val spans = plan.bridges + plan.fixedBridges
        val trees = ArrayList<BlockPos>()
        fun tree(floor: BlockPos, guaranteed: Boolean = false) {
            val key = when {
                plan.ocean -> TreeFeatures.JUNGLE_TREE_NO_VINE
                !guaranteed && random.nextInt(5) == 0 -> TreeFeatures.FANCY_OAK
                else -> TreeFeatures.OAK
            }
            val feature = features.getOrThrow(key).value()
            if (!feature.place(level, level.chunkSource.generator, random, floor.above())) return
            trees.add(floor)
            // A second feature call could grow different branches. Rotate the actual trunk and crown.
            val bounds = BlockPos.betweenClosed(floor.offset(-5, 0, -5), floor.offset(5, 16, 5))
            for (p in bounds) {
                val state = level.getBlockState(p)
                if (p != floor && !state.`is`(BlockTags.LOGS) && !state.`is`(BlockTags.LEAVES)) continue
                level.setBlock(plan.mirror(p), state.rotate(Rotation.CLOCKWISE_180), Block.UPDATE_NONE)
            }
        }

        val rear = plan.base.offset(-6, 0, -6)
        tree(plan.surface(rear.x, rear.z), guaranteed = true)
        for (x in plan.min + 7..-6) for (z in plan.min + 7..plan.max - 7) {
            val id = plan.island(x, z)
            if (id == 0 || id == 9) continue
            val p = plan.surface(x, z)
            if (plan.reserved(p) || !level.getBlockState(p).`is`(Blocks.GRASS_BLOCK)) continue
            val density = if (plan.ocean) 0.004 else 0.0014
            if (random.nextDouble() >= density * (0.65 + grove(x, z) * 1.6).coerceIn(0.05, 3.0)) continue
            if (trees.any { abs(it.x - x) < 7 && abs(it.z - z) < 7 }) continue
            if (spans.any { span -> span.heads.any { abs(it.x - x) <= 5 && abs(it.z - z) <= 5 } }) continue
            tree(p)
        }

        for (x in plan.min + 2..-1) for (z in plan.min + 2..plan.max - 2) {
            if (plan.island(x, z) == 0) continue
            val p = plan.surface(x, z)
            if (plan.reserved(p) || !level.getBlockState(p).`is`(Blocks.GRASS_BLOCK)) continue
            val above = p.above()
            if (!level.getBlockState(above).isAir) continue
            val patch = meadow(x, z)
            val roll = random.nextDouble()
            val state = when {
                roll < 0.001 && patch > 0.4 && !plan.ocean -> Blocks.PUMPKIN.defaultBlockState()
                roll < 0.012 && patch < -0.24 -> Blocks.BUSH.defaultBlockState()
                roll < 0.055 && patch > 0.44 -> flower?.toPlace()?.getState(random, above)
                    ?: Blocks.DANDELION.defaultBlockState()
                roll < (if (plan.ocean) 0.11 else 0.23) + patch * 0.19 -> Blocks.SHORT_GRASS.defaultBlockState()
                else -> continue
            }
            level.setBlock(above, state, Block.UPDATE_NONE)
            level.setBlock(plan.mirror(above), state, Block.UPDATE_NONE)
        }
    }

    private fun themed(level: ServerLevel, plan: ArenaLayout) {
        fun pair(p: BlockPos, block: Block) {
            for (q in listOf(p, plan.mirror(p))) {
                level.setBlock(q, block.defaultBlockState(), Block.UPDATE_NONE)
                if (plan.decorations != null && block != Blocks.SNOW && q.y > plan.surface(q.x, q.z).y) {
                    plan.decorations.record(q, block)
                }
            }
        }
        val snow = plan.theme == ArenaTheme.FROZEN_HIGHLANDS
        val features = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
        val tree = features.getOrThrow(TreeFeatures.SPRUCE).value()
        val random = XoroshiroRandomSource(plan.seed + 73)
        val cover = MapNoise(plan.seed + 74, -4)
        val grove = MapNoise(plan.seed + 75, -5)
        val landmarks = mutableListOf<BlockPos>()
        fun clear(p: BlockPos): Boolean {
            if (plan.reserved(p) || p in plan.ores || p in plan.scatter || plan.isBuildForbidden(p)) return false
            val edge = minOf(p.x - plan.min, p.z - plan.min, plan.max - p.z)
            val belt = maxOf(22, plan.size / 5)
            if (snow && (edge > belt || p.y !in 66..69 || p in plan.paths ||
                    maxOf(abs(p.x - plan.base.x), abs(p.z - plan.base.z)) <= 12)) return false
            if (plan.canyon && (edge > belt - 5 || p.x >= -25 || p.y < 68)) return false
            return level.getBlockState(p.above()).isAir
        }
        // Irregular outcrops follow the local surface, with staggered spires and broken edges.
        fun outcrop(p: BlockPos) {
            val height = if (snow) 4 + random.nextInt(8) else 2 + random.nextInt(8)
            val wide = !snow && random.nextBoolean()
            for (a in -2..2) for (b in -2..2) {
                val q = plan.surface(p.x + a, p.z + b)
                val distance = kotlin.math.hypot(a.toDouble(), b.toDouble())
                val top = if (wide && distance < 2.5) height - random.nextInt(2)
                    else if (distance == 0.0) height else
                    (height * (1.0 - distance / 2.6) + random.nextDouble() * 2 - 1).toInt()
                for (dy in 1..top) {
                    val block = when {
                        snow -> if (dy == height || random.nextInt(8) == 0) Blocks.BLUE_ICE else Blocks.PACKED_ICE
                        else -> when ((q.y + dy).mod(7)) {
                            0 -> Blocks.WHITE_TERRACOTTA
                            1, 2 -> Blocks.ORANGE_TERRACOTTA
                            3 -> Blocks.BROWN_TERRACOTTA
                            4 -> Blocks.TERRACOTTA
                            else -> Blocks.RED_SANDSTONE
                        }
                    }
                    pair(q.above(dy), block)
                }
            }
        }
        val area = plan.size * plan.size
        val limit = if (snow) maxOf(3, area / 6000) else maxOf(2, area / 8800)
        repeat(plan.size * 2) {
            if (landmarks.size >= limit) return@repeat
            val x = plan.min + 7 + random.nextInt(-plan.min - 14)
            val z = plan.min + 7 + random.nextInt(plan.size - 14)
            val anchor = plan.surface(x, z)
            if (!clear(anchor) || grove(x, z) < -0.3 || landmarks.any { it.distSqr(anchor) < 220 }) return@repeat
            val cluster = mutableListOf<BlockPos>()
            val spikes = !snow || landmarks.size % 3 == 2
            val count = if (snow) 3 + random.nextInt(3) else 2
            repeat(48) cluster@{
                if (cluster.size == count) return@cluster
                val dx = random.nextInt(13) - 6
                val dz = random.nextInt(13) - 6
                val p = plan.surface(x + dx, z + dz)
                if (p.x >= -4 || cluster.any { it.distSqr(p) < 22 }) return@cluster
                for (a in -2..2) for (b in -2..2) {
                    if (plan.island(p.x + a, p.z + b) == 0) return@cluster
                    val q = plan.surface(p.x + a, p.z + b)
                    if (!clear(q) || abs(p.y - q.y) > 1) return@cluster
                }
                cluster.add(p)
            }
            if (cluster.size < minOf(3, count)) return@repeat
            landmarks.add(anchor)
            for (p in cluster) {
                if (spikes) {
                    outcrop(p)
                    continue
                }
                val soil = level.getBlockState(p).block
                pair(p, Blocks.PODZOL)
                if (!tree.place(level, level.chunkSource.generator, random, p.above())) {
                    pair(p, soil)
                    continue
                }
                for (q in BlockPos.betweenClosed(p.offset(-4, 0, -4), p.offset(4, 16, 4))) {
                    val state = level.getBlockState(q)
                    if (q == p || state.`is`(BlockTags.LEAVES) || state.`is`(BlockTags.LOGS)) {
                        level.setBlock(plan.mirror(q), state.rotate(Rotation.CLOCKWISE_180), Block.UPDATE_NONE)
                        if (q != p && state.`is`(BlockTags.LOGS)) {
                            plan.decorations?.record(q, state.block)
                            plan.decorations?.record(plan.mirror(q), state.block)
                        }
                    }
                }
            }
        }
        for (x in plan.min + 2..-1) for (z in plan.min + 2..plan.max - 2) {
            val p = plan.surface(x, z)
            if (!clear(p)) continue
            val patch = cover(x, z)
            val roll = random.nextDouble()
            val block = when {
                plan.canyon && roll < 0.02 + patch * 0.035 -> Blocks.DEAD_BUSH
                plan.canyon -> continue
                roll < 0.06 + patch * 0.16 -> Blocks.SNOW
                else -> continue
            }
            if (block.defaultBlockState().canSurvive(level, p.above())) pair(p.above(), block)
        }
    }
}
