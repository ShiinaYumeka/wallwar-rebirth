package shina.wallwarRebirth.world
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.CoreForm
import shina.wallwarRebirth.building.ModSites
import shina.wallwarRebirth.building.Relay
import shina.wallwarRebirth.building.SiteCoreBlock
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.contract.WallwarTeams
import kotlin.math.abs
import kotlin.math.atan2

object MatchWorld {
    private const val TICKET_RADIUS = 0
    private const val BASE_INTERIOR_RADIUS = 2
    private var loading: List<ChunkPos> = emptyList()

    data class Built(
        val redBase: BlockPos,
        val blueBase: BlockPos,
        val redSpawn: Match.Spawn,
        val blueSpawn: Match.Spawn,
    )

    fun prime(server: MinecraftServer): Boolean {
        val level = server.getLevel(MatchRules.DIMENSION) ?: return false
        val positions = chunkPositions()
        val source = level.chunkSource
        for (pos in positions) source.addTicketWithRadius(TicketType.FORCED, pos, TICKET_RADIUS)
        source.runDistanceManagerUpdates()
        loading = positions
        return true
    }

    fun loaded(server: MinecraftServer): Boolean {
        if (loading.isEmpty()) return false
        val level = server.getLevel(MatchRules.DIMENSION) ?: return false
        val source = level.chunkSource
        source.runDistanceManagerUpdates()
        return loading.all { source.getChunkNow(it.x, it.z) != null }
    }

    fun release(server: MinecraftServer) {
        val level = server.getLevel(MatchRules.DIMENSION) ?: return
        val positions = loading.ifEmpty { chunkPositions() }
        val source = level.chunkSource
        for (pos in positions) source.removeTicketWithRadius(TicketType.FORCED, pos, TICKET_RADIUS)
        source.runDistanceManagerUpdates()
        loading = emptyList()
    }

    fun build(server: MinecraftServer): Built? {
        if (!loaded(server)) return null
        val level = server.getLevel(MatchRules.DIMENSION) ?: return null
        val size = Match.mapSize
        val min = -size / 2
        val max = min + size - 1
        val plan = ArenaMaps.active().layout(size, level)
        val border = level.worldBorder
        border.setCenter(0.0, 0.0)
        border.size = size.toDouble()
        ArenaTerrain.generate(level, plan)
        wall(level, min, max)
        val red = plan.base
        val blue = plan.mirror(red)
        val redCore = placeBase(level, red, WallwarTeams.RED, facing(red, blue)) ?: return null
        val blueCore = placeBase(level, blue, WallwarTeams.BLUE, facing(blue, red)) ?: return null
        for (core in listOf(plan.reactor, plan.mirror(plan.reactor))) {
            placeMineralReactor(level, core, facing(core, BlockPos.ZERO))
            if (SiteCores.inLevel(level).none { it.blockPos.x == core.x && it.blockPos.z == core.z }) return null
        }
        ArenaRuntime.install(plan, level)
        val redSpawn = spawnInBase(level, WallwarTeams.RED, redCore, blueCore) ?: return null
        val blueSpawn = spawnInBase(level, WallwarTeams.BLUE, blueCore, redCore) ?: return null
        level.dayTime = MatchRules.DAY_TIME
        level.setWeatherParameters(6000, 0, false, false)
        return Built(
            redCore,
            blueCore,
            redSpawn,
            blueSpawn,
        )
    }

    private fun chunkPositions(): List<ChunkPos> {
        val size = Match.mapSize
        val min = -size / 2
        val max = min + size - 1
        val chunkMin = Math.floorDiv(min, 16)
        val chunkMax = Math.floorDiv(max, 16)
        val positions = ArrayList<ChunkPos>((chunkMax - chunkMin + 1) * (chunkMax - chunkMin + 1))
        for (cx in chunkMin..chunkMax) {
            for (cz in chunkMin..chunkMax) positions.add(ChunkPos(cx, cz))
        }
        return positions
    }

