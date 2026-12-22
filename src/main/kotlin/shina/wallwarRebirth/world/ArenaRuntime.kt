package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.rules.MatchRules

/** Match-scoped terrain services, independent of whether the map has repairable bridges. */
internal object ArenaRuntime {
    private const val ENTITY_TICKING_RADIUS = 2
    // Do not share /forceload tickets or persist the match's simulation area in world data.
    // On restart, only a live match reacquires these tickets.
    private val simulation = TicketType(TicketType.NO_TIMEOUT,
        TicketType.FLAG_LOADING or TicketType.FLAG_SIMULATION or TicketType.FLAG_KEEP_DIMENSION_ACTIVE)

    fun registerTickets() {
        Registry.register(BuiltInRegistries.TICKET_TYPE, WallwarMod.idOf("arena_simulation"), simulation)
    }

    private val tickingChunks = mutableSetOf<ChunkPos>()
    private var owner: ServerLevel? = null
    private var navigation: ArenaNavigation? = null

    fun install(layout: ArenaLayout, level: ServerLevel, saved: CompoundTag? = null) {
        check(level.dimension() == MatchRules.DIMENSION)
        clear()
        owner = level
        val routes = ArenaNavigation(layout)
        navigation = routes
        ArenaBarriers.install(layout, level, saved)
        ArenaBridges.install(routes, level, saved)
        // Generation tickets only load blocks. Remote islands need entity ticks even without players.
        if (Match.phase != Match.Phase.SETTLE) {
            for (cx in (layout.min shr 4)..(layout.max shr 4)) for (cz in (layout.min shr 4)..(layout.max shr 4)) {
                val chunk = ChunkPos(cx, cz)
                if ((chunk.minBlockX..chunk.maxBlockX).any { x ->
                        (chunk.minBlockZ..chunk.maxBlockZ).any { z -> layout.island(x, z) != 0 }
                    }) tickingChunks += chunk
            }
            for (span in layout.fixedBridges) span.deck.mapTo(tickingChunks) { ChunkPos(it) }
            for (span in layout.bridges) span.deck.mapTo(tickingChunks) { ChunkPos(it) }
            for (chunk in tickingChunks) {
                level.chunkSource.addTicketWithRadius(simulation, chunk, ENTITY_TICKING_RADIUS)
            }
        }
    }

    fun save(level: ServerLevel, tag: CompoundTag) {
        if (!active(level)) return
        tag.putBoolean("DecoratedTerrain", requireNotNull(navigation).layout.decorated)
        ArenaBridges.save(tag)
        ArenaBarriers.save(tag)
    }

    fun restore(level: ServerLevel, tag: CompoundTag) =
        install(ArenaMaps.active().layout(Match.mapSize, level, tag.getBooleanOr("DecoratedTerrain", false)), level, tag)

    fun finish() {
        ArenaBarriers.finish()
        ArenaBridges.finish()
        owner?.let { level ->
            for (chunk in tickingChunks) {
                level.chunkSource.removeTicketWithRadius(simulation, chunk, ENTITY_TICKING_RADIUS)
            }
        }
        tickingChunks.clear()
    }

    fun clear() {
        finish()
        ArenaBarriers.clear()
        ArenaBridges.clear()
        navigation = null
        owner = null
    }

    fun tick(level: ServerLevel) {
        if (!active(level) || !Match.worldReady || Match.phase == Match.Phase.SETTLE) return
        if (level.gameTime % MatchRules.TICKS_PER_SECOND != 0L) return
        if (ArenaBridges.dirty || ArenaBarriers.dirty) {
            MatchPersistence.save(level.server)
            ArenaBridges.dirty = false
            ArenaBarriers.dirty = false
        }
        ArenaBarriers.display(level)
        ArenaBridges.tick(level)
    }

    fun active(level: Level) = owner === level
    private fun routes(level: Level) = if (active(level)) navigation else null
    fun ocean(level: Level) = routes(level)?.layout?.ocean == true
    fun restricted(level: Level, p: BlockPos) = routes(level)?.layout?.isBuildForbidden(p) == true
    fun permanent(level: Level, p: BlockPos) = routes(level)?.layout?.protected(p) == true
    fun protectedBlock(level: Level, p: BlockPos) =
        permanent(level, p) || ArenaBridges.holds(level, p) || ArenaBarriers.holds(level, p)

    fun blast(level: ServerLevel, center: Vec3, radius: Double, damage: Int) {
        if (!active(level) || !Match.isFight() || damage <= 0) return
        ArenaBarriers.blast(level, center, radius, damage)
        ArenaBridges.blast(level, center, radius, damage)
    }

    fun reachable(level: Level, source: BlockPos, goal: BlockPos) =
        routes(level)?.reachable(source, goal) ?: true

    fun waypoint(level: Level, source: BlockPos, goal: BlockPos) =
        routes(level)?.waypoint(source, goal)

    fun terrainRoutes(level: Level) = routes(level)?.layout?.terrainRoutes
}
