package shina.wallwarRebirth.tutorial

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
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

object TutorialMap {
    const val SLOT_STRIDE = 512
    const val HALF_SIZE = 50
    const val GROUND_Y = 64
    const val SURFACE_Y = 65

    // Relative offsets inside each 100x100 slot centered at (originX, 64, 0).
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
    val WALL_B_OFFSET = BlockPos(-16, SURFACE_Y, -12)
    val TESLA_HINT_OFFSET = BlockPos(-20, SURFACE_Y, -12)
    val ENEMY_BARRACKS_OFFSET = BlockPos(18, SURFACE_Y, -18)
    val ENEMY_TESLA_OFFSET = BlockPos(24, SURFACE_Y, -14)
    val ENEMY_MINER_1_OFFSET = BlockPos(15, SURFACE_Y, -13)
    val ENEMY_MINER_2_OFFSET = BlockPos(21, SURFACE_Y, -22)
    val ENEMY_DEF_WALL_WEST_OFFSET = BlockPos(27, SURFACE_Y, -36)
    val ENEMY_DEF_WALL_SOUTH_OFFSET = BlockPos(36, SURFACE_Y, -27)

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

    fun at(originX: Int, offset: BlockPos): BlockPos = BlockPos(originX + offset.x, offset.y, offset.z)

    fun skyHeight(level: ServerLevel): Double {
        val factor = MatchRules.SUPER_WEAPON_AIM_HEIGHT_FACTOR
        val height = GROUND_Y + (level.maxY - 2 - GROUND_Y) * factor
        return height.coerceIn((GROUND_Y + 36).toDouble(), (level.maxY - 8).toDouble())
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
        // Ensure flat grass ground and clear sky across the slot.
        for (x in b.minX..b.maxX) {
            for (z in b.minZ..b.maxZ) {
                level.setBlock(BlockPos(x, GROUND_Y, z), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_NONE)
            }
        }
        // Barrier walls around the slot perimeter (do NOT shrink global WorldBorder in multi-slot mode).
        val barrier = Blocks.BARRIER.defaultBlockState()
        for (x in b.minX..b.maxX) {
            for (y in level.dimensionType().minY()..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(x, y, b.minZ), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(x, y, b.maxZ), barrier, Block.UPDATE_NONE)
            }
        }
        for (z in b.minZ + 1 until b.maxZ) {
            for (y in level.dimensionType().minY()..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(b.minX, y, z), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(b.maxX, y, z), barrier, Block.UPDATE_NONE)
            }
        }

        // Bases.
        val redPos = at(session.originX, RED_BASE_OFFSET)
        val bluePos = at(session.originX, BLUE_BASE_OFFSET)
        session.redBasePos = installBase(level, redPos, session.redTeam, Direction.EAST)
        session.blueBasePos = installBase(level, bluePos, session.blueTeam, Direction.WEST)

        // Basic enemy perimeter defense around Blue Base (2 walls + 4 Lv1 crossbow towers on top).
        // Keeps single-barracks trickle zombies from piling up during Steps 2-9 while staying out of Step 9's 16-block range.
        val enemyWallWest = placeBuildingForced(level, at(session.originX, ENEMY_DEF_WALL_WEST_OFFSET), Buildings.WALL, session.blueTeam, Direction.WEST, 1)
        val westTopY = enemyWallWest?.partPositions?.maxOfOrNull { it.y } ?: (SURFACE_Y + 5)
        placeBuildingForced(level, at(session.originX, 27, westTopY + 1, -35), Buildings.TOWER, session.blueTeam, Direction.WEST, 1)
        placeBuildingForced(level, at(session.originX, 27, westTopY + 1, -38), Buildings.TOWER, session.blueTeam, Direction.WEST, 1)

        val enemyWallSouth = placeBuildingForced(level, at(session.originX, ENEMY_DEF_WALL_SOUTH_OFFSET), Buildings.WALL, session.blueTeam, Direction.SOUTH, 1)
        val southTopY = enemyWallSouth?.partPositions?.maxOfOrNull { it.y } ?: (SURFACE_Y + 5)
        placeBuildingForced(level, at(session.originX, 35, southTopY + 1, -27), Buildings.TOWER, session.blueTeam, Direction.SOUTH, 1)
        placeBuildingForced(level, at(session.originX, 38, southTopY + 1, -27), Buildings.TOWER, session.blueTeam, Direction.SOUTH, 1)

        // Enemy-owned side Mineral Reactor.
        val reactorPos = at(session.originX, REACTOR_OFFSET)
        session.reactorPos = installEnemyReactor(level, reactorPos, session.blueTeam, Direction.EAST)

        // Corner ore pile: 32 deepslate iron + 32 deepslate copper (two 4x8 layers).
        placeOrePile(level, at(session.originX, ORE_ORIGIN_OFFSET))

        // Preset friendly walls for Step 7 (Wall A) and Step 8 (Wall B).
        val wallA = placeBuildingForced(level, at(session.originX, WALL_A_OFFSET), Buildings.WALL, session.redTeam, Direction.EAST, 1)
        if (wallA != null) session.wallAPos = wallA.blockPos.immutable()
        val wallB = placeBuildingForced(level, at(session.originX, WALL_B_OFFSET), Buildings.WALL, session.redTeam, Direction.EAST, 1)
        if (wallB != null) session.wallBPos = wallB.blockPos.immutable()

        // Small elevated viewing platform behind Wall A for Step 7 demo.
        val vantage = at(session.originX, WALL_A_VANTAGE_OFFSET)
        for (dx in -1..1) {
            for (dz in -1..1) {
                level.setBlock(BlockPos(vantage.x + dx, vantage.y - 1, vantage.z + dz), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL)
                level.setBlock(BlockPos(vantage.x + dx, vantage.y - 2, vantage.z + dz), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
                level.setBlock(BlockPos(vantage.x + dx, vantage.y - 3, vantage.z + dz), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
            }
        }
    }

    fun clearSlot(level: ServerLevel, session: TutorialSession) {
        val b = session.bounds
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
        // Clear any leftover blocks above ground inside the arena (excluding perimeter barriers).
        val air = Blocks.AIR.defaultBlockState()
        for (x in (b.minX + 1) until b.maxX) {
            for (z in (b.minZ + 1) until b.maxZ) {
                for (y in SURFACE_Y..(GROUND_Y + 32)) {
                    val pos = BlockPos(x, y, z)
                    if (!level.getBlockState(pos).isAir) {
                        level.setBlock(pos, air, Block.UPDATE_NONE)
                    }
                }
                level.setBlock(BlockPos(x, GROUND_Y, z), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_NONE)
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

    private fun placeOrePile(level: ServerLevel, origin: BlockPos) {
        // 8x4 footprint x 2 layers = 64 blocks: 32 deepslate iron + 32 deepslate copper.
        val iron = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState()
        val copper = Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState()
        for (dx in 0 until 8) {
            for (dz in 0 until 4) {
                val block = if ((dx + dz) % 2 == 0) iron else copper
                level.setBlock(BlockPos(origin.x + dx, origin.y, origin.z + dz), block, Block.UPDATE_ALL)
                level.setBlock(BlockPos(origin.x + dx, origin.y + 1, origin.z + dz), block, Block.UPDATE_ALL)
            }
        }
    }
}
