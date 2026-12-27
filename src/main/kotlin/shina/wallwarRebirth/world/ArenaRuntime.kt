package shina.wallwarRebirth.world

import it.unimi.dsi.fastutil.longs.LongOpenHashSet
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
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.maps.FrozenHighlandsMap
import shina.wallwarRebirth.world.maps.MossyRuinsMap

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
    private var saveAt = Long.MAX_VALUE
    private var navigation: ArenaNavigation? = null

    // Track provenance, not material. Scenery, structures and self-rescue pillars
    // can use exactly the same block as a player-built shortcut.
    private val playerPlanks = LongOpenHashSet()

    fun playerPlank(level: Level, x: Int, y: Int, z: Int): Boolean =
        active(level) && !playerPlanks.isEmpty() && playerPlanks.contains(BlockPos.asLong(x, y, z))

    fun placePlank(level: ServerLevel, pos: BlockPos) {
        if (active(level) && playerPlanks.add(pos.asLong())) changed(level)
    }

    fun removePlank(level: ServerLevel, pos: BlockPos) {
        if (active(level) && !playerPlanks.isEmpty() && playerPlanks.remove(pos.asLong())) changed(level)
    }

    fun install(layout: ArenaLayout, level: ServerLevel, saved: CompoundTag? = null) {
        check(level.dimension() == MatchRules.DIMENSION)
        clear()
        owner = level
        if (saved != null) layout.decorations?.restore(saved.getCompoundOrEmpty("Decorations"))
        saved?.getLongArray("PlayerPlanks")?.orElse(null)?.let { positions ->
            for (pos in positions) playerPlanks.add(pos)
        }
        SurfaceOres.install(level, layout, restored = saved != null)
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
        val layout = requireNotNull(navigation).layout
        tag.putBoolean("DecoratedTerrain", layout.decorated)
        tag.putBoolean("GatedTerrain", layout.gated)
        if (layout.city != null) tag.putBoolean("TemplePlaza", layout.temple)
        layout.decorations?.let { tag.put("Decorations", it.save()) }
        tag.putLongArray("PlayerPlanks", playerPlanks.toLongArray())
        ArenaBridges.save(tag)
        ArenaBarriers.save(tag)
    }

    fun restore(level: ServerLevel, tag: CompoundTag) {
        val decorated = tag.getBooleanOr("DecoratedTerrain", false)
        val gated = tag.getBooleanOr("GatedTerrain", false)
        val map = ArenaMaps.active()
        val layout = when (map.id) {
            ArenaMaps.FROZEN_ID -> FrozenHighlandsMap.layout(Match.mapSize, decorated, gated)
            ArenaMaps.RUINS_ID -> MossyRuinsMap.layout(Match.mapSize, decorated, gated,
                temple = gated && tag.getBooleanOr("TemplePlaza", false))
            else -> map.layout(Match.mapSize, level, decorated)
        }
        install(layout, level, tag)
    }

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
        owner?.let { SurfaceOres.clearCache(it) }
        ArenaBarriers.clear()
        ArenaBridges.clear()
        playerPlanks.clear()
        navigation = null
        owner = null
        saveAt = Long.MAX_VALUE
    }

    // Match owns persistence. Batch damage until the next second and flush
    // completed repairs at the end of this tick, outside entity iteration.
    fun changed(level: ServerLevel, immediate: Boolean = false) {
        if (!active(level)) return
        val now = level.gameTime
        val interval = MatchRules.TICKS_PER_SECOND.toLong()
        val deadline = if (immediate) now else now + (interval - now % interval) % interval
        saveAt = minOf(saveAt, deadline)
    }

    fun saveDue(level: ServerLevel) = active(level) && level.gameTime >= saveAt

    fun saved(level: ServerLevel) {
        if (active(level)) saveAt = Long.MAX_VALUE
    }

    fun tick(level: ServerLevel) {
        if (!active(level) || level.gameTime % MatchRules.TICKS_PER_SECOND != 0L) return
        ArenaBarriers.display(level)
        ArenaBridges.tick(level)
    }

    fun active(level: Level) = owner === level
    private fun routes(level: Level) = if (active(level)) navigation else null
    fun constructionTerrain(level: Level) = routes(level)?.layout?.takeIf { it.gated }

    fun replaceableDecoration(level: ServerLevel, pos: BlockPos) =
        routes(level)?.layout?.decorations?.replaceable(level, pos) == true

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
