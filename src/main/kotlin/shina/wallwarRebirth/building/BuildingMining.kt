package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.BundlePacket
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.AttributeInstance
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.server.MiningLockAccess
import xyz.nucleoid.packettweaker.PacketContext
import java.util.UUID

object BuildingMining {
    fun progress(
        state: BlockState,
        player: Player,
        level: BlockGetter,
        pos: BlockPos,
        vanilla: () -> Float,
    ): Float {
        if (FarmlandWork.isProtected(level, pos)) return 0f
        val core = resolve(level, pos, state) ?: return 0f
        if (core.isAlly(player) || !player.mainHandItem.`is`(ItemTags.PICKAXES)) return 0f
        if (protectedFloor(core, pos) || FarmlandWork.isPart(core, pos)) return 0f
        val amount = vanilla()
        if (amount > 0f) noteMining(player, core)
        return amount
    }

    @JvmStatic
    fun hit(level: ServerLevel, player: ServerPlayer, pos: BlockPos, state: BlockState) {
        if (FarmlandWork.isProtected(level, pos)) return
        val core = resolve(level, pos, state) ?: return
        if (core.isAlly(player) || !player.mainHandItem.`is`(ItemTags.PICKAXES)) return
        if (protectedFloor(core, pos) || FarmlandWork.isPart(core, pos)) return
        core.damage(digDamage(player), pos, player.scoreboardName, player)
        level.playSound(null, pos, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.BLOCKS, 1f, 0.8f)
        player.forceAddEffect(MobEffectInstance(MobEffects.GLOWING, MatchRules.GLOW_TICKS, 0, false, false, true), player)
    }

    @JvmStatic
    fun holds(state: BlockState): Boolean =
        state.block is SiteCoreBlock || state.block is SiteStructureBlock

    @JvmStatic
    fun holds(level: Level, pos: BlockPos, state: BlockState): Boolean =
        holds(state) || FarmlandWork.isProtected(level, pos)

    @JvmStatic
    fun syncMiningView(player: ServerPlayer, pos: BlockPos, state: BlockState) {
        val shown = if (state.block is SiteStructureBlock) {
            (player.level().getBlockEntity(pos) as? SiteStructureBlockEntity)?.appearance ?: return
        } else {
            state
        }
        player.connection.send(ClientboundBlockUpdatePacket(pos, shown))
    }

    private val sendingLock = ThreadLocal.withInitial { false }

    @JvmStatic
    fun afterOutgoing(player: ServerPlayer, packet: Packet<*>) {
        if (sendingLock.get()) return
        val access = player.gameMode as? MiningLockAccess ?: return
        if (!access.miningLocked()) return
        val pos = access.miningPos() ?: return
        if (packet is BundlePacket<*>) {
            if (packet.subPackets().any { refreshesMining(player, pos, it) }) lockBreakSpeed(player)
            return
        }
        if (refreshesMining(player, pos, packet)) lockBreakSpeed(player)
    }

    @JvmStatic
    fun lockBreakSpeed(player: ServerPlayer) {
        val access = player.gameMode as? MiningLockAccess ?: return
        val pos = access.miningPos() ?: return
        val live = player.getAttribute(Attributes.BLOCK_BREAK_SPEED) ?: return
        val level = player.level()
        val forced = AttributeInstance(Attributes.BLOCK_BREAK_SPEED) { _ -> }
        forced.baseValue = live.baseValue * breakScale(player, level, pos, level.getBlockState(pos))
        for (modifier in live.modifiers) forced.addTransientModifier(modifier)
        sendingLock.set(true)
        try {
            player.connection.send(ClientboundUpdateAttributesPacket(player.id, listOf(forced)))
        } finally {
            sendingLock.set(false)
        }
    }

    @JvmStatic
    fun unlockBreakSpeed(player: ServerPlayer) {
        val live = player.getAttribute(Attributes.BLOCK_BREAK_SPEED) ?: return
        player.connection.send(ClientboundUpdateAttributesPacket(player.id, listOf(live)))
    }

