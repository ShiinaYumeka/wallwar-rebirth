package shina.wallwarRebirth.match
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.CommandPosts
import shina.wallwarRebirth.profession.SkillInventory

import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.storage.LevelData
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.server.ChunkTracking
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.clearTitle
import shina.wallwarRebirth.util.showTitle
import shina.wallwarRebirth.world.MatchWorld

object MatchRoster {
    internal fun offerMenu(player: ServerPlayer) {
        MatchMenu.give(player)
    }

    internal fun tickRespawns(current: MinecraftServer) {
        var changed = false
        for (player in current.playerList.players) {
            val member = Match.members[player.uuid] ?: continue
            if (member.respawnAt <= 0) continue
            val fighting = Match.phase == Match.Phase.FIGHT && (member.team == WallwarTeams.RED || member.team == WallwarTeams.BLUE)
            if (!fighting) {
                member.respawnAt = 0
                changed = true
                continue
            }
            if (member.respawnAt > current.tickCount + MatchRules.RESPAWN_TICKS) {
                member.respawnAt = current.tickCount + MatchRules.RESPAWN_TICKS
            }
            val left = member.respawnAt - current.tickCount
            if (left > 0) {
                if (left % MatchRules.TICKS_PER_SECOND == 0) {
                    showRespawnTitle(player, left / MatchRules.TICKS_PER_SECOND)
                }
                continue
            }
            member.respawnAt = 0
            player.clearTitle()
            player.health = player.maxHealth
            player.removeAllEffects()
            player.clearFire()
            enterFight(player, member)
            changed = true
        }
        if (changed) MatchPersistence.save(current)
    }

    internal fun startRespawnWait(player: ServerPlayer, member: Match.Member) {
        player.removeAllEffects()
        player.clearFire()
        val ticks = if (member.championFastRespawn) MatchRules.RESPAWN_TICKS / 2 else MatchRules.RESPAWN_TICKS
        member.championFastRespawn = false
        member.respawnAt = player.level().server.tickCount + ticks
        teleportThenSpectate(player, member.team)
        MatchMenu.give(player)
        showRespawnTitle(player, ticks / MatchRules.TICKS_PER_SECOND)
    }

    internal fun showRespawnTitle(player: ServerPlayer, seconds: Int) {
        player.showTitle(Component.literal("复活倒计时 $seconds"), fadeIn = 0, stay = 25, fadeOut = 0)
    }

    internal fun applyBodyReset(player: ServerPlayer, member: Match.Member): Boolean {
        if (!member.pendingReset) return false
        member.pendingReset = false
        resetVitals(player)
        clearBelongings(player)
        SkillInventory.strip(player)
        MatchMenu.give(player)
        return true
    }

    internal fun clearBelongings(player: ServerPlayer) {
        BoundItems.forget(player)
        player.inventory.clearContent()
        player.containerMenu.carried = ItemStack.EMPTY
        for (slot in EquipmentSlot.entries) player.setItemSlot(slot, ItemStack.EMPTY)
    }

    internal fun enterFight(player: ServerPlayer, member: Match.Member) {
        player.setGameMode(GameType.SURVIVAL)
        teleportSpawn(player, member.team, rememberRespawn = true)
        if (!member.kitGiven) {
            giveKit(player)
            if (Classes.isCommander(member.classLocked, member.classId)) {
                val stack = CommandPosts.item()
                if (!player.inventory.add(stack)) player.drop(stack, false)
            }
            member.kitGiven = true
        }
        MatchMenu.give(player)
        SkillInventory.offer(player)
        CommandInventory.offer(player)
    }

    internal fun resetVitals(player: ServerPlayer) {
        player.health = player.maxHealth
        val food = player.foodData
        food.foodLevel = 20
        food.setSaturation(5f)
    }

