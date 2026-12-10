package shina.wallwarRebirth.match

import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import org.slf4j.LoggerFactory
import shina.wallwarRebirth.building.CannonCrew
import shina.wallwarRebirth.building.BuildingDeployment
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

    fun save(current: MinecraftServer): Boolean {
        return try {
            MatchPersistence.save(current)
            true
        } catch (error: Exception) {
            logger.error("写入对局重置状态失败", error)
            MatchRoster.broadcast(current, "保存重置状态失败，请管理员重试并查看服务器日志")
            false
        }
    }

    fun clear(current: MinecraftServer, members: Map<UUID, Match.Member>, arenaPlayers: List<ServerPlayer>): Boolean {
        return try {
            val arena = checkNotNull(current.getLevel(MatchRules.DIMENSION)) { "找不到竞技场维度" }
            MatchSurrender.clear()
            CannonCrew.settle(current, false)
            SuperWeaponAim.settle(current)
            QuakeWeapon.clearAll()
            SuperWeaponSidebar.clear(current)
            BuildingDeployment.clear()
            BoundItems.forgetAll()
            for (player in arenaPlayers) {
                val member = members[player.uuid]
                if (member != null) {
                    member.pendingReset = true
                    MatchRoster.applyBodyReset(player, member)
                }
                MatchRoster.sendToLobby(player)
            }
            MatchRoster.clearScoreboardTeams(current)
            MatchWorld.release(current)
            if (!ArenaReset.wipe(arena)) {
                MatchRoster.broadcast(current, "重置地形失败，请管理员重试并查看服务器日志")
                return false
            }
            resetMembers(current, members)
            TeamWarehouses.clear()
            true
        } catch (error: Exception) {
            logger.error("清理对局状态失败", error)
            MatchRoster.broadcast(current, "重置对局失败，请管理员重试并查看服务器日志")
            false
        }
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
