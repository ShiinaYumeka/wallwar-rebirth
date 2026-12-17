package shina.wallwarRebirth.match

import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import shina.wallwarRebirth.building.CannonCrew
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.clearTitle
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.util.showTitle
import shina.wallwarRebirth.world.ArenaReset
import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.ArenaMaps
import shina.wallwarRebirth.world.MatchWorld

object MatchFlow {
    internal fun showWatchRemaining(current: MinecraftServer, left: Int) {
        val seconds = (left + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND
        if (seconds == Match.watchSecond) return
        Match.watchSecond = seconds
        val text = Component.literal("剩余 $seconds 秒")
        for (player in MatchRoster.outsideTutorial(current)) {
            val onTeam = Match.members[player.uuid]?.team?.isNotEmpty() == true
            if (!onTeam && player.level().dimension() != MatchRules.DIMENSION) continue
            player.showActionBar(text)
        }
    }

    internal fun showTerrainTitle(current: MinecraftServer) {
        val text = Component.literal("正在加载地形")
        for ((player, _) in MatchRoster.onlineTeam(current, WallwarTeams.RED) + MatchRoster.onlineTeam(current, WallwarTeams.BLUE)) {
            player.showTitle(text, fadeIn = 0, stay = 1200, fadeOut = 10)
        }
    }

    internal fun clearTerrainTitle(current: MinecraftServer) {
        for ((player, _) in MatchRoster.onlineTeam(current, WallwarTeams.RED) + MatchRoster.onlineTeam(current, WallwarTeams.BLUE)) {
            player.clearTitle()
        }
    }

    internal fun allPlayersReady(current: MinecraftServer): Boolean {
        val red = MatchRoster.onlineTeam(current, WallwarTeams.RED)
        val blue = MatchRoster.onlineTeam(current, WallwarTeams.BLUE)
        if (red.isEmpty() && blue.isEmpty()) return false
        if (!Match.testMode && (red.isEmpty() || blue.isEmpty())) return false
        return (red + blue).all { it.second.ready && it.second.classLocked }
    }

    internal fun tryBeginWatch(current: MinecraftServer) {
        if (Match.phase != Match.Phase.LOBBY || Match.generating || Match.watchBuildTick >= 0) return
        if (!allPlayersReady(current)) {
            cancelReadyCountdown(current)
            return
        }
        if (Match.readyCountdownEndsAt >= 0) return
        Match.readyCountdownEndsAt = current.tickCount + MatchRules.READY_COUNTDOWN_TICKS
        Match.readyCountdownSecond = -1
        showReadyCountdown(current, MatchRules.READY_COUNTDOWN_TICKS)
    }

    internal fun tickReadyCountdown(current: MinecraftServer) {
        if (Match.readyCountdownEndsAt < 0) return
        if (Match.phase != Match.Phase.LOBBY || Match.generating || Match.watchBuildTick >= 0 || !allPlayersReady(current)) {
            cancelReadyCountdown(current)
            return
        }
        val left = Match.readyCountdownEndsAt - current.tickCount
        if (left <= 0) {
            Match.readyCountdownEndsAt = -1
            Match.readyCountdownSecond = -1
            Match.watchBuildTick = current.tickCount + 1
            showTerrainTitle(current)
            return
        }
        showReadyCountdown(current, left)
    }

    internal fun cancelReadyCountdown(current: MinecraftServer) {
        if (Match.readyCountdownEndsAt < 0 && Match.readyCountdownSecond < 0) return
        Match.readyCountdownEndsAt = -1
        Match.readyCountdownSecond = -1
        for (player in MatchRoster.outsideTutorial(current)) player.clearTitle()
    }

    private fun showReadyCountdown(current: MinecraftServer, left: Int) {
        val seconds = (left + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND
        if (seconds == Match.readyCountdownSecond) return
        Match.readyCountdownSecond = seconds
        val text = Component.literal("游戏将在 $seconds 秒后开始")
        for (player in MatchRoster.outsideTutorial(current)) {
            player.showTitle(text, fadeIn = 0, stay = 25, fadeOut = 5)
        }
    }

    internal fun buildWatch(current: MinecraftServer) {
        if (Match.phase != Match.Phase.LOBBY || Match.generating) return
        if (!allPlayersReady(current)) {
            clearTerrainTitle(current)
            return
        }
        Match.generating = true
        CannonCrew.settle(current, false)
        val arena = current.getLevel(MatchRules.DIMENSION)
        if (arena != null) {
            val overworld = current.overworld()
            for (player in current.playerList.players.toList()) {
                if (player.level().dimension() != MatchRules.DIMENSION) continue
                val spawn = overworld.respawnData.pos()
                MatchRoster.teleport(player, overworld, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, player.yRot)
            }
            MatchWorld.release(current)
            if (!ArenaReset.wipe(arena)) {
                abortReady(current, "地图重置失败")
                return
            }
        }
        Match.activeMapId = ArenaMaps.draw().id
        MatchPersistence.save(current)
        if (!MatchWorld.prime(current)) {
            abortReady(current, "地图初始化失败")
            return
        }
        Match.loadDeadline = current.tickCount + 30 * MatchRules.TICKS_PER_SECOND
    }

    internal fun finishWatch(current: MinecraftServer) {
        if (Match.phase != Match.Phase.LOBBY) {
            abortReady(current, "地图初始化失败")
            return
        }
        if (!MatchWorld.loaded(current)) {
            if (Match.loadDeadline in 0..current.tickCount) abortReady(current, "地图初始化失败")
            return
        }
        val built = MatchWorld.build(current)
        if (built == null) {
            abortReady(current, "地图初始化失败")
            return
        }
        Match.generating = false
        Match.loadDeadline = -1
        Match.redBase = built.redBase
        Match.blueBase = built.blueBase
        Match.redSpawn = built.redSpawn
        Match.blueSpawn = built.blueSpawn
        Match.worldReady = true
        Match.advancePhase(Match.Phase.LOBBY, Match.Phase.WATCH)
        Match.watchEndsAt = current.tickCount + MatchRules.WATCH_TICKS
        Match.watchSecond = -1
        for (member in Match.members.values) member.started = false
        clearTerrainTitle(current)
        for (player in MatchRoster.onlineMembers(current)) {
            val member = Match.members[player.uuid] ?: continue
            if (member.team == WallwarTeams.RED || member.team == WallwarTeams.BLUE) {
                MatchRoster.teleportThenSpectate(player, member.team)
                player.closeContainer()
            }
        }
        admitWaitingSpectators(current)
        val map = ArenaMaps.active()
        for (player in MatchRoster.outsideTutorial(current)) {
            if (player.level().dimension() == MatchRules.DIMENSION || Match.members[player.uuid]?.team?.isNotEmpty() == true) {
                player.showTitle(Component.literal(map.name), Component.literal(map.subtitle), stay = 70)
            }
        }
        showWatchRemaining(current, MatchRules.WATCH_TICKS)
        MatchRoster.broadcast(current, "地图已准备好 · ${map.name}")
        MatchWorld.release(current)
        MatchPersistence.save(current)
    }

    internal fun abortReady(current: MinecraftServer, message: String) {
        Match.generating = false
        Match.loadDeadline = -1
        ArenaBridges.clear()
        MatchWorld.release(current)
        Match.watchEndsAt = 0
        Match.watchSecond = -1
        Match.readyCountdownEndsAt = -1
        Match.readyCountdownSecond = -1
        for (member in Match.members.values) member.ready = false
        clearTerrainTitle(current)
        MatchRoster.broadcast(current, message)
        MatchPersistence.save(current)
        for (player in MatchRoster.onlineMembers(current)) MatchGui.open(player)
    }

    internal fun admitWaitingSpectators(current: MinecraftServer) {
        if (!Match.worldReady) return
        for (player in current.playerList.players) {
            val member = Match.members[player.uuid] ?: continue
            if (!member.spectating) continue
            if (member.team == WallwarTeams.RED || member.team == WallwarTeams.BLUE) continue
            if (Match.isArena(player.level())) continue
            MatchRoster.teleportSpectator(player)
            MatchMenu.give(player)
            player.closeContainer()
        }
    }

    internal fun beginFight(current: MinecraftServer) {
        if (Match.phase != Match.Phase.WATCH) return
        Match.watchEndsAt = 0
        Match.watchSecond = -1
        Match.advancePhase(Match.Phase.WATCH, Match.Phase.FIGHT)
        shina.wallwarRebirth.profession.Observer.clear()
        Match.startingResources.stockWarehouses()
        val teams = listOf(WallwarTeams.RED, WallwarTeams.BLUE).associateWith { MatchRoster.onlineTeam(current, it) }
        for ((player, member) in teams.values.flatten()) {
            member.classLocked = true
            member.respawnAt = 0
            MatchRoster.resetVitals(player)
            player.clearTitle()
            MatchRoster.enterFight(player, member)
        }
        admitWaitingSpectators(current)
        MatchRoster.broadcast(current, "战斗开始")
        for ((team, roster) in teams) {
            if (roster.isEmpty()) continue
            val professions = roster.joinToString("、") { (player, member) -> "${player.name.string}（${Classes.name(member.classId)}）" }
            MatchRoster.broadcast(current, "$team 职业 · $professions")
        }
        MatchPersistence.save(current)
    }
}
