package shina.wallwarRebirth.match

import net.minecraft.commands.Commands
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.gamerules.GameRules
import shina.wallwarRebirth.building.SummonedSupportAuras
import shina.wallwarRebirth.contract.MatchPort
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.SkillCooldownDisplay
import shina.wallwarRebirth.profession.SkillInventory
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.clearTitle
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.util.showTitle
import shina.wallwarRebirth.world.MatchWorld
import shina.wallwarRebirth.world.ArenaMaps
import shina.wallwarRebirth.world.ArenaRuntime
import java.util.*

object Match : MatchPort {
    enum class Phase {
        LOBBY,
        WATCH,
        FIGHT,
        SETTLE,
    }

    data class Spawn(val x: Double, val y: Double, val z: Double, val yaw: Float)

    class Member(val id: UUID) {
        var team: String = ""
        var classId: String = Classes.MINER
        var classLocked: Boolean = true
        var skillReadyAt: Long = 0
        var wreckerStealthUntil: Long = 0
        var swordPassiveReadyAt: Long = 0
        var carpenterPassiveReadyAt: Long = 0
        var ready: Boolean = false
        var spectating: Boolean = false
        var started: Boolean = false
        var kitGiven: Boolean = false
        var respawnAt: Int = 0
        var championFastRespawn: Boolean = false
        val edgarZombies: MutableSet<UUID> = HashSet()
        var pendingReset: Boolean = false
        var heldItems: List<ItemStack> = emptyList()
        var heldLevel: Int = 0
        var heldProgress: Float = 0f
    }

    var phase: Phase = Phase.LOBBY
        private set
    internal var resetPending: Boolean = false
        private set
    var worldReady: Boolean = false
    var testMode: Boolean = false
    var mapSize: Int = MatchRules.MAP_SIZE
    internal var startingResources = StartingResources()

    internal fun canConfigureLobby(): Boolean =
        phase == Phase.LOBBY && !generating && watchBuildTick < 0

    internal fun configureStartingResources(player: ServerPlayer, resources: StartingResources) {
        if (!canConfigureLobby() || !shina.wallwarRebirth.match.lobby.LobbyTerminal.isLobby(player)) return
        val updated = resources.withinCapacity()
        if (startingResources == updated) return
        startingResources = updated
        MatchPersistence.save(player.level().server)
    }

    var selectedMapId = ArenaMaps.RANDOM_ID
        internal set
    var activeMapId = ArenaMaps.PLAINS_ID
        internal set
    var redBase: BlockPos = BlockPos.ZERO
    var blueBase: BlockPos = BlockPos.ZERO
    var redSpawn: Spawn = Spawn(0.5, 80.0, 0.5, 0f)
    var blueSpawn: Spawn = Spawn(0.5, 80.0, 0.5, 0f)
    internal val members = HashMap<UUID, Member>()
    internal var generating = false
    internal var loadDeadline: Int = -1
    internal var watchBuildTick: Int = -1
    internal var readyCountdownEndsAt: Int = -1
    internal var readyCountdownSecond: Int = -1
    internal var watchEndsAt: Int = 0
    internal var watchSecond: Int = -1
    internal var settleResetAt: Int = -1
    private val settleAgreed = HashSet<UUID>()
    private val pendingLobby = LinkedHashSet<UUID>()
    internal var server: MinecraftServer? = null

    internal fun restorePhase(savedPhase: Phase, pendingReset: Boolean) {
        resetPending = pendingReset
        phase = if (pendingReset) Phase.SETTLE else savedPhase
    }

    internal fun advancePhase(from: Phase, to: Phase) {
        check(!resetPending && phase == from)
        phase = to
    }

    fun attach(current: MinecraftServer) {
        server = current
        ArenaRuntime.clear()
        clearCountdowns()
        clearResetRequests()
        MatchSurrender.clear()
        MatchPersistence.load(current)
        MatchWorld.release(current)
    }

    fun stop(current: MinecraftServer) {
        shina.wallwarRebirth.building.BuildingDeployment.clear()
        shina.wallwarRebirth.tutorial.TutorialManager.stop(current)
        MatchWorld.release(current)
        try {
            MatchPersistence.save(current)
        } finally {
            ArenaRuntime.clear()
            server = null
        }
    }

