package shina.wallwarRebirth.match

import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import org.slf4j.LoggerFactory
import shina.wallwarRebirth.building.CannonCrew
import shina.wallwarRebirth.building.BuildingDeployment
import shina.wallwarRebirth.building.MineralReactorCapture
import shina.wallwarRebirth.building.QuakeWeapon
import shina.wallwarRebirth.building.SuperWeaponAim
import shina.wallwarRebirth.building.SuperWeaponSidebar
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.world.ArenaReset
import shina.wallwarRebirth.world.MatchWorld
import java.util.UUID

internal object MatchReset {
    private val logger = LoggerFactory.getLogger(MatchReset::class.java)

    fun run(current: MinecraftServer): Boolean {
        Match.beginReset()
        // Persist SETTLE before touching the arena so a failed reset can be retried after restart.
        if (!save(current)) return false
        Match.clearResetRequests()
        val members = Match.members
        val arenaPlayers = clear(current, members) ?: return false
        Match.restorePhase(Match.Phase.LOBBY, pendingReset = false)
        if (!save(current)) {
            Match.restorePhase(Match.Phase.SETTLE, pendingReset = true)
            return false
        }
        for (player in arenaPlayers) {
            player.sendSystemMessage(Component.literal("对局已重置"))
            MatchRoster.offerMenu(player)
            if (members.containsKey(player.uuid)) MatchGui.open(player)
        }
        return true
    }

    private fun save(current: MinecraftServer): Boolean {
        return try {
            MatchPersistence.save(current)
            true
        } catch (error: Exception) {
            logger.error("写入对局重置状态失败", error)
            MatchRoster.broadcast(current, "保存重置状态失败，请管理员重试并查看服务器日志")
            false
        }
    }

    private fun clear(current: MinecraftServer, members: Map<UUID, Match.Member>): List<ServerPlayer>? {
        return try {
            val arena = checkNotNull(current.getLevel(MatchRules.DIMENSION)) { "找不到竞技场维度" }
            MatchSurrender.clear()
            CannonCrew.settle(current, false)
            SuperWeaponAim.settle(current)
            QuakeWeapon.clearAll()
            SuperWeaponSidebar.clear(current)
            BuildingDeployment.clear(arena)
            MineralReactorCapture.clear(arena)
            BoundItems.forgetAll()
            val evacuated = evacuate(current, arena, members)
            if (arena.players().isNotEmpty()) {
                logger.warn("竞技场疏散尚未完成，仍有 {} 名玩家", arena.players().size)
                MatchRoster.broadcast(current, "仍有玩家留在竞技场，暂未清空地图")
                return null
            }
            MatchRoster.clearScoreboardTeams(current)
            MatchWorld.release(current)
            if (!ArenaReset.wipe(arena)) {
                MatchRoster.broadcast(current, "重置地形失败，请管理员重试并查看服务器日志")
                return null
            }
            resetMembers(current, members)
            TeamWarehouses.clear()
            evacuated
        } catch (error: Exception) {
            logger.error("清理对局状态失败", error)
            MatchRoster.broadcast(current, "重置对局失败，请管理员重试并查看服务器日志")
            null
        }
    }

    private fun evacuate(current: MinecraftServer, arena: ServerLevel, members: Map<UUID, Match.Member>): List<ServerPlayer> {
        val occupants = (arena.players().toList() + current.playerList.players.filter { Match.isArena(it.level()) }).distinct()
        val evacuated = ArrayList<ServerPlayer>()
        for (player in occupants) {
            if (!Match.isArena(player.level()) || player.isRemoved) continue
            val live = current.playerList.getPlayer(player.uuid)
            if (live != null && live !== player) {
                if (player.level() === arena) arena.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED)
                continue
            }
            if (!MatchRoster.sendToLobby(player)) continue
            val member = members[player.uuid]
            if (member != null) {
                member.pendingReset = true
                MatchRoster.applyBodyReset(player, member)
            }
            evacuated.add(player)
        }
        // A removed player body cannot teleport and should no longer count as an arena occupant.
        arena.players().removeIf { it.isRemoved || it.level() !== arena }
        return evacuated
    }

    private fun resetMembers(current: MinecraftServer, members: Map<UUID, Match.Member>) {
        for (member in members.values) {
            val hadMatchBody = member.kitGiven || member.spectating || member.pendingReset
            member.team = ""
            member.classLocked = true
            member.skillReadyAt = 0
            member.swordPassiveReadyAt = 0
            member.carpenterPassiveReadyAt = 0
            member.ready = false
            member.spectating = false
            member.started = false
            member.kitGiven = false
            member.respawnAt = 0
            member.championFastRespawn = false
            member.edgarZombies.clear()
            member.pendingReset = hadMatchBody && current.playerList.getPlayer(member.id) == null
            member.heldItems = emptyList()
            member.heldLevel = 0
            member.heldProgress = 0f
        }
    }
}
