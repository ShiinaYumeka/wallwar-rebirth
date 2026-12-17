package shina.wallwarRebirth.world

import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.rules.MatchRules

internal class ArenaBridge(val span: BridgeSpan) {
    var health = if (span.startsBroken) 0 else MatchRules.BRIDGE_MAX_HEALTH
    var protectedUntil = 0L
    val broken get() = health == 0
    val labels = mutableMapOf<BlockPos, Display.TextDisplay>()
    val bounds = AABB.encapsulatingFullBlocks(span.deck.first(), span.deck.last())

    fun lay(level: ServerLevel, flags: Int = Block.UPDATE_NONE) {
        for (head in span.heads) {
            if (!shina.wallwarRebirth.building.SiteCores.ownsBlock(level, head)) {
                level.setBlock(head, Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), flags)
            }
        }
        if (broken) return
        for (i in 1..span.length) for (lane in span.lanes) {
            val material = if (kotlin.math.abs(lane) == span.halfWidth) Blocks.STONE_BRICKS else Blocks.DEEPSLATE_TILES
            level.setBlock(span.at(i, lane), material.defaultBlockState(), flags)
        }
    }

    // Snapshot all five lanes, even cells already matching the restored deck on the server.
    fun deckPackets(level: ServerLevel) = span.deck.groupBy { SectionPos.of(it) }.mapValues { (section, cells) ->
        val positions = ShortOpenHashSet()
        for (p in cells) positions.add(SectionPos.sectionRelativePos(p))
        val first = cells.first()
        val blocks = level.getChunkAt(first).getSection(level.getSectionIndex(first.y))
        ClientboundSectionBlocksUpdatePacket(section, positions, blocks)
    }

    fun display(level: ServerLevel) {
        val second = MatchRules.TICKS_PER_SECOND
        val seconds = (protectedUntil - level.gameTime + second - 1) / second
        val line = when {
            broken -> Component.literal("桥梁已断 · 右键派无职业村民修复").withStyle(ChatFormatting.RED)
            seconds > 0 -> Component.literal("桥梁 · 修复保护 ${seconds}s").withStyle(ChatFormatting.AQUA)
            else -> Component.literal("桥梁 · 生命 $health/${MatchRules.BRIDGE_MAX_HEALTH}")
                .withStyle(if (health < MatchRules.BRIDGE_MAX_HEALTH) ChatFormatting.GOLD else ChatFormatting.WHITE)
        }
        for (p in span.heads) {
            if (!level.chunkSource.hasChunk(p.x shr 4, p.z shr 4)) continue
            val old = labels[p]
            if (old != null && !old.isRemoved) {
                if (old.text != line) old.text = line
                continue
            }
            val label = Display.TextDisplay(EntityType.TEXT_DISPLAY, level).apply {
                setPos(p.x + 0.5, p.y + 2.35, p.z + 0.5)
                billboardConstraints = Display.BillboardConstraints.CENTER
                text = line
                addTag("wallwar_bridge_label")
            }
            labels[p] = label
            level.addFreshEntity(label)
        }
    }
}

internal object ArenaBridges {
    private var plan: ArenaLayout? = null
    private val bridges = mutableListOf<ArenaBridge>()
    private var dirty = false
    private const val ENTITY_TICKING_RADIUS = 2
    private var tickingLevel: ServerLevel? = null
    private val tickingChunks = mutableSetOf<ChunkPos>()
    private val routes = HashMap<Pair<Int, Int>, Pair<BlockPos, BlockPos>>()
    private val cells = HashMap<BlockPos, ArenaBridge>()
    private val heads = HashMap<BlockPos, ArenaBridge>()

