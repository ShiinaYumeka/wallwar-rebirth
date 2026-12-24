package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RotatedPillarBlock
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.maps.CanyonFortressMap
import kotlin.math.abs
import kotlin.random.Random

/** Plan solid silhouettes after mineral placement, before any blocks are written. */
internal class ArenaScenery {
    private val glacier = hashMapOf<BlockPos, Boolean>()
    fun icefall(x: Int, z: Int, blue: Boolean) { glacier[BlockPos(x, 0, z)] = blue }
    fun ice(p: BlockPos) = glacier[p.atY(0)]

    data class Site(val model: Landmark, val anchor: BlockPos, val turns: Int) {
        fun at(offset: BlockPos): BlockPos = when (turns) {
            0 -> anchor.offset(offset)
            1 -> anchor.offset(-offset.z, offset.y, offset.x)
            2 -> anchor.offset(-offset.x, offset.y, -offset.z)
            else -> anchor.offset(offset.z, offset.y, -offset.x)
        }
    }

    val sites = mutableListOf<Site>()
    val solid = hashSetOf<BlockPos>()

    fun plan(map: ArenaLayout) = with(map) {
        val random = Random(seed + 331)
        val decks = (bridges + fixedBridges).flatMap { it.deck }.mapTo(hashSetOf()) { it.atY(0) }
        val candidates = mutableListOf<BlockPos>()
        val land = HashSet<BlockPos>()
        // Wrecks and reefs only on open water. Keep both the repair lanes and
        // the village building pads clear, including the approaches to them.
        for (x in min + 3..-2) for (z in min + 3..max - 3) {
            val p = surface(x, z)
            if (ocean) {
                if (island(x, z) != 0 || p.atY(0) in decks) continue
            } else {
                if (isBuildForbidden(p) || reserved(p) || p in ores || p in scatter) continue
                if (p.distSqr(base) < 16*16 || p.distSqr(reactor) < 13*13) continue
                if (city != null && city[p] != CityCell.COURT) continue
                if (canyon && (x >= -17 || abs(z) < 6 || p.y < CanyonFortressMap.LAND)) continue
                if (theme == ArenaTheme.FROZEN_HIGHLANDS) {
                    if (p.y !in 66..69 && p.y != 78 || p in paths || ice(p) != null) continue
                }
                if (theme == ArenaTheme.PLAINS && (abs(x - z) < 6 || abs(x + z) < 5)) continue
            }
            land.add(p.atY(0))
            candidates.add(p)
        }
        candidates.shuffle(random)

        // Test the entire rotated silhouette and a walkable buffer. A single clear
        // anchor is insufficient for long beams, sail yards, crowns and portal lintels.
        fun place(model: Landmark, count: Int, spacing: Int, prefer: (BlockPos) -> Boolean = { true }) {
            var left = count
            val buffer = if (model == Landmark.WRECK) 3 else 1
            val offsets = model.footprint.flatMap { p ->
                BlockPos.betweenClosed(p.offset(-buffer, 0, -buffer), p.offset(buffer, 0, buffer)).map { it.immutable() }
            }.distinct()
            for (p in candidates) {
                if (left == 0) break
                if (theme == ArenaTheme.FROZEN_HIGHLANDS && (p.y == 78) != (model == Landmark.CRAG)) continue
                if (!prefer(p) || sites.any { it.anchor.distSqr(p) < spacing * spacing }) continue
                val candidate = Site(model, p, random.nextInt(4))
                var top = p.y
                var bottom = p.y
                fun valid(offset: BlockPos): Boolean {
                    val q = candidate.at(offset).atY(0)
                    if (q !in land) return false
                    if (ocean) return true
                    val h = surface(q.x, q.z).y
                    top = maxOf(top, h)
                    bottom = minOf(bottom, h)
                    return top - bottom <= 1
                }
                if (!offsets.all(::valid)) continue
                val site = candidate.copy(anchor = p.atY(if (ocean) MatchRules.CORAL_SEA_LEVEL else top))
                sites += site
                for (offset in offsets) {
                    val q = site.at(offset)
                    land.remove(q.atY(0))
                    reserve(q)
                }
                for (offset in model.blocks.keys) {
                    val q = site.at(offset)
                    val ground = surface(q.x, q.z)
                    val foot = if (!ocean && offset.y == 1) ground.y else q.y
                    if (!gated) {
                        indestructible(q.x, q.z, foot..q.y)
                        forbidBuild(q.x, q.z)
                    }
                    if (!ocean && q.y <= ground.y + 2) {
                        solid += ground
                        solid += mirror(ground)
                    }
                }
                left--
            }
        }

        val groups = (size * size + 12000) / 24000
        when (theme) {
            ArenaTheme.PLAINS -> {
                place(Landmark.CAMP, groups, 34)
                place(Landmark.FALLEN, groups * 4, 16)
                place(Landmark.CAIRN, groups * 3, 15)
            }
            ArenaTheme.CORAL_ISLANDS -> {
                place(Landmark.WRECK, groups, 34)
                place(Landmark.REEF, groups * 12, 10)
            }
            ArenaTheme.FROZEN_HIGHLANDS -> {
                place(Landmark.CRAG, 1, 18) { it.x <= -10 && it.z >= -5 }
                place(Landmark.RIBS, (groups + 1) / 2, 35)
                place(Landmark.SERAC, groups * 2, 19)
                place(Landmark.DRIFT, groups * 5, 13)
            }
            ArenaTheme.CANYON_FORTRESS -> {
                place(Landmark.ADIT, groups + 1, 28) { it.x >= -size / 3 }
                place(Landmark.ARCH, groups + 1, 26)
                place(Landmark.RIBS, (groups + 1) / 2, 20)
                place(Landmark.TALUS, groups * 6, 14)
            }
            ArenaTheme.MOSSY_RUINS -> {
                place(Landmark.IDOL, groups + 1, 24)
                place(Landmark.COLONNADE, groups * 2, 14)
                place(Landmark.CAIRN, groups * 4, 13)
                if (temple) {
                    val shrine = Site(Landmark.TEMPLE, surface(0, 0), 0)
                    sites += shrine
                    for (offset in shrine.model.blocks.keys) {
                        val q = shrine.at(offset)
                        reserve(q)
                        if (offset.y <= 2) {
                            val p = surface(q.x, q.z)
                            solid += p
                            solid += mirror(p)
                        }
                    }
                }
            }
        }
    }

    fun generate(level: ServerLevel, map: ArenaLayout) {
        for (site in sites) for ((offset, piece) in site.model.blocks) {
            val p = site.at(offset)
            val block = piece.material()
            val state = if (piece.across && block is RotatedPillarBlock)
                block.defaultBlockState().setValue(RotatedPillarBlock.AXIS, if (site.turns % 2 == 0) Direction.Axis.X else Direction.Axis.Z)
            else block.defaultBlockState()
            for (q in listOf(p, map.mirror(p))) {
                if (!site.model.submerged && offset.y == 1 && q.y > map.surface(q.x, q.z).y + 1) {
                    val foundation = when {
                        map.canyon -> Blocks.RED_SANDSTONE
                        map.city != null -> Blocks.MOSSY_COBBLESTONE
                        map.theme == ArenaTheme.FROZEN_HIGHLANDS -> Blocks.SNOW_BLOCK
                        else -> Blocks.COARSE_DIRT
                    }
                    level.setBlock(q.below(), foundation.defaultBlockState(), Block.UPDATE_NONE)
                    map.decorations?.record(q.below(), foundation)
                }
                level.setBlock(q, state, Block.UPDATE_NONE)
                map.decorations?.record(q, block)
            }
        }
    }
}