    private fun refreshesMining(player: ServerPlayer, pos: BlockPos, packet: Packet<*>): Boolean = when (packet) {
        is ClientboundBlockUpdatePacket -> packet.pos == pos
        is ClientboundSectionBlocksUpdatePacket -> {
            var hit = false
            packet.runUpdates { blockPos, _ -> if (blockPos == pos) hit = true }
            hit
        }
        is ClientboundUpdateAttributesPacket -> packet.entityId == player.id &&
            packet.values.any { it.attribute().value() == Attributes.BLOCK_BREAK_SPEED.value() }
        is ClientboundUpdateMobEffectPacket -> packet.entityId == player.id
        is ClientboundRemoveMobEffectPacket -> packet.entityId == player.id
        is BundlePacket<*> -> packet.subPackets().any { refreshesMining(player, pos, it) }
        else -> false
    }

    private fun breakScale(player: ServerPlayer, level: Level, pos: BlockPos, state: BlockState): Double {
        if (FarmlandWork.isProtected(level, pos)) return 0.0
        val core = resolve(level, pos, state) ?: return 0.0
        if (core.isAlly(player) || !player.mainHandItem.`is`(ItemTags.PICKAXES)) return 0.0
        if (protectedFloor(core, pos) || FarmlandWork.isPart(core, pos)) return 0.0
        val hardness = state.getDestroySpeed(level, pos)
        if (hardness <= 0f) return 0.0
        val divisor = if (player.hasCorrectToolForDrops(state)) 30f else 100f
        val serverStep = player.getDestroySpeed(state) / divisor / hardness
        val clientStep = clientBreakState(player, level, pos, state).getDestroyProgress(player, level, pos)
        if (serverStep <= 0f || clientStep <= 1.0e-4f || !clientStep.isFinite()) return 0.0
        val scale = serverStep.toDouble() / clientStep.toDouble()
        return if (scale.isFinite() && scale >= 0.0) scale else 0.0
    }

    private fun clientBreakState(player: ServerPlayer, level: Level, pos: BlockPos, state: BlockState): BlockState {
        val block = state.block
        if (block is SiteStructureBlock) {
            return (level.getBlockEntity(pos) as? SiteStructureBlockEntity)?.appearance
                ?: Blocks.STONE.defaultBlockState()
        }
        if (block is SiteCoreBlock) {
            return block.getPolymerBlockState(state, PacketContext.create(player))
        }
        return state
    }

    private fun digDamage(player: ServerPlayer): Int {
        val member = Match.member(player.uuid) ?: return MatchRules.DIG_DAMAGE
        if (Classes.isWrecker(member.classLocked, member.classId)) return MatchRules.DIG_DAMAGE * 2
        if (ProfessionEffects.championArmed(player)) return MatchRules.CHAMPION_BUILDING_DAMAGE
        return MatchRules.DIG_DAMAGE
    }

    @JvmStatic
    fun resolve(level: BlockGetter, pos: BlockPos, state: BlockState): SiteCoreBlockEntity? {
        if (state.block is SiteCoreBlock) return level.getBlockEntity(pos) as? SiteCoreBlockEntity
        if (state.block is SiteStructureBlock) {
            val part = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: return null
            return level.getBlockEntity(part.corePos) as? SiteCoreBlockEntity
        }
        if (level is ServerLevel) {
            val farmland = FarmlandWork.owner(level, pos)
            if (farmland != null) return farmland
        }
        return null
    }

    private fun protectedFloor(core: SiteCoreBlockEntity, pos: BlockPos): Boolean {
        if (pos.y != core.blockPos.y - 1) return false
        val id = core.buildingId
        return id == Buildings.BASE.id || id == Buildings.BARRACKS.id || id == Buildings.PILLAGER.id
    }

    private data class MineAttempt(val team: String, val expiresAt: Long, val level: ServerLevel)

    private val miners = HashMap<UUID, MineAttempt>()

    private fun noteMining(player: Player, core: SiteCoreBlockEntity) {
        val world = core.level as? ServerLevel ?: return
        miners[player.uuid] = MineAttempt(core.team, world.gameTime + 10, world)
    }

    fun minersOf(level: ServerLevel, team: String): List<ServerPlayer> {
        if (team.isEmpty()) return emptyList()
        val now = level.gameTime
        miners.entries.removeIf { it.value.expiresAt < now }
        val found = ArrayList<ServerPlayer>()
        for ((id, attempt) in miners) {
            if (attempt.level !== level || attempt.team != team) continue
            val player = level.players().firstOrNull { it.uuid == id } ?: continue
            found.add(player)
        }
        return found
    }
}