    private fun wall(level: ServerLevel, min: Int, max: Int) {
        val barrier = Blocks.BARRIER.defaultBlockState()
        for (x in min..max) {
            for (y in level.dimensionType().minY()..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(x, y, min), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(x, y, max), barrier, Block.UPDATE_NONE)
            }
        }
        for (z in min + 1 until max) {
            for (y in level.dimensionType().minY()..MatchRules.BARRIER_TOP) {
                level.setBlock(BlockPos(min, y, z), barrier, Block.UPDATE_NONE)
                level.setBlock(BlockPos(max, y, z), barrier, Block.UPDATE_NONE)
            }
        }
    }

    private fun direction(delta: Int): Int = when {
        delta > 0 -> 1
        delta < 0 -> -1
        else -> 0
    }

    private fun placeBase(level: ServerLevel, pos: BlockPos, team: String, facing: Direction): BlockPos? {
        val state = ModSites.CORE.defaultBlockState().setValue(SiteCoreBlock.FORM, CoreForm.BEACON)
        level.setBlock(pos, state, Block.UPDATE_ALL)
        val core = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        core.installBase(team, facing)
        return Relay.teamBase(level, team)?.blockPos
    }

    private fun placeMineralReactor(level: ServerLevel, pos: BlockPos, facing: Direction) {
        val state = ModSites.CORE.defaultBlockState().setValue(SiteCoreBlock.FORM, CoreForm.FURNACE)
        level.setBlock(pos, state, Block.UPDATE_ALL)
        val core = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return
        core.installMineralReactor(facing)
    }

    private fun facing(from: BlockPos, to: BlockPos): Direction {
        val dx = to.x - from.x
        val dz = to.z - from.z
        return if (abs(dx) >= abs(dz)) {
            if (dx >= 0) Direction.EAST else Direction.WEST
        } else {
            if (dz >= 0) Direction.SOUTH else Direction.NORTH
        }
    }

    internal fun spawnInBase(level: ServerLevel, team: String, expected: BlockPos, opponent: BlockPos): Match.Spawn? {
        // Older saves record the platform position from before the core was raised.
        level.getChunk(expected)
        val site = Relay.teamBase(level, team) ?: return null
        val core = site.blockPos
        val preferred = core.offset(direction(opponent.x - core.x), 0, direction(opponent.z - core.z))
        fun usable(feet: BlockPos) = feet.below() in site.partPositions && safeSpawn(level, feet)
        if (usable(preferred)) return spawnFacing(preferred, opponent)
        val interior = BlockPos.betweenClosed(
            core.offset(-BASE_INTERIOR_RADIUS, 0, -BASE_INTERIOR_RADIUS),
            core.offset(BASE_INTERIOR_RADIUS, 0, BASE_INTERIOR_RADIUS),
        )
        val feet = interior.asSequence().filter(::usable).map { it.immutable() }
            .minByOrNull { it.distSqr(preferred) } ?: return null
        return spawnFacing(feet, opponent)
    }

    internal fun safeFallbackSpawn(level: ServerLevel, stored: Match.Spawn): Match.Spawn? {
        val old = BlockPos.containing(stored.x, stored.y, stored.z)
        if (safeSpawn(level, old)) return stored
        val feet = BlockPos.spiralAround(old, 3, Direction.EAST, Direction.SOUTH).asSequence().map { column ->
            BlockPos(column.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.x, column.z), column.z)
        }.firstOrNull { safeSpawn(level, it) } ?: return null
        return Match.Spawn(feet.x + 0.5, feet.y.toDouble(), feet.z + 0.5, stored.yaw)
    }

    private fun safeSpawn(level: ServerLevel, feet: BlockPos): Boolean {
        if (level.isOutsideBuildHeight(feet.above()) || !level.worldBorder.isWithinBounds(feet)) return false
        val floor = feet.below()
        val ground = level.getBlockState(floor)
        if (!ground.isCollisionShapeFullBlock(level, floor)) return false
        if (!ground.fluidState.isEmpty || !level.getBlockState(feet).isAir ||
            !level.getBlockState(feet.above()).isAir
        ) return false
        val box = EntityType.PLAYER.dimensions.makeBoundingBox(Vec3.atBottomCenterOf(feet))
        return !level.getBlockCollisions(null, box).iterator().hasNext()
    }

    private fun spawnFacing(feet: BlockPos, toward: BlockPos): Match.Spawn {
        val yaw = Math.toDegrees(atan2(-(toward.x - feet.x).toDouble(), (toward.z - feet.z).toDouble())).toFloat()
        return Match.Spawn(feet.x + 0.5, feet.y.toDouble(), feet.z + 0.5, yaw)
    }
}