    fun tick(current: MinecraftServer) {
        server = current
        flushLobbyReturns(current)
        for (level in current.allLevels) {
            val rules = level.gameRules
            if (rules.get(GameRules.IMMEDIATE_RESPAWN)) continue
            rules.set(GameRules.IMMEDIATE_RESPAWN, true, current)
        }
        val arena = current.getLevel(MatchRules.DIMENSION)
        if (arena != null) {
            if (worldReady && phase != Phase.SETTLE) {
                ArenaRuntime.tick(arena)
                if (ArenaRuntime.saveDue(arena)) MatchPersistence.save(current)
            }
            if (arena.dayTime != MatchRules.DAY_TIME) arena.dayTime = MatchRules.DAY_TIME
            arena.setWeatherParameters(6000, 0, false, false)
        }
        if (phase == Phase.LOBBY) {
            MatchFlow.tryBeginWatch(current)
            MatchFlow.tickReadyCountdown(current)
        }
        if (watchBuildTick == current.tickCount) {
            watchBuildTick = -1
            MatchFlow.buildWatch(current)
        }
        if (generating) MatchFlow.finishWatch(current)
        if (phase == Phase.WATCH) {
            if (watchEndsAt == 0) watchEndsAt = current.tickCount + MatchRules.WATCH_TICKS
            val left = watchEndsAt - current.tickCount
            if (left <= 0) {
                MatchFlow.beginFight(current)
            } else {
                MatchFlow.showWatchRemaining(current, left)
            }
        }
        MatchRoster.tickRespawns(current)
        MatchMenu.tick(current)
        CommandInventory.tick(current)
        PlunderBannerInventory.tick(current)
        SummonedSupportAuras.tick()
        shina.wallwarRebirth.building.SuperWeaponAim.tick(current)
        shina.wallwarRebirth.building.SuperWeaponSidebar.tick(current)
        if (phase == Phase.SETTLE) tickSettleReset(current)
        if (phase == Phase.FIGHT) {
            SkillInventory.tick(current)
        }
        SkillCooldownDisplay.tick(current)
    }

    override fun isFrozen(level: Level): Boolean =
        level.dimension() == MatchRules.DIMENSION && phase != Phase.FIGHT

    fun frozen(level: Level): Boolean = isFrozen(level)

    override fun isFight(): Boolean = phase == Phase.FIGHT

