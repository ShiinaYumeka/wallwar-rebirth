package shina.wallwarRebirth.building

import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.ArenaRuntime
import shina.wallwarRebirth.world.ArenaBarriers
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.BundlePacket
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeInstance
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.server.MiningLockAccess
import java.util.UUID

object BuildingMining {
    fun progress(
        state: BlockState,
        player: Player,
        level: BlockGetter,
        pos: BlockPos,
        vanilla: () -> Float,
    ): Float {
        if (SiteCoreBlock.protectedShape(state) != null || FarmlandWork.isProtected(level, pos)) return 0f
        val core = resolve(level, pos, state) ?: return 0f
        if (core.isAlly(player) || !player.mainHandItem.`is`(ItemTags.PICKAXES)) return 0f
        if (protectedLayer(core, pos) || FarmlandWork.isPart(core, pos)) return 0f
        val amount = vanilla()
        if (amount > 0f) noteMining(player, core)
        return amount
    }

    @JvmStatic
    fun hit(level: ServerLevel, player: ServerPlayer, pos: BlockPos, state: BlockState) {
        if (ArenaRuntime.protectedBlock(level, pos)) {
            if (ArenaBarriers.mine(player, pos) || ArenaBridges.mine(player, pos)) {
                level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(state))
                feedback(level, player, pos)
            }
            return
        }
        if (SiteCoreBlock.protectedShape(state) != null || FarmlandWork.isProtected(level, pos)) return
        val core = resolve(level, pos, state) ?: return
        if (core.isAlly(player) || !player.mainHandItem.`is`(ItemTags.PICKAXES)) return
        if (protectedLayer(core, pos) || FarmlandWork.isPart(core, pos)) return
        core.damage(digDamage(player), pos, player.scoreboardName, player)
        feedback(level, player, pos)
    }

    @JvmStatic
    fun step(player: ServerPlayer, pos: BlockPos, state: BlockState): Float {
        val level = player.level()
        if (!holds(state) && FarmlandWork.isProtected(level, pos)) return 0f
        if (!ArenaRuntime.protectedBlock(level, pos)) return state.getDestroyProgress(player, level, pos)
        if (ArenaRuntime.permanent(level, pos) || ArenaBridges.head(level, pos) != null) return 0f
        return net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState().getDestroyProgress(player, level, pos)
    }

    private fun feedback(level: ServerLevel, player: ServerPlayer, pos: BlockPos) {
        level.playSound(null, pos, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.BLOCKS, 1f, 0.8f)
        player.forceAddEffect(MobEffectInstance(MobEffects.GLOWING, MatchRules.GLOW_TICKS, 0, false, false, true), player)
    }

    @JvmStatic
    fun holds(state: BlockState): Boolean =
        state.block is SiteCoreBlock || state.block is SiteStructureBlock

    @JvmStatic
    fun holds(level: Level, pos: BlockPos, state: BlockState): Boolean =
        holds(state) || ArenaRuntime.protectedBlock(level, pos) || FarmlandWork.isProtected(level, pos)

    @JvmStatic
    fun syncMiningView(player: ServerPlayer, pos: BlockPos, state: BlockState) {
        val shown = if (state.block is SiteStructureBlock) {
            (player.level().getBlockEntity(pos) as? SiteStructureBlockEntity)?.appearance ?: return
        } else {
            state
        }
        player.connection.send(ClientboundBlockUpdatePacket(pos, shown))
    }

    @JvmStatic
    fun syncRejectedUse(player: ServerPlayer) {
        val flags = LivingEntity.DATA_LIVING_ENTITY_FLAGS
        val data = SynchedEntityData.DataValue.create(flags, player.entityData.get(flags))
        player.connection.send(ClientboundSetEntityDataPacket(player.id, listOf(data)))
        player.containerMenu.sendAllDataToRemote()
    }

    private val sendingLock = ThreadLocal.withInitial { false }

    @JvmStatic
    fun afterOutgoing(player: ServerPlayer, packet: Packet<*>) {
        if (sendingLock.get()) return
        val access = player.gameMode as? MiningLockAccess ?: return
        if (!access.miningLocked()) return
        if (refreshesMining(player, packet)) lockBreakSpeed(player)
    }

    @JvmStatic
    fun lockBreakSpeed(player: ServerPlayer) {
        val forced = AttributeInstance(Attributes.BLOCK_BREAK_SPEED) { _ -> }
        // Only the client sees zero speed. The server still uses the actual tool and effects.
        forced.baseValue = 0.0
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

    private fun refreshesMining(player: ServerPlayer, packet: Packet<*>): Boolean = when (packet) {
        is ClientboundUpdateAttributesPacket -> packet.entityId == player.id &&
            packet.values.any { it.attribute().value() == Attributes.BLOCK_BREAK_SPEED.value() }
        is BundlePacket<*> -> packet.subPackets().any { refreshesMining(player, it) }
        else -> false
    }

    private fun digDamage(player: ServerPlayer): Int {
        if (Classes.isWreckerStealthActive(player)) return MatchRules.DIG_DAMAGE * 2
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

    // Template offsets are relative to the core, including multi-layer foundations.
    // Keep the accessible walls and supporting columns attackable below the eaves.
    internal fun protectedLayer(core: SiteCoreBlockEntity, pos: BlockPos): Boolean {
        val dy = pos.y - core.blockPos.y
        if (dy <= 0) return dy < 0
        val roof = when (core.buildingId) {
            Buildings.BARRACKS.id, Buildings.BREWING_SHED.id, Buildings.LIBRARY.id,
            Buildings.ENCHANTING_TABLE.id, Buildings.RELAY.id, Buildings.CRYSTAL_FURNACE.id -> 3
            Buildings.PILLAGER.id, Buildings.TESLA.id, Buildings.QUAKE.id -> 4
            Buildings.HIVE.id, Buildings.GRANARY.id, Buildings.WALL.id, Buildings.TELEPORT_SPIRE.id,
            Buildings.GUIDED_CANNON.id -> 2
            else -> 1
        }
        return dy >= roof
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