    fun install(layout: ArenaLayout, level: ServerLevel, saved: CompoundTag? = null) {
        check(level.dimension() == MatchRules.DIMENSION)
        clear()
        ArenaBarriers.install(layout, level, saved)
        val state = saved?.getCompoundOrEmpty("Bridges")
        plan = layout
        for (span in layout.bridges) {
            val bridge = ArenaBridge(span)
            bridges.add(bridge)
            for (p in span.deck) cells[p] = bridge
            for (p in span.heads) heads[p] = bridge
            if (state == null) bridge.lay(level)
            else {
                bridge.health = state.getIntOr(span.id, bridge.health).coerceIn(0, MatchRules.BRIDGE_MAX_HEALTH)
                bridge.protectedUntil = state.getLongOr(span.id + "_until", 0L)
                bridge.lay(level)
                if (bridge.broken) for (p in span.deck) {
                    val block = level.getBlockState(p).block
                    if (block == Blocks.DEEPSLATE_TILES || block == Blocks.STONE_BRICKS) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
                    }
                }
            }
        }
        // Generation tickets only load blocks. Remote islands need entity ticks even without players.
        if (Match.phase != Match.Phase.SETTLE) {
            tickingLevel = level
            for (cx in (layout.min shr 4)..(layout.max shr 4)) for (cz in (layout.min shr 4)..(layout.max shr 4)) {
                val chunk = ChunkPos(cx, cz)
                if ((chunk.minBlockX..chunk.maxBlockX).any { x ->
                        (chunk.minBlockZ..chunk.maxBlockZ).any { z -> layout.island(x, z) != 0 }
                    }) tickingChunks += chunk
            }
            for (span in layout.fixedBridges) span.deck.mapTo(tickingChunks) { ChunkPos(it) }
            cells.keys.mapTo(tickingChunks) { ChunkPos(it) }
            for (chunk in tickingChunks) {
                level.chunkSource.addTicketWithRadius(TicketType.FORCED, chunk, ENTITY_TICKING_RADIUS)
            }
        }
        rebuildRoutes()
    }

    private fun rebuildRoutes() {
        routes.clear()
        val layout = plan ?: return
        if (layout.canyon) layout.terrainRoutes?.middleOpen = !bridges.single().broken
        if (!layout.ocean) return
        val spans = bridges.filterNot { it.broken }.map { it.span } + layout.fixedBridges
        val links = spans.flatMap { listOf(it.from to it.to, it.to to it.from) }
        fun id(p: BlockPos) = layout.island(p.x, p.z)
        for (goal in links.map { id(it.first) }.distinct()) {
            val queue = ArrayDeque(listOf(goal))
            val seen = mutableSetOf(goal)
            while (queue.isNotEmpty()) {
                val at = queue.removeFirst()
                for ((a, b) in links) if (id(b) == at && seen.add(id(a))) {
                    routes[id(a) to goal] = a to b
                    queue.add(id(a))
                }
            }
        }
    }

    // A broken edge may still have both banks accessible via the mining loop.
    fun repairHead(bridge: ArenaBridge, source: BlockPos): BlockPos {
        val layout = requireNotNull(plan)
        val span = bridge.span
        if (layout.canyon) return if (source.x < 0) span.from else span.to
        val dest = layout.island(source.x, source.z)
        if (dest == 0) return span.heads.minBy { it.distSqr(source) }
        return span.heads.filter { head ->
            val bank = layout.island(head.x, head.z)
            dest == bank || routes.containsKey(dest to bank)
        }.ifEmpty { span.heads }.minBy { it.distSqr(source) }
    }

    fun reachable(level: Level, source: BlockPos, goal: BlockPos): Boolean {
        if (!active(level)) return true
        val layout = plan ?: return true
        layout.terrainRoutes?.let { return it.reachable(source, goal) }
        if (bridges.isEmpty()) return true
        val start = layout.island(source.x, source.z)
        val dest = layout.island(goal.x, goal.z)
        if (start == 0 || dest == 0) return true
        return start == dest || routes.containsKey(start to dest)
    }

    fun routeDistance(level: Level, source: BlockPos, goal: BlockPos): Int? {
        if (!active(level)) return null
        return plan?.terrainRoutes?.distance(source, goal)
    }

    fun waypoint(level: Level, source: BlockPos, goal: BlockPos): BlockPos? {
        if (!active(level)) return null
        val layout = plan ?: return null
        layout.terrainRoutes?.let { return it.waypoint(source, goal) }
        if (bridges.isEmpty()) return null
        val start = layout.island(source.x, source.z)
        val sourceBridge = layout.fixedAt(source)
        val targetBridge = layout.fixedAt(goal)
        val dest = if (targetBridge != null) {
            if (targetBridge == sourceBridge) return null
            // A building on a causeway can be approached from either connected bank.
            val bank = targetBridge.heads.filter {
                val id = layout.island(it.x, it.z)
                start == 0 || start == id || routes.containsKey(start to id)
            }.minByOrNull { it.distSqr(source) } ?: return null
            layout.island(bank.x, bank.z)
        } else layout.island(goal.x, goal.z)
        if (dest == 0) return null
        if (start == 0) {
            val span = sourceBridge ?: cells[source.atY(MatchRules.CORAL_SEA_LEVEL + 1)]?.span ?: return null
            val island = layout.island(span.from.x, span.from.z)
            val forward = routes[island to dest]?.first == span.from
            return (if (forward) span.to else span.from).above()
        }
        val (near, far) = routes[start to dest] ?: return null
        return (if (source.distSqr(near) > 16.0) near else far).above()
    }

    fun save(level: ServerLevel, tag: CompoundTag) {
        if (!active(level)) return
        val state = CompoundTag()
        for (bridge in bridges) {
            state.putInt(bridge.span.id, bridge.health)
            state.putLong(bridge.span.id + "_until", bridge.protectedUntil)
        }
        tag.put("Bridges", state)
        ArenaBarriers.save(tag)
    }

    fun restore(level: ServerLevel, tag: CompoundTag) =
        install(ArenaMaps.active().layout(Match.mapSize, level), level, tag)

    fun finish() {
        ArenaBarriers.finish()
        BridgeRepair.clear()
        tickingLevel?.let { level ->
            for (chunk in tickingChunks) {
                level.chunkSource.removeTicketWithRadius(TicketType.FORCED, chunk, ENTITY_TICKING_RADIUS)
            }
        }
        tickingChunks.clear()
        tickingLevel = null
        for (bridge in bridges) {
            bridge.labels.values.forEach { it.discard() }
            bridge.labels.clear()
        }
    }

    fun clear() {
        finish()
        ArenaBarriers.clear()
        plan = null
        routes.clear()
        dirty = false
        bridges.clear()
        cells.clear()
        heads.clear()
    }

    fun tick(level: ServerLevel) {
        if (!active(level) || !Match.worldReady || Match.phase == Match.Phase.SETTLE) return
        if (level.gameTime % MatchRules.TICKS_PER_SECOND == 0L) {
            if (dirty) {
                MatchPersistence.save(level.server)
                dirty = false
            }
            ArenaBarriers.display(level)
            BridgeRepair.prune(level)
            bridges.forEach { it.display(level) }
        }
    }

    fun ownsLabel(entity: net.minecraft.world.entity.Entity) = bridges.any { entity in it.labels.values }

    fun active(level: Level) = plan != null && level.dimension() == MatchRules.DIMENSION
    fun ocean(level: Level) = active(level) && plan?.ocean == true
    fun hasBridges(level: Level) = active(level) && bridges.isNotEmpty()
    fun markDirty() { dirty = true }

    fun nearLanding(level: Level, p: BlockPos) = hasBridges(level) && heads.keys.any {
        kotlin.math.abs(it.x - p.x) <= 5 && kotlin.math.abs(it.z - p.z) <= 5
    }

    fun restricted(level: Level, p: BlockPos) = active(level) && plan?.isBuildForbidden(p) == true
    fun permanent(level: Level, p: BlockPos) = active(level) && plan?.protected(p) == true
    fun protectedBlock(level: Level, p: BlockPos) = permanent(level, p) || holds(level, p) || ArenaBarriers.holds(level, p)

    fun holds(level: Level, p: BlockPos) = active(level) && (p in heads || cells[p]?.broken == false)
    fun head(level: Level, p: BlockPos) = if (active(level)) heads[p] else null
    fun broken(level: Level) = if (active(level)) bridges.filter { it.broken } else emptyList()

    fun mine(player: ServerPlayer, p: BlockPos): Boolean {
        val bridge = cells[p] ?: return false
        if (!active(player.level()) || !Match.isFight() || !player.isAlive || player.isSpectator ||
            Match.member(player.uuid)?.team.isNullOrEmpty()) return false
        return damage(player.level(), bridge, 1)
    }

    fun blast(level: ServerLevel, center: Vec3, radius: Double, damage: Int) {
        if (!active(level) || !Match.isFight()) return
        ArenaBarriers.blast(level, center, radius, damage)
        // Each rectangular deck is tested once, independently of the number of blocks hit.
        for (bridge in bridges) {
            if (bridge.bounds.distanceToSqr(center) <= radius * radius) damage(level, bridge, damage)
        }
    }

    private fun damage(level: ServerLevel, bridge: ArenaBridge, amount: Int): Boolean {
        if (bridge.broken || level.gameTime < bridge.protectedUntil || amount <= 0) return false
        bridge.health = (bridge.health - amount).coerceAtLeast(0)
        if (bridge.broken) {
            for (p in bridge.span.deck) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
            rebuildRoutes()
            announce(level, bridge, "【${bridge.span.name}】已坍塌！")
        }
        bridge.display(level)
        dirty = true
        return true
    }

    fun repair(level: ServerLevel, bridge: ArenaBridge, team: String) {
        check(bridge in bridges && bridge.broken && active(level))
        bridge.health = MatchRules.BRIDGE_MAX_HEALTH
        bridge.lay(level, Block.UPDATE_NEIGHBORS)
        for ((section, packet) in bridge.deckPackets(level)) {
            for (player in level.chunkSource.chunkMap.getPlayers(section.chunk(), false)) {
                player.connection.send(packet)
            }
        }
        rebuildRoutes()
        bridge.protectedUntil = level.gameTime + MatchRules.BRIDGE_REPAIR_INVULNERABLE_TICKS
        announce(level, bridge, "$team 修复了【${bridge.span.name}】，获得 30 秒保护")
        bridge.display(level)
        MatchPersistence.save(level.server)
    }

    private fun announce(level: ServerLevel, bridge: ArenaBridge, message: String) {
        val p = bridge.bounds.center
        val sound = if (bridge.broken) SoundEvents.GENERIC_EXPLODE.value() else SoundEvents.ANVIL_USE
        level.playSound(null, BlockPos.containing(p), sound, SoundSource.BLOCKS, 3f, 1f)
        val particle = if (bridge.broken) ParticleTypes.EXPLOSION else ParticleTypes.HAPPY_VILLAGER
        level.sendParticles(particle, p.x, p.y + 1, p.z, 36, bridge.bounds.xsize / 4, 0.4, bridge.bounds.zsize / 4, 0.1)
        level.players().forEach { it.sendSystemMessage(Component.literal(message)) }
    }
}