    fun isFighting(level: Level): Boolean =
        if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            shina.wallwarRebirth.tutorial.TutorialManager.isFighting(level)
        } else {
            phase == Phase.FIGHT
        }

    fun isFighting(player: ServerPlayer): Boolean =
        if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(player.level())) {
            shina.wallwarRebirth.tutorial.TutorialManager.isFighting(player)
        } else {
            phase == Phase.FIGHT
        }

    override fun isArena(level: Level): Boolean =
        level.dimension() == MatchRules.DIMENSION || level.dimension() == MatchRules.TUTORIAL_DIMENSION

    fun restricted(player: ServerPlayer): Boolean =
        frozen(player.level()) ||
            (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(player.level()) &&
                !shina.wallwarRebirth.tutorial.TutorialManager.isFighting(player))

    fun member(id: UUID): Member? = shina.wallwarRebirth.tutorial.TutorialManager.memberOf(id) ?: members[id]

    fun bases(): List<Pair<String, BlockPos>> {
        if (!worldReady) return emptyList()
        return listOf(WallwarTeams.RED to redBase, WallwarTeams.BLUE to blueBase)
    }

    fun spawnOf(team: String): Spawn? = when (team) {
        WallwarTeams.RED -> redSpawn
        WallwarTeams.BLUE -> blueSpawn
        else -> null
    }

    fun assign(player: ServerPlayer, team: String) {
        val current = player.level().server
        server = current
        WallwarTeams.ensure(current)
        val board = current.scoreboard
        val scoreboardTeam = board.getPlayerTeam(team) ?: return
        board.addPlayerToTeam(player.scoreboardName, scoreboardTeam)
        val member = members.getOrPut(player.uuid) { Member(player.uuid) }
        if (member.team != team) {
            member.ready = false
            member.started = false
        }
        member.team = team
        member.spectating = false
        MatchMenu.give(player)
        when (phase) {
            Phase.LOBBY -> player.setGameMode(GameType.ADVENTURE)
            Phase.WATCH -> MatchRoster.teleportThenSpectate(player, team)
            Phase.FIGHT -> {
                if (!member.kitGiven) MatchRoster.resetVitals(player)
                MatchRoster.enterFight(player, member)
            }
            Phase.SETTLE -> applySettleView(player)
        }
        MatchPersistence.save(current)
        if (phase == Phase.LOBBY) {
            MatchFlow.tryBeginWatch(current)
            MatchGui.open(player)
        }
    }

    fun useSkill(player: ServerPlayer, stack: ItemStack, context: net.minecraft.world.item.context.UseOnContext?): net.minecraft.world.InteractionResult {
        if (shina.wallwarRebirth.tutorial.TutorialManager.inTutorial(player)) {
            return shina.wallwarRebirth.tutorial.TutorialManager.useSkill(player, stack, context)
        }
        val member = members[player.uuid] ?: return net.minecraft.world.InteractionResult.PASS
        val now = player.level().server.overworld().gameTime
        val cast = Classes.useSkill(
            member.classLocked,
            member.classId,
            member.skillReadyAt,
            isFight() && isGamePlayer(player) && player.isAlive && !player.isSpectator,
            now,
            player,
            stack,
            context,
        ) ?: return net.minecraft.world.InteractionResult.PASS
        when {
            cast.readyAt != null -> completeSkill(player, cast.readyAt)
            cast.cooldownSeconds > 0 -> SkillCooldownDisplay.warn(player, member, now, cast.cooldownSeconds)
            cast.message != null -> SkillCooldownDisplay.failed(player, member, now, cast.message)
        }
        return if (member.classId == Classes.MECHANIC) net.minecraft.world.InteractionResult.CONSUME
        else net.minecraft.world.InteractionResult.SUCCESS
    }

    internal fun completeSkill(player: ServerPlayer, readyAt: Long) {
        val member = members[player.uuid] ?: return
        val server = player.level().server
        member.skillReadyAt = readyAt
        Classes.applyEffect(player, member.classId)
        SkillCooldownDisplay.used(player, member, server.overworld().gameTime)
        MatchPersistence.save(server)
    }

    fun confirmReady(player: ServerPlayer) {
        if (phase != Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("现在不是准备阶段"))
            return
        }
        val member = members[player.uuid]
        if (member == null || member.team.isEmpty()) {
            player.sendSystemMessage(Component.literal("先加入队伍"))
            return
        }
        if (member.ready) {
            player.sendSystemMessage(Component.literal(readyText(player, "已准备")))
            return
        }
        member.ready = true
        val current = player.level().server
        MatchRoster.broadcast(current, readyText(player, "已准备"))
        MatchPersistence.save(current)
        MatchFlow.tryBeginWatch(current)
    }

    fun startTestGame(player: ServerPlayer) {
        if (phase != Phase.LOBBY || generating || watchBuildTick >= 0) {
            player.sendSystemMessage(Component.literal("请先重置对局再开启测试"))
            return
        }
        testMode = true
        val team = members[player.uuid]?.team?.takeIf { it == WallwarTeams.RED || it == WallwarTeams.BLUE } ?: WallwarTeams.RED
        assign(player, team)
        val member = members[player.uuid] ?: return
        member.classLocked = true
        if (!member.ready) confirmReady(player) else MatchFlow.tryBeginWatch(player.level().server)
        player.sendSystemMessage(Component.literal("测试对局：购买、升级免费，可切换队伍"))
    }

    fun switchTestTeam(player: ServerPlayer) {
        if (!testMode) {
            player.sendSystemMessage(Component.literal("现在不是测试对局"))
            return
        }
        if (player.isSpectator && phase != Phase.WATCH) {
            player.sendSystemMessage(Component.literal("现在不能换队"))
            return
        }
        val member = members[player.uuid]
        if (member == null || (member.team != WallwarTeams.RED && member.team != WallwarTeams.BLUE)) {
            player.sendSystemMessage(Component.literal("先加入队伍"))
            return
        }
        val next = if (member.team == WallwarTeams.RED) WallwarTeams.BLUE else WallwarTeams.RED
        assign(player, next)
        player.sendSystemMessage(Component.literal("已切换到$next"))
    }

    fun toggleTeam(player: ServerPlayer, team: String) {
        if (member(player.uuid)?.team == team) {
            leaveTeam(player)
            return
        }
        if (phase != Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("对局已经开始，不能中途加入"))
            return
        }
        assign(player, team)
    }

    fun leaveTeam(player: ServerPlayer) {
        if (phase != Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("现在不能退出队伍"))
            return
        }
        val current = player.level().server
        val member = members[player.uuid]
        if (member == null || member.team.isEmpty()) return
        member.team = ""
        member.ready = false
        member.started = false
        current.scoreboard.removePlayerFromTeam(player.scoreboardName)
        MatchPersistence.save(current)
        if (phase == Phase.LOBBY) MatchFlow.tryBeginWatch(current)
        player.sendSystemMessage(Component.literal("已退出队伍"))
    }

    fun toggleReady(player: ServerPlayer) {
        if (members[player.uuid]?.ready == true) cancelReady(player) else confirmReady(player)
    }

    fun cancelReady(player: ServerPlayer) {
        if (phase != Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("现在不是准备阶段"))
            return
        }
        val member = members[player.uuid] ?: return
        if (!member.ready) return
        member.ready = false
        val current = player.level().server
        MatchPersistence.save(current)
        MatchRoster.broadcast(current, readyText(player, "已取消准备"))
        MatchFlow.tryBeginWatch(current)
    }

    private fun readyText(player: ServerPlayer, action: String): String {
        val (done, total) = readyCounts(player.level().server)
        return "${player.scoreboardName} $action（$done/$total）"
    }

    fun leaveSpectate(player: ServerPlayer) {
        val member = members[player.uuid]
        val teamed = member != null && isTeamed(member)
        member?.spectating = false
        settleAgreed.remove(player.uuid)
        MatchPersistence.save(player.level().server)
        MatchRoster.sendToLobby(player)
        MatchMenu.give(player)
        val text = if (teamed) "已返回大厅" else "已离开旁观"
        player.sendSystemMessage(Component.literal(text))
    }

    fun chooseClass(player: ServerPlayer, classId: String) {
        val chosen = Classes.normalize(classId)
        if (chosen !in Classes.selectable) return
        if (phase != Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("现在不能选择职业"))
            return
        }
        val member = members.getOrPut(player.uuid) { Member(player.uuid) }
        member.classId = chosen
        member.classLocked = true
        member.skillReadyAt = 0
        member.swordPassiveReadyAt = 0
        member.carpenterPassiveReadyAt = 0
        MatchPersistence.save(player.level().server)
        player.sendSystemMessage(Component.literal("职业：${Classes.name(chosen)}"))
    }

    fun adjustMapSize(player: ServerPlayer, delta: Int) {
        if (!canConfigureLobby()) {
            player.sendSystemMessage(Component.literal("地图已经生成"))
            return
        }
        val next = mapSize + delta
        if (next < MatchRules.minimumMapSize()) {
            player.sendSystemMessage(Component.literal("不能再小"))
            return
        }
        if (next > MatchRules.maximumMapSize()) {
            player.sendSystemMessage(Component.literal("不能再大"))
            return
        }
        mapSize = next
        MatchPersistence.save(player.level().server)
    }

    fun reset(actor: ServerPlayer?): Boolean {
        val current = actor?.level()?.server ?: server ?: return false
        if (actor != null && !Commands.LEVEL_GAMEMASTERS.check(actor.permissions())) {
            actor.sendSystemMessage(Component.literal("只有管理员可以重置"))
            return false
        }
        return MatchReset.run(current)
    }

    internal fun beginReset() {
        restorePhase(Phase.SETTLE, pendingReset = true)
        worldReady = false
        clearCountdowns()
    }

    private fun clearCountdowns() {
        generating = false
        loadDeadline = -1
        watchBuildTick = -1
        readyCountdownEndsAt = -1
        readyCountdownSecond = -1
        watchEndsAt = 0
        watchSecond = -1
    }

    internal fun clearResetRequests() {
        settleResetAt = -1
        settleAgreed.clear()
        testMode = false
        pendingLobby.clear()
    }

    fun onJoin(player: ServerPlayer) {
        if (shina.wallwarRebirth.tutorial.TutorialManager.onJoin(player)) return
        val member = members[player.uuid]
        val arena = isArena(player.level())
        if (!arena && (phase == Phase.SETTLE || member?.pendingReset == true)) {
            if (member?.pendingReset == true) {
                member.pendingReset = false
                MatchPersistence.save(player.level().server)
            }
            return
        }
        shina.wallwarRebirth.building.CannonCrew.rejoin(player)
        BoundItems.restore(player)
        val inThisMatch = inThisMatch(member)
        if (!inThisMatch) {
            val current = player.level().server
            server = current
            if (member != null && MatchRoster.applyBodyReset(player, member)) MatchPersistence.save(current)
            if (arena) {
                pendingLobby.add(player.uuid)
            } else {
                MatchRoster.clearArenaRespawn(player)
            }
            MatchRoster.offerMenu(player)
            return
        }
        val present = member ?: return
        val current = player.level().server
        server = current
        if (MatchRoster.applyBodyReset(player, present)) MatchPersistence.save(current)
        when (phase) {
            Phase.LOBBY -> player.setGameMode(GameType.ADVENTURE)
            Phase.WATCH -> {
                sendIntoWatch(player, present)
                if (isTeamed(present)) MatchGui.open(player)
            }
            Phase.FIGHT -> {
                if (isTeamed(present)) {
                    if (present.respawnAt > current.tickCount) {
                        MatchRoster.teleportThenSpectate(player, present.team)
                        val left = present.respawnAt - current.tickCount
                        val seconds = (left + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND
                        MatchRoster.showRespawnTitle(player, seconds)
                    } else {
                        present.respawnAt = 0
                        if (!present.kitGiven) MatchRoster.resetVitals(player)
                        MatchRoster.enterFight(player, present)
                    }
                } else {
                    sendIntoWatch(player, present)
                }
            }
            Phase.SETTLE -> sendIntoSettle(player, present)
        }
        MatchMenu.give(player)
    }

    fun onLeave(current: MinecraftServer) {
        server = current
        if (phase == Phase.LOBBY) MatchFlow.tryBeginWatch(current)
        if (phase == Phase.SETTLE) tickSettleReset(current)
    }

    fun leaveAndSpectate(player: ServerPlayer) {
        val current = player.level().server
        val member = members.getOrPut(player.uuid) { Member(player.uuid) }
        if (member.team.isNotEmpty()) current.scoreboard.removePlayerFromTeam(player.scoreboardName)
        member.team = ""
        member.ready = false
        member.started = false
        member.spectating = true
        MatchPersistence.save(current)
        if (phase == Phase.LOBBY) MatchFlow.tryBeginWatch(current)
        if (worldReady) {
            spectate(player)
        } else {
            if (phase == Phase.LOBBY) player.setGameMode(GameType.ADVENTURE)
            player.sendSystemMessage(Component.literal("将在观察阶段开始时进入场地"))
        }
        MatchMenu.give(player)
    }

    fun spectate(player: ServerPlayer) {
        val member = members[player.uuid]
        if (member != null && member.team.isNotEmpty()) return
        if (!worldReady) {
            player.sendSystemMessage(Component.literal("现在没有对局"))
            return
        }
        MatchRoster.teleportSpectator(player)
    }

    fun afterRespawn(player: ServerPlayer) {
        if (shina.wallwarRebirth.tutorial.TutorialManager.onAfterRespawn(player)) return
        if (phase == Phase.SETTLE && !isArena(player.level())) return
        BoundItems.restore(player)
        val member = members[player.uuid] ?: return
        member.heldItems = emptyList()
        member.heldLevel = 0
        member.heldProgress = 0f
        when (phase) {
            Phase.FIGHT -> {
                if (isTeamed(member)) {
                    MatchRoster.startRespawnWait(player, member)
                } else if (member.spectating && worldReady) {
                    member.respawnAt = 0
                    MatchRoster.teleportSpectator(player)
                } else {
                    member.respawnAt = 0
                    player.clearTitle()
                }
            }
            Phase.WATCH, Phase.SETTLE -> {
                member.respawnAt = 0
                sendIntoSettle(player, member)
            }
            Phase.LOBBY -> {
                member.respawnAt = 0
                if (member.team.isNotEmpty()) player.setGameMode(GameType.ADVENTURE)
            }
        }
        MatchPersistence.save(player.level().server)
    }

    override fun onBaseFallen(level: ServerLevel, team: String) {
        if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            shina.wallwarRebirth.tutorial.TutorialManager.onBaseFallen(level, team)
            return
        }
        if (phase == Phase.SETTLE) return
        if (level.dimension() != MatchRules.DIMENSION) return
        val current = level.server
        phase = Phase.SETTLE
        ArenaRuntime.finish()
        MatchSurrender.clear()
        settleResetAt = -1
        settleAgreed.clear()
        shina.wallwarRebirth.building.CannonCrew.settle(current, true)
        shina.wallwarRebirth.building.SuperWeaponAim.settle(current)
        shina.wallwarRebirth.building.AgricultureWork.settle(level)
        shina.wallwarRebirth.building.QuakeWeapon.clearAll()
        shina.wallwarRebirth.building.SuperWeaponSidebar.clear(current)
        val winner = if (team == WallwarTeams.RED) WallwarTeams.BLUE else WallwarTeams.RED
        val text = "$winner 获胜"
        for (member in members.values) {
            member.respawnAt = 0
            val online = current.playerList.getPlayer(member.id)
            if (isTeamed(member) && (online == null || online.level() === level)) member.pendingReset = true
        }
        for (player in level.players().toList()) {
            if (player.isRemoved) continue
            val member = members[player.uuid]
            if (member != null) MatchRoster.applyBodyReset(player, member)
            player.sendSystemMessage(Component.literal(text))
            player.showTitle(Component.literal(text))
            applySettleView(player)
        }
        MatchPersistence.save(current)
    }

    fun agreeSettleReset(player: ServerPlayer) {
        if (phase != Phase.SETTLE) return
        if (!needsSettleConsent(player)) return
        val current = player.level().server
        val agreed = if (player.uuid in settleAgreed) {
            settleAgreed.remove(player.uuid)
            false
        } else {
            settleAgreed.add(player.uuid)
            true
        }
        val notice = Component.literal(settleText(player, agreed))
        player.level().players().forEach { it.sendSystemMessage(notice) }
        tickSettleReset(current)
    }

    fun settleHint(player: ServerPlayer): String =
        if (player.uuid in settleAgreed) "已同意重置，点击取消"
        else "点击投票。达到参赛人数减 1 票时重置"

    @JvmStatic
    fun canReturnToLobby(player: ServerPlayer): Boolean {
        if (shina.wallwarRebirth.tutorial.TutorialManager.inTutorial(player)) return true
        if (!isArena(player.level())) return false
        return when (phase) {
            Phase.WATCH, Phase.FIGHT -> player.isSpectator && !isGamePlayer(player)
            Phase.SETTLE -> true
            Phase.LOBBY -> false
        }
    }

    fun isGamePlayer(player: ServerPlayer): Boolean {
        if (shina.wallwarRebirth.tutorial.TutorialManager.isPlaying(player)) return true
        if (player.level().dimension() != MatchRules.DIMENSION) return false
        val member = members[player.uuid] ?: return false
        return isTeamed(member)
    }

    fun needsSettleConsent(player: ServerPlayer): Boolean {
        return !resetPending && phase == Phase.SETTLE && player.level().dimension() == MatchRules.DIMENSION &&
            isGamePlayer(player)
    }

    private fun tickSettleReset(current: MinecraftServer) {
        if (phase != Phase.SETTLE || resetPending) return
        val voters = settleVoters(current)
        settleAgreed.retainAll(voters.map { it.uuid }.toSet())
        val done = settleAgreed.size
        val total = voters.size
        val needed = (total - 1).coerceAtLeast(0)
        val text = Component.literal("重置同意（$done/$needed）")
        for (player in current.playerList.players) {
            if (needsSettleConsent(player)) player.showActionBar(text)
        }
        if (done >= needed) {
            settleResetAt = -1
            reset(null)
        }
    }

    private fun settleVoters(current: MinecraftServer): List<ServerPlayer> =
        current.playerList.players.filter { needsSettleConsent(it) }

    private fun settleCounts(current: MinecraftServer): Pair<Int, Int> {
        val total = settleVoters(current).size
        return settleAgreed.size to total
    }

    private fun settleText(player: ServerPlayer, agreed: Boolean): String {
        val (done, total) = settleCounts(player.level().server)
        val action = if (agreed) "已同意重置" else "已取消重置"
        return "${player.scoreboardName} $action（$done/$total）"
    }

    private fun applySettleView(player: ServerPlayer) {
        if (player.level().dimension() != MatchRules.DIMENSION) return
        if (!isGamePlayer(player) && (player.isSpectator || members[player.uuid]?.spectating == true)) {
            player.setGameMode(GameType.SPECTATOR)
            return
        }
        player.setGameMode(GameType.ADVENTURE)
        val abilities = player.abilities
        abilities.mayfly = true
        abilities.flying = true
        abilities.invulnerable = true
        player.onUpdateAbilities()
    }

    private fun isTeamed(member: Member): Boolean =
        member.team == WallwarTeams.RED || member.team == WallwarTeams.BLUE

    private fun inThisMatch(member: Member?): Boolean {
        return !resetPending && !(member == null || phase == Phase.LOBBY) && (isTeamed(member) || member.spectating)
    }

    private fun inThisMatch(player: ServerPlayer): Boolean = inThisMatch(members[player.uuid])

    private fun sendIntoWatch(player: ServerPlayer, member: Member) {
        if (isTeamed(member)) MatchRoster.teleportThenSpectate(player, member.team)
        else if (member.spectating) MatchRoster.teleportSpectator(player)
    }

    private fun sendIntoSettle(player: ServerPlayer, member: Member) {
        if (player.level().dimension() != MatchRules.DIMENSION) return
        if (!worldReady) {
            applySettleView(player)
            return
        }
        if (isTeamed(member)) {
            MatchRoster.teleportSpawn(player, member.team)
            applySettleView(player)
        } else if (member.spectating) {
            MatchRoster.teleportSpectator(player)
        }
    }

    private fun flushLobbyReturns(current: MinecraftServer) {
        if (pendingLobby.isEmpty()) return
        val ids = pendingLobby.toList()
        pendingLobby.clear()
        for (id in ids) {
            val player = current.playerList.getPlayer(id) ?: continue
            if (inThisMatch(player)) continue
            if (isArena(player.level())) {
                MatchRoster.sendToLobby(player)
            } else {
                MatchRoster.clearArenaRespawn(player)
            }
            MatchRoster.offerMenu(player)
        }
    }

    fun horizontal(a: BlockPos, b: BlockPos): Double = MatchPersistence.horizontal(a, b)

    fun readyCounts(current: MinecraftServer): Pair<Int, Int> {
        val online = MatchRoster.onlineTeam(current, WallwarTeams.RED) + MatchRoster.onlineTeam(current, WallwarTeams.BLUE)
        val done = online.count { it.second.ready }
        return done to online.size
    }

    fun readyCountdownSeconds(current: MinecraftServer): Int? {
        if (phase != Phase.LOBBY || readyCountdownEndsAt < 0) return null
        val left = readyCountdownEndsAt - current.tickCount
        if (left <= 0) return 0
        return (left + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND
    }





























}
