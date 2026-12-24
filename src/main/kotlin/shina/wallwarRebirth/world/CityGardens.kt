package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.VineBlock
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import kotlin.math.abs

internal object CityGardens {
    // Lay out solid obstacles before scatter and navigation so they share the same clearances.
    fun layout(plan: ArenaLayout, grid: CityGrid) = with(plan) {
        val random = XoroshiroRandomSource(seed + 92)
        val patches = MapNoise(seed + 93, -3)
        fun available(p: BlockPos): Boolean = grid[p] == CityCell.COURT && !reserved(p) && p !in ores &&
            maxOf(abs(p.x - base.x), abs(p.z - base.z)) > 11 &&
            maxOf(abs(p.x - reactor.x), abs(p.z - reactor.z)) > 9

        // Small hummocks belong to open turf. Keep the paved lanes and building pads level.
        val rise = MapNoise(seed + 97, -5)
        for (x in min + 3..-1) for (z in min + 3..max - 3) {
            val p = surface(x, z)
            if (!available(p) || rise(x, z) < 0.48) continue
            if ((-1..1).any { dx -> (-1..1).any { dz -> grid[x + dx, z + dz] != CityCell.COURT } }) continue
            height(x, z, p.y + 1)
            height(-1 - x, -1 - z, p.y + 1)
        }
        val sites = mutableListOf<BlockPos>()
        val limit = size / 6
        repeat(size * 12) {
            if (sites.size >= limit) return@repeat
            val x = min + 12 + random.nextInt(-min - 20)
            val z = min + 12 + random.nextInt(size - 24)
            val p = surface(x, z)
            if (!available(p) || sites.any { it.distSqr(p) < 64 }) return@repeat
            val pool = sites.size % 6 == 0
            if (pool) {
                val wet = BlockPos.betweenClosed(p.offset(-3, 0, -2), p.offset(3, 0, 2))
                    .map { it.immutable() }.filter { q ->
                        val a = (q.x - x) / 3.0
                        val b = (q.z - z) / 2.0
                        a * a + b * b < 0.86 + patches(q.x, q.z) * 0.35
                    }
                if (wet.any { surface(it.x, it.z) != it || it.y != plan.base.y - 1 || !available(it) }) return@repeat
                for (q in wet) {
                    grid[q.x, q.z] = CityCell.POOL
                    if (gated) reserve(q) else forbidBuild(q.x, q.z)
                }
            } else {
                val ruin = (-3..3).any { a -> (-3..3).any { b -> grid[x + a, z + b] == CityCell.WALL } }
                if (!ruin && patches(x, z) < 0.32) return@repeat
                grid[x, z] = CityCell.GROVE
                if (gated) reserve(p) else forbidBuild(x, z)
            }
            sites += p
        }
    }

    fun generate(level: ServerLevel, plan: ArenaLayout, grid: CityGrid) {
        val random = XoroshiroRandomSource(plan.seed + 94)
        fun pair(p: BlockPos, state: BlockState) {
            level.setBlock(p, state, Block.UPDATE_NONE)
            level.setBlock(plan.mirror(p), state.rotate(Rotation.CLOCKWISE_180), Block.UPDATE_NONE)
            plan.decorations?.record(p, state.block)
            plan.decorations?.record(plan.mirror(p), state.block)
        }
        fun plant(p: BlockPos, block: Block) {
            val floor = plan.surface(p.x, p.z)
            if (p.y != floor.y + 1 || grid[p] != CityCell.COURT || plan.reserved(p) || floor in plan.ores || floor in plan.scatter) return
            if (level.getBlockState(p).isAir) pair(p, block.defaultBlockState())
        }
        val leaves = Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
        for (x in plan.min..-1) for (z in plan.min..plan.max) {
            val p = plan.surface(x, z)
            if (grid[p] == CityCell.POOL) {
                plan.decorations?.record(p, Blocks.WATER)
                plan.decorations?.record(plan.mirror(p), Blocks.WATER)
                if (random.nextInt(8) == 0) pair(p.above(), Blocks.LILY_PAD.defaultBlockState())
            }
            if (grid[p] != CityCell.GROVE) continue
            if (random.nextInt(3) == 0) {
                val h = 2 + random.nextInt(3)
                for (dy in 1..h) pair(p.above(dy), when (dy) {
                    h -> Blocks.MOSSY_STONE_BRICKS
                    1 -> Blocks.CHISELED_STONE_BRICKS
                    else -> Blocks.CRACKED_STONE_BRICKS
                }.defaultBlockState())
            } else {
                val h = 5 + random.nextInt(4)
                for (dy in 1..h) pair(p.above(dy), Blocks.JUNGLE_LOG.defaultBlockState())
                for (dy in -2..1) for (a in -3..3) for (b in -3..3) {
                    val q = p.offset(a, h + dy, b)
                    if (a * a + b * b > (if (dy == 1) 4 else 10) - random.nextInt(3)) continue
                    if (grid[q] == CityCell.COURT && !plan.reserved(q) && q.y >= plan.surface(q.x, q.z).y + 3 && level.getBlockState(q).isAir) pair(q, leaves)
                }
            }
            repeat(8) {
                val q = p.offset(random.nextInt(7) - 3, 1, random.nextInt(7) - 3)
                // Court cells are walkable nodes. Azalea has a collision box that blocks
                // a waypoint at foot level even when the street on either side is open.
                plant(q, if (random.nextBoolean()) Blocks.BUSH else Blocks.FERN)
            }
        }
        for (p in plan.walls) {
            if (p.x >= 0 || random.nextInt(3) == 0) continue
            for (dir in net.minecraft.core.Direction.Plane.HORIZONTAL) {
                val q = p.relative(dir)
                if (grid[q] != CityCell.COURT) continue
                val vine = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(dir.opposite), true)
                for (dy in 2..plan.wallHeight.getValue(p)) {
                    if (level.getBlockState(q.above(dy)).isAir && q !in plan.ores && !plan.reserved(q)) pair(q.above(dy), vine)
                }
            }
        }
    }
}