    internal fun giveKit(player: ServerPlayer) {
        clearBelongings(player)
        player.setItemSlot(EquipmentSlot.HEAD, ItemStack(Items.COPPER_HELMET))
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack(Items.COPPER_CHESTPLATE))
        player.setItemSlot(EquipmentSlot.LEGS, ItemStack(Items.COPPER_LEGGINGS))
        player.setItemSlot(EquipmentSlot.FEET, ItemStack(Items.COPPER_BOOTS))
        for (item in listOf(
            Items.COPPER_AXE,
            Items.COPPER_PICKAXE,
            Items.COPPER_SHOVEL,
            Items.COPPER_HOE,
        )) {
            val stack = ItemStack(item)
            if (!player.inventory.add(stack)) player.drop(stack, false)
        }
        MatchMenu.give(player)
    }

    private fun rememberSpawn(player: ServerPlayer, spawn: Match.Spawn) {
        val pos = BlockPos.containing(spawn.x, spawn.y, spawn.z)
        player.setRespawnPosition(
            ServerPlayer.RespawnConfig(LevelData.RespawnData.of(MatchRules.DIMENSION, pos, spawn.yaw, 0f), true),
            false,
        )
    }

    internal fun teleportSpawn(player: ServerPlayer, team: String, rememberRespawn: Boolean = false) {
        val arena = player.level().server.getLevel(MatchRules.DIMENSION) ?: return
        val spawn = resolveSpawn(arena, team) ?: return
        if (rememberRespawn) rememberSpawn(player, spawn)
        teleport(player, arena, spawn.x, spawn.y, spawn.z, spawn.yaw)
    }

    internal fun resolveSpawn(arena: ServerLevel, team: String): Match.Spawn? {
        val stored = Match.spawnOf(team) ?: return null
        if (Match.worldReady) {
            val own = if (team == WallwarTeams.RED) Match.redBase else Match.blueBase
            val opponent = if (team == WallwarTeams.RED) Match.blueBase else Match.redBase
            MatchWorld.spawnInBase(arena, team, own, opponent)?.let { return it }
        }
        return MatchWorld.safeFallbackSpawn(arena, stored)
    }

    internal fun teleportThenSpectate(player: ServerPlayer, team: String) {
        teleportSpawn(player, team)
        player.setGameMode(GameType.SPECTATOR)
        followChunks(player)
    }

    internal fun teleportThenSpectate(
        player: ServerPlayer,
        level: ServerLevel,
        x: Double,
        y: Double,
        z: Double,
        yaw: Float,
    ) {
        teleport(player, level, x, y, z, yaw)
        player.setGameMode(GameType.SPECTATOR)
        followChunks(player)
    }

    internal fun teleportSpectator(player: ServerPlayer) {
        val current = player.level().server
        val arena = current.getLevel(MatchRules.DIMENSION) ?: return
        if (!Match.worldReady) return
        val x = (Match.redSpawn.x + Match.blueSpawn.x) / 2.0
        val y = (Match.redSpawn.y + Match.blueSpawn.y) / 2.0
        val z = (Match.redSpawn.z + Match.blueSpawn.z) / 2.0
        teleportThenSpectate(player, arena, x, y, z, player.yRot)
    }

    internal fun teleport(player: ServerPlayer, level: ServerLevel, x: Double, y: Double, z: Double, yaw: Float): Boolean {
        if (!player.teleportTo(level, x, y, z, setOf(), yaw, 0f, false)) return false
        followChunks(player)
        val id = player.uuid
        level.server.execute {
            val live = level.server.playerList.getPlayer(id) ?: return@execute
            followChunks(live)
        }
        return true
    }

    internal fun followChunks(player: ServerPlayer) {
        val tracking = player.level().chunkSource.chunkMap as? ChunkTracking ?: return
        tracking.`wallwar$follow`(player)
    }

    internal fun sendToLobby(player: ServerPlayer): Boolean {
        val current = player.level().server
        val overworld = current.overworld()
        val spawn = overworld.respawnData.pos()
        if (!teleport(player, overworld, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, player.yRot)) return false
        player.setGameMode(GameType.ADVENTURE)
        val abilities = player.abilities
        abilities.mayfly = false
        abilities.flying = false
        abilities.invulnerable = false
        player.onUpdateAbilities()
        followChunks(player)
        rememberLobbySpawn(player)
        player.closeContainer()
        player.clearTitle()
        player.clearFire()
        player.removeAllEffects()
        return true
    }

    internal fun rememberLobbySpawn(player: ServerPlayer) {
        val overworld = player.level().server.overworld()
        player.setRespawnPosition(ServerPlayer.RespawnConfig(overworld.respawnData, false), false)
    }

    internal fun clearArenaRespawn(player: ServerPlayer) {
        val config = player.respawnConfig ?: return
        val dim = config.respawnData.dimension()
        if (dim != MatchRules.DIMENSION && dim != MatchRules.TUTORIAL_DIMENSION) return
        rememberLobbySpawn(player)
    }

    internal fun clearScoreboardTeams(current: MinecraftServer) {
        WallwarTeams.ensure(current)
        val board = current.scoreboard
        for (name in listOf(WallwarTeams.RED, WallwarTeams.BLUE)) {
            val team = board.getPlayerTeam(name) ?: continue
            for (entry in team.players.toList()) board.removePlayerFromTeam(entry)
        }
    }

    internal fun notifyTeam(current: MinecraftServer, team: String, text: String) {
        for ((player, _) in onlineTeam(current, team)) {
            player.sendSystemMessage(Component.literal(text))
        }
    }

    internal fun outsideTutorial(current: MinecraftServer): List<ServerPlayer> =
        current.playerList.players.filter { it.level().dimension() != MatchRules.TUTORIAL_DIMENSION }

    internal fun onlineMembers(current: MinecraftServer): List<ServerPlayer> =
        outsideTutorial(current).filter { Match.members.containsKey(it.uuid) }

    internal fun onlineTeam(current: MinecraftServer, team: String): List<Pair<ServerPlayer, Match.Member>> =
        outsideTutorial(current).mapNotNull { player ->
            val member = Match.members[player.uuid] ?: return@mapNotNull null
            if (member.team != team) return@mapNotNull null
            player to member
        }

    internal fun broadcast(current: MinecraftServer, text: String) {
        val message = Component.literal(text)
        current.sendSystemMessage(message)
        outsideTutorial(current).forEach { it.sendSystemMessage(message) }
    }
}
