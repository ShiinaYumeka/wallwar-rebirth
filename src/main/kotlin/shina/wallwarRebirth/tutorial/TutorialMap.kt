package shina.wallwarRebirth.tutorial

import shina.wallwarRebirth.world.SurfaceOres
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.AABB
import shina.wallwarRebirth.building.BuildingCombat
import shina.wallwarRebirth.building.BuildingDefinition
import shina.wallwarRebirth.building.BuildingStyles
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.CoreForm
import shina.wallwarRebirth.building.ModSites
import shina.wallwarRebirth.building.SiteCoreBlock
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.rememberCovered
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object TutorialMap {
    const val SLOT_STRIDE = 512
    const val HALF_SIZE = 50
    const val GROUND_Y = 64
    const val SURFACE_Y = 65
    private const val MIN_TERRAIN_Y = 63
    private const val MAX_TERRAIN_Y = 72
    private const val BEDROCK_FLOOR_Y = 55
    private const val CLEAR_CEILING_Y = 98

    // Horizontal (dx, dz) offsets inside each 100x100 slot centered at (originX, 0).
    // Y values in these constants are placeholders; always resolve real surface Y via at()/surfacePos().
    val RED_BASE_OFFSET = BlockPos(-34, SURFACE_Y, 34)
    val BLUE_BASE_OFFSET = BlockPos(34, SURFACE_Y, -34)
    val RED_SPAWN_OFFSET = BlockPos(-28, SURFACE_Y, 28)
    val BARRACKS_HINT_OFFSET = BlockPos(-34, SURFACE_Y, 22)
    val TOWER_HINT_OFFSET = BlockPos(-34, SURFACE_Y, 8)
    val CHAIN_HINT_1_OFFSET = BlockPos(-33, SURFACE_Y, -4)
    val CHAIN_HINT_2_OFFSET = BlockPos(-29, SURFACE_Y, -14)
    val REACTOR_OFFSET = BlockPos(-32, SURFACE_Y, -24)
    val RELAY_HINT_OFFSET = BlockPos(-26, SURFACE_Y, -20)
    val ORE_ORIGIN_OFFSET = BlockPos(-39, SURFACE_Y, -17)
    val WALL_A_OFFSET = BlockPos(-10, SURFACE_Y, 8)
    val WALL_A_VANTAGE_OFFSET = BlockPos(-18, SURFACE_Y + 3, 12)
    val WALL_B_OFFSET = BlockPos(-9, SURFACE_Y, -11)
    val TESLA_HINT_OFFSET = BlockPos(-13, SURFACE_Y, -11)
    val ENEMY_BARRACKS_OFFSET = BlockPos(18, SURFACE_Y, -18)
    val ENEMY_TESLA_OFFSET = BlockPos(24, SURFACE_Y, -14)
    val ENEMY_MINER_1_OFFSET = BlockPos(19, SURFACE_Y, -14)
    val ENEMY_MINER_2_OFFSET = BlockPos(22, SURFACE_Y, -18)
    val ENEMY_DEF_WALL_WEST_OFFSET = BlockPos(27, SURFACE_Y, -36)
    val ENEMY_DEF_WALL_SOUTH_OFFSET = BlockPos(36, SURFACE_Y, -27)

    private val SPAN = HALF_SIZE * 2 + 1
    private val terrainData: Pair<IntArray, BooleanArray> by lazy { computeTerrainGrid() }
    private val heightGrid: IntArray get() = terrainData.first
    private val padMask: BooleanArray get() = terrainData.second

    private fun gridIndex(dx: Int, dz: Int): Int {
        val cx = dx.coerceIn(-HALF_SIZE, HALF_SIZE) + HALF_SIZE
        val cz = dz.coerceIn(-HALF_SIZE, HALF_SIZE) + HALF_SIZE
        return cx * SPAN + cz
    }

    private fun computeTerrainGrid(): Pair<IntArray, BooleanArray> {
        val grid = IntArray(SPAN * SPAN)
        val locked = BooleanArray(SPAN * SPAN)

        // Rolling multi-octave plains hills matching MatchWorld's feel (~Y 63..71).
        for (dx in -HALF_SIZE..HALF_SIZE) {
            for (dz in -HALF_SIZE..HALF_SIZE) {
                val raw = 66.5 +
                    2.6 * sin(dx * 0.085 + 0.4) * cos(dz * 0.075 - 0.3) +
                    1.8 * cos((dx - dz) * 0.065 + 0.8) +
                    1.2 * sin((dx + dz) * 0.11 - 0.5)
                grid[gridIndex(dx, dz)] = raw.roundToInt().coerceIn(MIN_TERRAIN_Y, MAX_TERRAIN_Y)
            }
        }

        fun stampPad(minDx: Int, maxDx: Int, minDz: Int, maxDz: Int, height: Int) {
            val clamped = height.coerceIn(MIN_TERRAIN_Y, MAX_TERRAIN_Y)
            for (dx in minDx..maxDx) {
                for (dz in minDz..maxDz) {
                    val idx = gridIndex(dx, dz)
                    grid[idx] = clamped
                    locked[idx] = true
                }
            }
        }

        fun stampRadius(cx: Int, cz: Int, radius: Int, height: Int = grid[gridIndex(cx, cz)]) {
            stampPad(cx - radius, cx + radius, cz - radius, cz + radius, height)
        }

        // Level pads for key landmarks (identical in spirit to MatchWorld.platform).
        val redBaseY = grid[gridIndex(RED_BASE_OFFSET.x, RED_BASE_OFFSET.z)]
        stampRadius(RED_BASE_OFFSET.x, RED_BASE_OFFSET.z, 4, redBaseY)

        val blueBaseY = grid[gridIndex(BLUE_BASE_OFFSET.x, BLUE_BASE_OFFSET.z)]
        stampRadius(BLUE_BASE_OFFSET.x, BLUE_BASE_OFFSET.z, 4, blueBaseY)
        // Enemy perimeter walls sit on the same hilltop elevation as the Blue Base.
        stampPad(26, 28, -40, -32, blueBaseY)
        stampPad(32, 40, -28, -26, blueBaseY)

        // Mineral Reactor & corner ore pile.
        stampRadius(REACTOR_OFFSET.x, REACTOR_OFFSET.z, 3)
        val oreY = grid[gridIndex(ORE_ORIGIN_OFFSET.x + 3, ORE_ORIGIN_OFFSET.z + 1)]
        stampPad(ORE_ORIGIN_OFFSET.x, ORE_ORIGIN_OFFSET.x + 7, ORE_ORIGIN_OFFSET.z, ORE_ORIGIN_OFFSET.z + 3, oreY)

        // Step 7 Wall A + ground-level bad cannon directly behind it (must share level ground so shell hits wall).
        val wallAY = grid[gridIndex(WALL_A_OFFSET.x, WALL_A_OFFSET.z)]
        stampPad(WALL_A_OFFSET.x - 3, WALL_A_OFFSET.x + 2, WALL_A_OFFSET.z - 5, WALL_A_OFFSET.z + 5, wallAY)

        // Step 8 Wall B + Tesla + Raider approach lane.
        val wallBY = grid[gridIndex(WALL_B_OFFSET.x, WALL_B_OFFSET.z)]
        stampPad(WALL_B_OFFSET.x - 5, WALL_B_OFFSET.x + 5, WALL_B_OFFSET.z - 5, WALL_B_OFFSET.z + 5, wallBY)

        // Step 9 Enemy Outpost (Barracks + Tesla + 2 Miner Zombies).
        val outpostY = grid[gridIndex(ENEMY_BARRACKS_OFFSET.x, ENEMY_BARRACKS_OFFSET.z)]
        stampPad(14, 25, -22, -12, outpostY)

        // Relax all non-pad cells so every single adjacent tile has max slope <= 1 block (just like MatchWorld.ease).
        var changed = true
        var guard = 0
        while (changed && guard < 36) {
            changed = false
            guard++
            for (ix in 0 until SPAN) {
                for (iz in 0 until SPAN) {
                    val idx = ix * SPAN + iz
                    if (locked[idx]) continue
                    var lo = MIN_TERRAIN_Y
                    var hi = MAX_TERRAIN_Y
                    if (ix > 0) {
                        val n = grid[(ix - 1) * SPAN + iz]
                        lo = maxOf(lo, n - 1)
                        hi = minOf(hi, n + 1)
                    }
                    if (ix + 1 < SPAN) {
                        val n = grid[(ix + 1) * SPAN + iz]
                        lo = maxOf(lo, n - 1)
                        hi = minOf(hi, n + 1)
                    }
                    if (iz > 0) {
                        val n = grid[ix * SPAN + (iz - 1)]
                        lo = maxOf(lo, n - 1)
                        hi = minOf(hi, n + 1)
                    }
                    if (iz + 1 < SPAN) {
                        val n = grid[ix * SPAN + (iz + 1)]
                        lo = maxOf(lo, n - 1)
                        hi = minOf(hi, n + 1)
                    }
                    val next = if (lo <= hi) grid[idx].coerceIn(lo, hi) else (lo + hi) / 2
                    if (next != grid[idx]) {
                        grid[idx] = next
                        changed = true
                    }
                }
            }
        }
        return grid to locked
    }

    fun groundY(dx: Int, dz: Int): Int = heightGrid[gridIndex(dx, dz)]

    fun surfaceY(dx: Int, dz: Int): Int = groundY(dx, dz) + 1

    fun surfacePos(originX: Int, dx: Int, dz: Int): BlockPos = BlockPos(originX + dx, surfaceY(dx, dz), dz)

    fun vantagePos(originX: Int): BlockPos =
        BlockPos(originX + WALL_A_VANTAGE_OFFSET.x, surfaceY(WALL_A_VANTAGE_OFFSET.x, WALL_A_VANTAGE_OFFSET.z) + 3, WALL_A_VANTAGE_OFFSET.z)

    fun boundsFor(slotIndex: Int): SlotBounds {
        val originX = slotIndex * SLOT_STRIDE
        return SlotBounds(
            slotIndex = slotIndex,
            originX = originX,
            minX = originX - HALF_SIZE,
            maxX = originX + HALF_SIZE,
            minZ = -HALF_SIZE,
            maxZ = HALF_SIZE,
        )
    }

    fun at(originX: Int, dx: Int, y: Int, dz: Int): BlockPos = BlockPos(originX + dx, y, dz)

    fun at(originX: Int, offset: BlockPos): BlockPos =
        BlockPos(originX + offset.x, surfaceY(offset.x, offset.z), offset.z)

    fun skyHeight(level: ServerLevel): Double {
        val factor = MatchRules.SUPER_WEAPON_AIM_HEIGHT_FACTOR
        val height = (GROUND_Y + 4) + (level.maxY - 2 - (GROUND_Y + 4)) * factor
        return height.coerceIn((MAX_TERRAIN_Y + 34).toDouble(), (level.maxY - 8).toDouble())
    }

    fun slotChunks(bounds: SlotBounds): List<ChunkPos> {
        val minCx = Math.floorDiv(bounds.minX, 16)
        val maxCx = Math.floorDiv(bounds.maxX, 16)
        val minCz = Math.floorDiv(bounds.minZ, 16)
        val maxCz = Math.floorDiv(bounds.maxZ, 16)
        val list = ArrayList<ChunkPos>()
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) list.add(ChunkPos(cx, cz))
        }
        return list
    }

    fun primeChunks(level: ServerLevel, bounds: SlotBounds) {
        val source = level.chunkSource
        for (pos in slotChunks(bounds)) source.addTicketWithRadius(TicketType.FORCED, pos, 0)
        source.runDistanceManagerUpdates()
    }

    fun releaseChunks(level: ServerLevel, bounds: SlotBounds) {
        val source = level.chunkSource
        for (pos in slotChunks(bounds)) source.removeTicketWithRadius(TicketType.FORCED, pos, 0)
        source.runDistanceManagerUpdates()
    }

    fun buildSlot(level: ServerLevel, session: TutorialSession) {
        primeChunks(level, session.bounds)
        clearSlot(level, session)
        val b = session.bounds
        val originX = session.originX

        // Sculpt rolling plains terrain across the entire 100x100 slot (works identically on both noise and legacy flat saves).
        val grass = Blocks.GRASS_BLOCK.defaultBlockState()
        val dirt = Blocks.DIRT.defaultBlockState()
        val stone = Blocks.STONE.defaultBlockState()
        val bedrock = Blocks.BEDROCK.defaultBlockState()
        val air = Blocks.AIR.defaultBlockState()

        for (dx in -HALF_SIZE..HALF_SIZE) {
            val x = originX + dx
            for (dz in -HALF_SIZE..HALF_SIZE) {
                val targetY = groundY(dx, dz)
                val existingTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, dz)
                val clearTop = maxOf(existingTop + 2, targetY + 26).coerceAtMost(CLEAR_CEILING_Y)
                for (y in (targetY + 1)..clearTop) {
                    val pos = BlockPos(x, y, dz)
                    if (!level.getBlockState(pos).isAir) level.setBlock(pos, air, Block.UPDATE_NONE)
                }
                level.setBlock(BlockPos(x, targetY, dz), grass, Block.UPDATE_NONE)
                for (dy in 1..3) level.setBlock(BlockPos(x, targetY - dy, dz), dirt, Block.UPDATE_NONE)
                for (y in (BEDROCK_FLOOR_Y + 1)..(targetY - 4)) {
                    level.setBlock(BlockPos(x, y, dz), stone, Block.UPDATE_NONE)
                }
                level.setBlock(BlockPos(x, BEDROCK_FLOOR_Y, dz), bedrock, Block.UPDATE_NONE)
            }
        }

        // Barrier walls around the slot perimeter (do NOT shrink global WorldBorder in multi-slot mode).
        val barrier = Blocks.BARRIER.defaultBlockState()
        for (x in b.minX..b.maxX) {
            for (y in BEDROCK_FLOOR_Y..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(x, y, b.minZ), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(x, y, b.maxZ), barrier, Block.UPDATE_NONE)
            }
        }
        for (z in b.minZ + 1 until b.maxZ) {
            for (y in BEDROCK_FLOOR_Y..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(b.minX, y, z), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(b.maxX, y, z), barrier, Block.UPDATE_NONE)
            }
        }

        // Decorative short grass & wildflowers on natural rolling hills (outside leveled pads).
        decorateFoliage(level, originX)

        // Bases.
        val redPos = at(originX, RED_BASE_OFFSET)
        val bluePos = at(originX, BLUE_BASE_OFFSET)
        session.redBasePos = installBase(level, redPos, session.redTeam, Direction.EAST)
        session.blueBasePos = installBase(level, bluePos, session.blueTeam, Direction.WEST)

        // Rear oak trees behind both bases + scenic corner trees (matching MatchWorld's aesthetic).
        placeOakTree(level, originX, -40, 40)
        placeOakTree(level, originX, 40, -40)
        placeOakTree(level, originX, 36, 34)
        placeOakTree(level, originX, 26, 40)
        placeOakTree(level, originX, -4, -38)

        // Basic enemy perimeter defense around Blue Base (2 walls + 4 Lv1 crossbow towers on top).
        // Keeps single-barracks trickle zombies from piling up during Steps 2-9 while staying out of Step 9's 16-block range.
        val enemyWallWest = placeBuildingForced(level, at(originX, ENEMY_DEF_WALL_WEST_OFFSET), Buildings.WALL, session.blueTeam, Direction.WEST, 1)
        val westTopY = enemyWallWest?.partPositions?.maxOfOrNull { it.y } ?: (surfaceY(27, -36) + 5)
        placeBuildingForced(level, at(originX, 27, westTopY + 1, -35), Buildings.TOWER, session.blueTeam, Direction.WEST, 1)
        placeBuildingForced(level, at(originX, 27, westTopY + 1, -38), Buildings.TOWER, session.blueTeam, Direction.WEST, 1)

        val enemyWallSouth = placeBuildingForced(level, at(originX, ENEMY_DEF_WALL_SOUTH_OFFSET), Buildings.WALL, session.blueTeam, Direction.SOUTH, 1)
        val southTopY = enemyWallSouth?.partPositions?.maxOfOrNull { it.y } ?: (surfaceY(36, -27) + 5)
        placeBuildingForced(level, at(originX, 35, southTopY + 1, -27), Buildings.TOWER, session.blueTeam, Direction.SOUTH, 1)
        placeBuildingForced(level, at(originX, 38, southTopY + 1, -27), Buildings.TOWER, session.blueTeam, Direction.SOUTH, 1)

        // Enemy-owned side Mineral Reactor.
        val reactorPos = at(originX, REACTOR_OFFSET)
        session.reactorPos = installEnemyReactor(level, reactorPos, session.blueTeam, Direction.EAST)

        // Corner ore pile: 32 deepslate iron + 32 deepslate copper (two 4x8 layers).
        SurfaceOres.registerRegion(level, b.minX + 1 until b.maxX, b.minZ + 1 until b.maxZ)
        placeOrePile(level, at(originX, ORE_ORIGIN_OFFSET))

        // Preset friendly walls for Step 7 (Wall A) and Step 8 (Wall B).
        val wallA = placeBuildingForced(level, at(originX, WALL_A_OFFSET), Buildings.WALL, session.redTeam, Direction.EAST, 1)
        if (wallA != null) session.wallAPos = wallA.blockPos.immutable()
        val wallB = placeBuildingForced(level, at(originX, WALL_B_OFFSET), Buildings.WALL, session.redTeam, Direction.EAST, 1)
        if (wallB != null) session.wallBPos = wallB.blockPos.immutable()

        // Small elevated viewing platform behind Wall A for Step 7 demo (pillars extend down to real ground).
        val vantage = vantagePos(originX)
        for (dx in -1..1) {
            for (dz in -1..1) {
                val colX = vantage.x + dx
                val colZ = vantage.z + dz
                val floorY = groundY(colX - originX, colZ)
                level.setBlock(BlockPos(colX, vantage.y - 1, colZ), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL)
                for (y in (floorY + 1) until (vantage.y - 1)) {
                    level.setBlock(BlockPos(colX, y, colZ), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
                }
            }
        }
    }

    fun clearSlot(level: ServerLevel, session: TutorialSession) {
        val b = session.bounds
        SurfaceOres.removeRegion(level, BlockPos(session.originX, 0, 0))
        // Remove all SiteCores in this slot first so their structures/displays/labels clean up properly.
        val cores = SiteCores.inLevel(level).filter { b.contains(it.blockPos) }
        for (core in cores) {
            core.dropModulesOnRemove = false
            core.destroy()
        }
        // Discard all non-player entities in this slot.
        val box = AABB(
            (b.minX - 4).toDouble(),
            level.minY.toDouble(),
            (b.minZ - 4).toDouble(),
            (b.maxX + 5).toDouble(),
            level.maxY.toDouble(),
            (b.maxZ + 5).toDouble(),
        )
        for (entity in level.getEntities(null as Entity?, box) { it !is Player }) {
            entity.discard()
        }
        // Clear any leftover player-placed blocks above ground inside the arena (excluding perimeter barriers).
        val air = Blocks.AIR.defaultBlockState()
        for (dx in (-HALF_SIZE + 1) until HALF_SIZE) {
            val x = session.originX + dx
            for (dz in (-HALF_SIZE + 1) until HALF_SIZE) {
                val baseY = groundY(dx, dz)
                val top = maxOf(level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, dz), baseY + 24).coerceAtMost(CLEAR_CEILING_Y)
                for (y in (baseY + 1)..top) {
                    val pos = BlockPos(x, y, dz)
                    if (!level.getBlockState(pos).isAir) {
                        level.setBlock(pos, air, Block.UPDATE_NONE)
                    }
                }
            }
        }
    }

    private fun decorateFoliage(level: ServerLevel, originX: Int) {
        val shortGrass = Blocks.SHORT_GRASS.defaultBlockState()
        val dandelion = Blocks.DANDELION.defaultBlockState()
        val poppy = Blocks.POPPY.defaultBlockState()
        val oxeye = Blocks.OXEYE_DAISY.defaultBlockState()

        for (dx in (-HALF_SIZE + 2)..(HALF_SIZE - 2)) {
            for (dz in (-HALF_SIZE + 2)..(HALF_SIZE - 2)) {
                if (padMask[gridIndex(dx, dz)]) continue
                val hash = (dx * 73856093) xor (dz * 19349663)
                val roll = abs(hash) % 100
                if (roll >= 14) continue
                val block = when (roll) {
                    0 -> dandelion
                    1 -> poppy
                    2 -> oxeye
                    else -> shortGrass
                }
                level.setBlock(BlockPos(originX + dx, surfaceY(dx, dz), dz), block, Block.UPDATE_NONE)
            }
        }
    }

    private fun placeOakTree(level: ServerLevel, originX: Int, dx: Int, z: Int) {
        val x = originX + dx
        val ground = groundY(dx, z)
        val log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y)
        val leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)
        val trunk = ground + 1
        for (dy in 0..3) level.setBlock(BlockPos(x, trunk + dy, z), log, Block.UPDATE_NONE)
        for (lx in -2..2) {
            for (lz in -2..2) {
                if (abs(lx) == 2 && abs(lz) == 2) continue
                for (dy in 2..3) {
                    if (lx == 0 && lz == 0) continue
                    val pos = BlockPos(x + lx, trunk + dy, z + lz)
                    if (level.getBlockState(pos).isAir) level.setBlock(pos, leaves, Block.UPDATE_NONE)
                }
            }
        }
        for (lx in -1..1) {
            for (lz in -1..1) {
                val pos = BlockPos(x + lx, trunk + 4, z + lz)
                if (level.getBlockState(pos).isAir) level.setBlock(pos, leaves, Block.UPDATE_NONE)
            }
        }
    }

    fun placeBuildingForced(
        level: ServerLevel,
        feet: BlockPos,
        definition: BuildingDefinition,
        team: String,
        facing: Direction,
        rank: Int = 1,
    ): SiteCoreBlockEntity? {
        val lift = BuildingStyles.coreLift(level, definition, rank, facing)
        val origin = feet.above(lift)
        if (level.isOutsideBuildHeight(origin)) return null
        level.setBlock(origin, ModSites.CORE.defaultBlockState(), Block.UPDATE_ALL)
        val site = level.getBlockEntity(origin) as? SiteCoreBlockEntity ?: return null
        site.buildingId = definition.id
        if (definition.id == Buildings.PILLAGER.id) site.towerId = java.util.UUID.randomUUID()
        site.buildingLevel = rank
        site.health = definition.maxHealth(rank)
        site.team = team
        site.facing = facing.serializedName
        site.age = 0
        site.fallAge = 0
        site.actionAge = BuildingCombat.initialActionAge(definition)
        site.producedMonster = SiteCoreBlockEntity.defaultMonster(definition)
        site.marching = true
        site.partPositions.clear()
        site.partPositions.addAll(
            BuildingStyles.apply(level, origin, definition, rank, facing, emptyList()) { pos, state ->
                site.rememberCovered(pos, state)
            },
        )
        site.setChanged()
        return site
    }

    private fun installBase(level: ServerLevel, pos: BlockPos, team: String, facing: Direction): BlockPos {
        val state = ModSites.CORE.defaultBlockState().setValue(SiteCoreBlock.FORM, CoreForm.BEACON)
        level.setBlock(pos, state, Block.UPDATE_ALL)
        val core = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return pos
        core.installBase(team, facing)
        return SiteCores.inLevel(level).firstOrNull {
            it.buildingId == Buildings.BASE.id && it.team == team && it.blockPos.x == pos.x && it.blockPos.z == pos.z
        }?.blockPos?.immutable() ?: pos
    }

    private fun installEnemyReactor(level: ServerLevel, pos: BlockPos, team: String, facing: Direction): BlockPos {
        val state = ModSites.CORE.defaultBlockState().setValue(SiteCoreBlock.FORM, CoreForm.FURNACE)
        level.setBlock(pos, state, Block.UPDATE_ALL)
        val core = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return pos
        core.installMineralReactor(facing)
        val placed = SiteCores.inLevel(level).firstOrNull {
            it.buildingId == Buildings.MINERAL_REACTOR.id && it.blockPos.x == pos.x && it.blockPos.z == pos.z
        } ?: core
        placed.team = team
        placed.refreshTeamAppearance(level, Buildings.MINERAL_REACTOR)
        placed.setChanged()
        return placed.blockPos.immutable()
    }

    fun placeOrePile(level: ServerLevel, origin: BlockPos) {
        // 8x4 footprint x 2 layers = 64 blocks: 32 deepslate iron + 32 deepslate copper.
        val iron = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState()
        val copper = Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState()
        for (dx in 0 until 8) {
            for (dz in 0 until 4) {
                val block = if ((dx + dz) % 2 == 0) iron else copper
                for (dy in 0..1) {
                    val pos = origin.offset(dx, dy, dz)
                    level.setBlock(pos, block, Block.UPDATE_ALL)
                    SurfaceOres.noteOrePlaced(level, pos)
                }
            }
        }
    }
}
