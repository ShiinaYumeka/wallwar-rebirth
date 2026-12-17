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
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingMining
import shina.wallwarRebirth.building.SiteCores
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
            // Reading the chunk first also covers restart, before its cores enter the live index.
            val current = level.getBlockState(head)
            if (!BuildingMining.holds(current) && !SiteCores.ownsBlock(level, head)) {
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
    private var navigation: ArenaNavigation? = null
    private val bridges = mutableListOf<ArenaBridge>()
    var dirty = false
    private val cells = HashMap<BlockPos, ArenaBridge>()
    private val heads = HashMap<BlockPos, ArenaBridge>()

    fun install(routes: ArenaNavigation, level: ServerLevel, saved: CompoundTag?) {
        navigation = routes
        val state = saved?.getCompoundOrEmpty("Bridges")
        for (span in routes.layout.bridges) {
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
        rebuildRoutes()
    }

    private fun rebuildRoutes() {
        navigation?.update(bridges.filterNot { it.broken }.map { it.span })
    }

    fun repairHead(bridge: ArenaBridge, source: BlockPos) =
        requireNotNull(navigation).repairHead(bridge.span, source)

    fun save(tag: CompoundTag) {
        val state = CompoundTag()
        for (bridge in bridges) {
            state.putInt(bridge.span.id, bridge.health)
            state.putLong(bridge.span.id + "_until", bridge.protectedUntil)
        }
        tag.put("Bridges", state)
    }

    fun finish() {
        BridgeRepair.clear()
        for (bridge in bridges) {
            bridge.labels.values.forEach { it.discard() }
            bridge.labels.clear()
        }
    }

    fun clear() {
        navigation = null
        dirty = false
        bridges.clear()
        cells.clear()
        heads.clear()
    }

    fun tick(level: ServerLevel) {
        BridgeRepair.prune(level)
        bridges.forEach { it.display(level) }
    }

    fun ownsLabel(entity: net.minecraft.world.entity.Entity) = bridges.any { entity in it.labels.values }

    fun hasBridges(level: Level) = ArenaRuntime.active(level) && bridges.isNotEmpty()
    fun nearLanding(level: Level, p: BlockPos) = hasBridges(level) && heads.keys.any {
        kotlin.math.abs(it.x - p.x) <= 5 && kotlin.math.abs(it.z - p.z) <= 5
    }

    fun holds(level: Level, p: BlockPos) = ArenaRuntime.active(level) && (p in heads || cells[p]?.broken == false)
    fun head(level: Level, p: BlockPos) = if (ArenaRuntime.active(level)) heads[p] else null
    fun broken(level: Level) = if (ArenaRuntime.active(level)) bridges.filter { it.broken } else emptyList()

    fun mine(player: ServerPlayer, p: BlockPos): Boolean {
        val bridge = cells[p] ?: return false
        if (!ArenaRuntime.active(player.level()) || !Match.isFight() || !player.isAlive || player.isSpectator ||
            Match.member(player.uuid)?.team.isNullOrEmpty()) return false
        return damage(player.level(), bridge, 1)
    }

    fun blast(level: ServerLevel, center: Vec3, radius: Double, damage: Int) {
        if (!ArenaRuntime.active(level) || !Match.isFight()) return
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
        check(bridge in bridges && bridge.broken && ArenaRuntime.active(level))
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
