package shina.wallwarRebirth.tutorial

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemLore
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelData
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.item.MatchMenuItem
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.item.PortableTerminalItem
import shina.wallwarRebirth.item.ReturnLobbyItem
import shina.wallwarRebirth.item.SkillItem
import shina.wallwarRebirth.item.TutorialReadyItem
import shina.wallwarRebirth.match.BoundItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchRoster
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.SkillCooldownDisplay
import shina.wallwarRebirth.profession.SkillInventory
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.util.clearTitle
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.util.showTitle
import java.util.TreeSet
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object TutorialManager {
    private const val TEAM_PREFIX = "tut_"
    private const val OFFLINE_TIMEOUT_TICKS = 30 * MatchRules.TICKS_PER_SECOND
    private const val TUTORIAL_RESPAWN_TICKS = 4 * MatchRules.TICKS_PER_SECOND
    private const val GATE_TRIGGER_RADIUS = 2.6

    private val sessionsBySlot = HashMap<Int, TutorialSession>()
    private val playerToSlot = HashMap<UUID, Int>()
    private val pendingLobbyReturns = LinkedHashSet<UUID>()
    private val freeSlots = TreeSet<Int>()
    private var nextSlot = 0
    private var customLobbyGate: BlockPos? = null
    private var customLobbyGateFacing: Direction = Direction.EAST

    fun redTeamName(slotIndex: Int): String = "${TEAM_PREFIX}${slotIndex}_red"

    fun blueTeamName(slotIndex: Int): String = "${TEAM_PREFIX}${slotIndex}_blue"

    fun isTutorialTeam(team: String): Boolean = team.startsWith(TEAM_PREFIX)

    fun slotPrefixOf(team: String): String? {
        if (!team.startsWith(TEAM_PREFIX)) return null
        val second = team.indexOf('_', TEAM_PREFIX.length)
        if (second <= TEAM_PREFIX.length) return null
        return team.substring(0, second + 1)
    }

    fun displayTeamName(team: String): String = when {
        team.startsWith(TEAM_PREFIX) && team.endsWith("_red") -> "红队"
        team.startsWith(TEAM_PREFIX) && team.endsWith("_blue") -> "蓝队"
        else -> team
    }

    fun isTutorialWorld(level: Level): Boolean = level.dimension() == MatchRules.TUTORIAL_DIMENSION

    fun inTutorial(player: ServerPlayer): Boolean =
        player.uuid in playerToSlot || isTutorialWorld(player.level())

    fun isPlaying(player: ServerPlayer): Boolean {
        val session = sessionOf(player.uuid) ?: return false
        return isTutorialWorld(player.level()) && session.isFighting()
    }

    fun isFighting(level: Level): Boolean {
        if (!isTutorialWorld(level)) return false
        return sessionsBySlot.values.any { it.isFighting() }
    }

    fun isFighting(player: ServerPlayer): Boolean {
        val session = sessionOf(player.uuid) ?: return false
        return isTutorialWorld(player.level()) && session.isFighting()
    }

    fun hasActiveFight(): Boolean = sessionsBySlot.values.any { it.isFighting() }

    fun isSlotFrozen(level: Level, pos: BlockPos): Boolean {
        if (!isTutorialWorld(level)) return false
        val session = sessionAt(pos) ?: return true
        return !session.isFighting()
    }

    fun sessionOf(playerId: UUID): TutorialSession? = playerToSlot[playerId]?.let { sessionsBySlot[it] }

    fun sessionByTeam(team: String): TutorialSession? {
        if (!isTutorialTeam(team)) return null
        val body = team.removePrefix(TEAM_PREFIX)
        val idx = body.substringBefore('_').toIntOrNull() ?: return null
        return sessionsBySlot[idx]
    }

    fun sessionAt(pos: BlockPos): TutorialSession? =
        sessionsBySlot.values.firstOrNull { it.bounds.contains(pos) }

    fun sessionAt(x: Double, z: Double): TutorialSession? =
        sessionsBySlot.values.firstOrNull { it.bounds.contains(x, z) }

    fun slotBoundsFor(from: Vec3): SlotBounds? = sessionAt(from.x, from.z)?.bounds

    fun insideSlot(entity: Entity): Boolean {
        val session = sessionAt(entity.x, entity.z) ?: return false
        return session.bounds.contains(entity.blockX, entity.blockZ)
    }

    fun memberOf(playerId: UUID): Match.Member? = sessionOf(playerId)?.memberStates?.get(playerId)

    fun blocksDemolish(player: ServerPlayer, site: SiteCoreBlockEntity): Boolean {
        if (!isTutorialWorld(player.level())) return false
        val session = sessionOf(player.uuid) ?: return false
        if (!session.step.blocksDemolish) return false
        return site.team == session.redTeam
    }

    fun clampBuildingDamage(site: SiteCoreBlockEntity, incoming: Int): Int {
        val world = site.level ?: return incoming
        if (!isTutorialWorld(world)) return incoming
        val session = sessionAt(site.blockPos) ?: return incoming
        return TutorialDirector.clampBuildingDamage(session, site, incoming)
    }

    // ---- Lobby entry gate ----

    fun lobbyGatePos(server: MinecraftServer): BlockPos {
        val custom = customLobbyGate
        if (custom != null) return custom
        val spawn = server.overworld().respawnData.pos()
        return spawn.offset(8, 0, 0)
    }

    fun setLobbyGate(pos: BlockPos, facing: Direction = Direction.EAST) {
        customLobbyGate = pos.immutable()
        customLobbyGateFacing = if (facing.axis.isHorizontal) facing else Direction.EAST
    }

    /** Called by Lobby Terminal「新手教程」button: teleports player right in front of the lobby gate. */
    fun sendToLobbyGate(player: ServerPlayer) {
        val server = player.level().server
        if (inTutorial(player)) {
            player.sendSystemMessage(Component.literal("你已经在教程中了，使用 /ww tutorial leave 可退出").withStyle(ChatFormatting.YELLOW))
            return
        }
        val overworld = server.overworld()
        val gate = lobbyGatePos(server)
        val stand = gate.relative(customLobbyGateFacing, 5)
        val yaw = Math.toDegrees(atan2(-(gate.x - stand.x).toDouble(), (gate.z - stand.z).toDouble())).toFloat()
        MatchRoster.teleport(player, overworld, stand.x + 0.5, stand.y.toDouble(), stand.z + 0.5, yaw)
        player.showTitle(
            Component.literal("新手教程入口").withStyle(ChatFormatting.AQUA),
            Component.literal("走入前方光圈即可进入教学维度熟图").withStyle(ChatFormatting.WHITE),
            fadeIn = 5,
            stay = 45,
            fadeOut = 10,
        )
        player.sendSystemMessage(Component.literal("已传送至大厅教程入口！向前走入光圈即可进入教学维度（多人可结伴同入）。").withStyle(ChatFormatting.GREEN))
        player.playNotifySound(SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.1f)
    }

    /** Enters the tutorial dimension into a WAITING_READY slot (joining an existing waiting room if present, else allocating a new slot). */
    fun enter(player: ServerPlayer) {
        val server = player.level().server
        if (!player.isAlive || inTutorial(player) || player.uuid in pendingLobbyReturns) return
        // Do not pull players out of an active formal match.
        if (Match.isGamePlayer(player) && Match.phase != Match.Phase.LOBBY) {
            player.sendSystemMessage(Component.literal("你正在正式对局中，无法进入新手教程").withStyle(ChatFormatting.RED))
            return
        }
        val tutorialLevel = server.getLevel(MatchRules.TUTORIAL_DIMENSION)
        if (tutorialLevel == null) {
            player.sendSystemMessage(Component.literal("教学维度未加载，请重启服务器后重试").withStyle(ChatFormatting.RED))
            return
        }
        // Leave formal lobby team cleanly if teamed.
        if (Match.member(player.uuid)?.team?.isNotEmpty() == true && Match.phase == Match.Phase.LOBBY) {
            Match.leaveTeam(player)
        }

        // Reuse an existing WAITING_READY session so friends walking in together share a slot; otherwise open a fresh slot.
        val session = sessionsBySlot.values.firstOrNull { it.step == TutorialStep.WAITING_READY } ?: createSession(server, tutorialLevel)
        joinSession(server, tutorialLevel, session, player)
    }

    private fun createSession(server: MinecraftServer, level: ServerLevel): TutorialSession {
        val slotIndex = if (freeSlots.isNotEmpty()) freeSlots.pollFirst()!! else nextSlot++
        val bounds = TutorialMap.boundsFor(slotIndex)
        val session = TutorialSession(slotIndex, bounds)
        ensureSlotTeams(server, session)
        TeamWarehouses.clearTeam(session.redTeam)
        TeamWarehouses.clearTeam(session.blueTeam)
        TutorialMap.buildSlot(level, session)
        sessionsBySlot[slotIndex] = session
        return session
    }

    private fun joinSession(server: MinecraftServer, level: ServerLevel, session: TutorialSession, player: ServerPlayer) {
        session.members.add(player.uuid)
        session.offlineSince.remove(player.uuid)
        playerToSlot[player.uuid] = session.slotIndex
        val member = Match.Member(player.uuid).apply {
            team = session.redTeam
            classId = Classes.MINER
            classLocked = true
            skillReadyAt = 0L
        }
        session.memberStates[player.uuid] = member
        val board = server.scoreboard
        board.getPlayerTeam(session.redTeam)?.let { board.addPlayerToTeam(player.scoreboardName, it) }
        session.bossBar.addPlayer(player)

        // Place player high in the sky overlooking the tutorial map (super-weapon height) to scout the layout!
        MatchRoster.clearBelongings(player)
        MatchRoster.resetVitals(player)
        player.removeAllEffects()
        player.clearFire()
        val skyY = TutorialMap.skyHeight(level)
        val skyX = session.originX + 0.5
        val skyZ = 0.5
        MatchRoster.teleport(player, level, skyX, skyY, skyZ, 0f)
        player.setGameMode(GameType.ADVENTURE)
        val abilities = player.abilities
        abilities.mayfly = true
        abilities.flying = true
        abilities.invulnerable = true
        player.onUpdateAbilities()
        syncItems(player)

        player.showTitle(
            Component.literal("教学维度 · 高空熟图").withStyle(ChatFormatting.AQUA),
            Component.literal("俯瞰熟悉平原地图，右键「准备开始教程」开局").withStyle(ChatFormatting.WHITE),
            fadeIn = 5,
            stay = 60,
            fadeOut = 15,
        )
        player.sendSystemMessage(Component.literal("欢迎来到新手教程！你可以先在高空俯瞰整张地图（左下红队基地、左上矿物反应堆、中路城墙、右上敌方基地）。").withStyle(ChatFormatting.YELLOW))
        player.sendSystemMessage(Component.literal("右键手持【准备开始教程】(绿宝石)确认准备；多名好友一起进入时全员准备即同步开局！").withStyle(ChatFormatting.GREEN))
        updateWaitingActionBar(server, session)
    }

    fun toggleReady(player: ServerPlayer) {
        val server = player.level().server
        val session = sessionOf(player.uuid) ?: return
        if (session.step != TutorialStep.WAITING_READY) return
        val level = server.getLevel(MatchRules.TUTORIAL_DIMENSION) ?: return
        val nowReady = if (player.uuid in session.readyMembers) {
            session.readyMembers.remove(player.uuid)
            false
        } else {
            session.readyMembers.add(player.uuid)
            true
        }
        val stateText = if (nowReady) "已准备" else "已取消准备"
        val online = session.onlinePlayers(server)
        val readyCount = online.count { it.uuid in session.readyMembers }
        session.broadcastMessage(server, "${player.scoreboardName} $stateText（$readyCount/${online.size}）", if (nowReady) ChatFormatting.GREEN else ChatFormatting.GRAY)
        player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, if (nowReady) 1.3f else 0.8f)
        updateWaitingActionBar(server, session)

        if (online.isNotEmpty() && online.all { it.uuid in session.readyMembers }) {
            TutorialDirector.beginStep1(server, level, session)
        }
    }

    internal fun landPlayerForPlay(player: ServerPlayer, level: ServerLevel, session: TutorialSession, pos: BlockPos, yaw: Float) {
        MatchRoster.clearBelongings(player)
        MatchRoster.resetVitals(player)
        player.removeAllEffects()
        player.clearFire()
        player.setGameMode(GameType.SURVIVAL)
        val abilities = player.abilities
        abilities.mayfly = false
        abilities.flying = false
        abilities.invulnerable = false
        player.onUpdateAbilities()
        player.setItemSlot(EquipmentSlot.HEAD, ItemStack(Items.COPPER_HELMET))
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack(Items.COPPER_CHESTPLATE))
        player.setItemSlot(EquipmentSlot.LEGS, ItemStack(Items.COPPER_LEGGINGS))
        player.setItemSlot(EquipmentSlot.FEET, ItemStack(Items.COPPER_BOOTS))
        for (tool in listOf(Items.COPPER_AXE, Items.COPPER_PICKAXE, Items.COPPER_SHOVEL, Items.COPPER_HOE)) {
            player.inventory.add(ItemStack(tool))
        }
        player.setRespawnPosition(
            ServerPlayer.RespawnConfig(LevelData.RespawnData.of(MatchRules.TUTORIAL_DIMENSION, pos, yaw, 0f), true),
            false,
        )
        MatchRoster.teleport(player, level, pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, yaw)
        syncItems(player)
    }

    fun leave(player: ServerPlayer) {
        val server = player.level().server
        val session = sessionOf(player.uuid)
        if (session != null) {
            removePlayerFromSession(server, session, player.uuid, player)
        } else if (isTutorialWorld(player.level())) {
            MatchRoster.clearBelongings(player)
            MatchRoster.sendToLobby(player)
            MatchRoster.offerMenu(player)
        }
    }

    private fun removePlayerFromSession(server: MinecraftServer, session: TutorialSession, playerId: UUID, online: ServerPlayer?) {
        session.members.remove(playerId)
        session.readyMembers.remove(playerId)
        session.memberStates.remove(playerId)
        session.offlineSince.remove(playerId)
        session.respawnAt.remove(playerId)
        session.deathStash.remove(playerId)
        playerToSlot.remove(playerId)

        if (online != null) {
            session.bossBar.removePlayer(online)
            server.scoreboard.removePlayerFromTeam(online.scoreboardName)
            MatchRoster.clearBelongings(online)
            MatchRoster.resetVitals(online)
            MatchRoster.sendToLobby(online)
            MatchRoster.offerMenu(online)
            online.sendSystemMessage(Component.literal("已退出新手教程，返回大厅").withStyle(ChatFormatting.YELLOW))
        }
        if (session.members.isEmpty()) {
            destroySession(server, session)
        }
    }

    private fun destroySession(server: MinecraftServer, session: TutorialSession) {
        sessionsBySlot.remove(session.slotIndex)
        session.bossBar.removeAllPlayers()
        server.getLevel(MatchRules.TUTORIAL_DIMENSION)?.let { level ->
            TutorialMap.clearSlot(level, session)
            TutorialMap.releaseChunks(level, session.bounds)
        }
        TeamWarehouses.clearTeam(session.redTeam)
        TeamWarehouses.clearTeam(session.blueTeam)
        removeSlotTeams(server, session)
        freeSlots.add(session.slotIndex)
    }

    fun stop(server: MinecraftServer) {
        pendingLobbyReturns.clear()
        for (session in sessionsBySlot.values.toList()) {
            for (player in session.onlinePlayers(server).toList()) {
                removePlayerFromSession(server, session, player.uuid, player)
            }
            if (session.slotIndex in sessionsBySlot) {
                destroySession(server, session)
            }
        }
    }

    // ---- Tick loop ----

    fun tick(server: MinecraftServer) {
        tickLobbyGate(server)
        flushLobbyReturns(server)
        val tutorialLevel = server.getLevel(MatchRules.TUTORIAL_DIMENSION) ?: return
        if (tutorialLevel.dayTime != MatchRules.DAY_TIME) tutorialLevel.dayTime = MatchRules.DAY_TIME
        tutorialLevel.setWeatherParameters(6000, 0, false, false)

        val now = server.overworld().gameTime
        for (session in sessionsBySlot.values.toList()) {
            // Check offline timeout cleanup.
            val expired = session.offlineSince.entries.filter { now - it.value >= OFFLINE_TIMEOUT_TICKS }.map { it.key }
            for (id in expired) removePlayerFromSession(server, session, id, null)
            if (session.slotIndex !in sessionsBySlot) continue

            // Clamp any player drifting outside their slot bounds.
            for (player in session.onlinePlayers(server)) {
                if (!isTutorialWorld(player.level())) continue
                clampToSlot(player, tutorialLevel, session)
                if (session.step == TutorialStep.WAITING_READY) {
                    val skyY = TutorialMap.skyHeight(tutorialLevel)
                    if (player.y < skyY - 6.0 || player.y > skyY + 12.0) {
                        player.connection.teleport(player.x, skyY, player.z, player.yRot, player.xRot)
                    }
                    if (!player.abilities.flying) {
                        player.abilities.mayfly = true
                        player.abilities.flying = true
                        player.onUpdateAbilities()
                    }
                }
            }

            if (session.step == TutorialStep.WAITING_READY) {
                if (server.tickCount % 20 == 0) updateWaitingActionBar(server, session)
                continue
            }

            tickRespawns(server, tutorialLevel, session)
            TutorialDirector.tick(server, tutorialLevel, session)
        }
    }

    private fun tickLobbyGate(server: MinecraftServer) {
        val overworld = server.overworld()
        val gate = lobbyGatePos(server)
        val gx = gate.x + 0.5
        val gy = gate.y.toDouble()
        val gz = gate.z + 0.5
        val showParticles = server.tickCount % 6 == 0
        for (player in overworld.players().toList()) {
            if (player.isSpectator || inTutorial(player)) continue
            val dist = hypot(player.x - gx, player.z - gz)
            if (showParticles && dist <= 28.0) {
                for (step in 0 until 12) {
                    val angle = step * (Math.PI * 2.0 / 12.0) + (server.tickCount * 0.05)
                    val px = gx + cos(angle) * 1.4
                    val pz = gz + sin(angle) * 1.4
                    overworld.sendParticles(ParticleTypes.END_ROD, px, gy + 0.4 + (step % 3) * 0.6, pz, 1, 0.0, 0.0, 0.0, 0.0)
                }
            }
            if (dist <= GATE_TRIGGER_RADIUS && kotlin.math.abs(player.y - gy) <= 3.0) {
                enter(player)
            }
        }
    }

    private fun clampToSlot(player: ServerPlayer, level: ServerLevel, session: TutorialSession) {
        val b = session.bounds
        val margin = 1.5
        val minX = b.minX + margin
        val maxX = b.maxX - margin + 1.0
        val minZ = b.minZ + margin
        val maxZ = b.maxZ - margin + 1.0
        if (player.x !in minX..maxX || player.z !in minZ..maxZ) {
            val cx = player.x.coerceIn(minX, maxX)
            val cz = player.z.coerceIn(minZ, maxZ)
            val floorY = TutorialMap.surfaceY(cx.toInt() - session.originX, cz.toInt()).toDouble()
            val cy = player.y.coerceAtLeast(floorY)
            MatchRoster.teleport(player, level, cx, cy, cz, player.yRot)
        }
    }

    // ---- Death & respawn (NO progress reset, allows Wrecker "堆命"!) ----

    fun onBeforeDeath(player: ServerPlayer) {
        val session = sessionOf(player.uuid) ?: return
        // Save full loadout & clear inventory so nothing drops on the ground in tutorial.
        val main = List(player.inventory.containerSize) { slot ->
            val stack = player.inventory.getItem(slot).copy()
            player.inventory.setItem(slot, ItemStack.EMPTY)
            stack
        }
        val armor = LinkedHashMap<EquipmentSlot, ItemStack>()
        for (slot in listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            armor[slot] = player.getItemBySlot(slot).copy()
            player.setItemSlot(slot, ItemStack.EMPTY)
        }
        val offhand = player.offhandItem.copy()
        player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY)
        player.containerMenu.carried = ItemStack.EMPTY
        session.deathStash[player.uuid] = SavedLoadout(main, armor, offhand)
    }

    fun onAfterRespawn(player: ServerPlayer): Boolean {
        val session = sessionOf(player.uuid) ?: return false
        val server = player.level().server
        val level = server.getLevel(MatchRules.TUTORIAL_DIMENSION) ?: return false
        player.removeAllEffects()
        player.clearFire()
        val checkpoint = session.checkpointPos()
        MatchRoster.teleport(player, level, checkpoint.x + 0.5, checkpoint.y.toDouble(), checkpoint.z + 0.5, player.yRot)
        player.setGameMode(GameType.SPECTATOR)
        session.respawnAt[player.uuid] = server.tickCount + TUTORIAL_RESPAWN_TICKS
        player.showTitle(
            Component.literal("复活倒计时 ${TUTORIAL_RESPAWN_TICKS / MatchRules.TICKS_PER_SECOND}").withStyle(ChatFormatting.YELLOW),
            Component.literal("教程进度与建筑状态已保留").withStyle(ChatFormatting.GRAY),
            fadeIn = 0,
            stay = 25,
            fadeOut = 0,
        )
        return true
    }

    private fun tickRespawns(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        for (id in session.respawnAt.keys.toList()) {
            val targetTick = session.respawnAt[id] ?: continue
            val player = server.playerList.getPlayer(id) ?: continue
            val left = targetTick - server.tickCount
            if (left > 0) {
                if (left % MatchRules.TICKS_PER_SECOND == 0) {
                    player.showTitle(
                        Component.literal("复活倒计时 ${left / MatchRules.TICKS_PER_SECOND}").withStyle(ChatFormatting.YELLOW),
                        Component.literal("教程进度与建筑状态已保留").withStyle(ChatFormatting.GRAY),
                        fadeIn = 0,
                        stay = 25,
                        fadeOut = 0,
                    )
                }
                continue
            }
            session.respawnAt.remove(id)
            player.clearTitle()
            player.health = player.maxHealth
            player.removeAllEffects()
            player.clearFire()
            player.setGameMode(GameType.SURVIVAL)
            val checkpoint = session.checkpointPos()
            MatchRoster.teleport(player, level, checkpoint.x + 0.5, checkpoint.y.toDouble(), checkpoint.z + 0.5, player.yRot)
            val stash = session.deathStash.remove(id)
            if (stash != null) {
                for (slot in stash.main.indices) {
                    if (slot < player.inventory.containerSize && !stash.main[slot].isEmpty) {
                        player.inventory.setItem(slot, stash.main[slot])
                    }
                }
                for ((slot, stack) in stash.armor) {
                    if (!stack.isEmpty) player.setItemSlot(slot, stack)
                }
                if (!stash.offhand.isEmpty) player.setItemSlot(EquipmentSlot.OFFHAND, stash.offhand)
            }
            syncItems(player)
        }
    }

    fun onJoin(player: ServerPlayer): Boolean {
        val session = sessionOf(player.uuid)
        if (session != null) {
            session.offlineSince.remove(player.uuid)
            session.bossBar.addPlayer(player)
            syncItems(player)
            return true
        }
        if (isTutorialWorld(player.level())) {
            // Fabric's JOIN event fires before PlayerList adds the player to the source world.
            pendingLobbyReturns.add(player.uuid)
            return true
        }
        return false
    }

    fun onDisconnect(player: ServerPlayer) {
        pendingLobbyReturns.remove(player.uuid)
        val session = sessionOf(player.uuid) ?: return
        session.bossBar.removePlayer(player)
        session.offlineSince[player.uuid] = player.level().server.overworld().gameTime
    }

    private fun flushLobbyReturns(server: MinecraftServer) {
        if (pendingLobbyReturns.isEmpty()) return
        val pending = pendingLobbyReturns.toList()
        pendingLobbyReturns.clear()
        for (id in pending) {
            val player = server.playerList.getPlayer(id) ?: continue
            if (isTutorialWorld(player.level()) && sessionOf(id) == null) leave(player)
        }
    }

    // ---- Skill & Item Sync ----

    fun useSkill(player: ServerPlayer, stack: ItemStack, context: UseOnContext?): InteractionResult {
        val session = sessionOf(player.uuid) ?: return InteractionResult.PASS
        val member = session.memberStates[player.uuid] ?: return InteractionResult.PASS
        val now = player.level().server.overworld().gameTime
        val cast = Classes.useSkill(
            member.classLocked,
            member.classId,
            member.skillReadyAt,
            session.isFighting() && player.isAlive && !player.isSpectator,
            now,
            player,
            stack,
            context,
        ) ?: return InteractionResult.PASS
        when {
            cast.readyAt != null -> {
                member.skillReadyAt = cast.readyAt
                Classes.applyEffect(player, member.classId)
                SkillCooldownDisplay.used(player, member, now)
                TutorialDirector.onSkillUsed(player.level().server, session, player, member.classId)
            }
            cast.cooldownSeconds > 0 -> SkillCooldownDisplay.warn(player, member, now, cast.cooldownSeconds)
            cast.message != null -> SkillCooldownDisplay.failed(player, member, now, cast.message)
        }
        return InteractionResult.SUCCESS
    }

    fun syncItems(player: ServerPlayer) {
        val session = sessionOf(player.uuid) ?: return
        // Strip Lobby Terminal if present.
        stripMatching(player) { MatchMenuItem.isMenu(it) }
        if (session.step == TutorialStep.WAITING_READY) {
            stripMatching(player) { PortableTerminalItem.isTerminal(it) || SkillItem.isSkill(it) }
            ensureBound(player, { TutorialReadyItem.isReadyItem(it) }) { ItemStack(ModItems.TUTORIAL_READY) }
            ensureBound(player, { ReturnLobbyItem.isReturn(it) }) { exitItem() }
            return
        }
        stripMatching(player) { TutorialReadyItem.isReadyItem(it) }
        ensureBound(player, { PortableTerminalItem.isTerminal(it) }) { ItemStack(ModItems.TERMINAL) }
        ensureBound(player, { ReturnLobbyItem.isReturn(it) }) { exitItem() }
        val member = session.memberStates[player.uuid]
        if (member != null && !player.isSpectator) {
            val wantedSkill = Classes.spec(member.classId).item()
            stripMatching(player) { SkillItem.isSkill(it) && !it.`is`(wantedSkill) }
            ensureBound(player, { it.`is`(wantedSkill) }) { ItemStack(wantedSkill) }
        }
    }

    private fun exitItem(): ItemStack = ItemStack(ModItems.RETURN_LOBBY).apply {
        set(DataComponents.CUSTOM_NAME, Component.literal("退出教程").withStyle { it.withItalic(false).withColor(ChatFormatting.WHITE) })
        set(DataComponents.LORE, ItemLore(listOf(Component.literal("右键或点击返回大厅").withStyle { it.withItalic(false).withColor(ChatFormatting.GRAY) })))
    }

    private fun ensureBound(player: ServerPlayer, matches: (ItemStack) -> Boolean, factory: () -> ItemStack) {
        if (!BoundItems.holds(player, matches)) {
            BoundItems.offerToMain(player, factory())
        }
    }

    private fun stripMatching(player: ServerPlayer, matches: (ItemStack) -> Boolean) {
        val inv = player.inventory
        for (slot in 0 until inv.containerSize) {
            if (matches(inv.getItem(slot))) inv.setItem(slot, ItemStack.EMPTY)
        }
        if (matches(player.offhandItem)) player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY)
        if (matches(player.containerMenu.carried)) player.containerMenu.carried = ItemStack.EMPTY
    }

    private fun updateWaitingActionBar(server: MinecraftServer, session: TutorialSession) {
        val online = session.onlinePlayers(server)
        val ready = online.count { it.uuid in session.readyMembers }
        val text = Component.literal("已准备 $ready/${online.size} · 右键「准备开始教程」开局").withStyle(ChatFormatting.AQUA)
        for (player in online) player.showActionBar(text)
    }

    private fun ensureSlotTeams(server: MinecraftServer, session: TutorialSession) {
        val board = server.scoreboard
        fun setup(name: String, color: ChatFormatting) {
            val existing = board.getPlayerTeam(name)
            val team = existing ?: board.addPlayerTeam(name)
            team.color = color
            team.setAllowFriendlyFire(false)
        }
        setup(session.redTeam, ChatFormatting.RED)
        setup(session.blueTeam, ChatFormatting.BLUE)
    }

    private fun removeSlotTeams(server: MinecraftServer, session: TutorialSession) {
        val board = server.scoreboard
        board.getPlayerTeam(session.redTeam)?.let { board.removePlayerTeam(it) }
        board.getPlayerTeam(session.blueTeam)?.let { board.removePlayerTeam(it) }
    }

    // ---- Director Hook Bridges ----

    fun onBuildingUpgraded(player: ServerPlayer, site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBuildingUpgraded(level.server, level, session, site)
    }

    fun onBuildingPlaced(player: ServerPlayer, site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBuildingPlaced(level.server, level, session, player, site)
    }

    fun onBarracksProduced(site: SiteCoreBlockEntity, definition: MonsterDefinition, spawned: List<net.minecraft.world.entity.LivingEntity>) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBarracksProduced(level.server, level, session, site, definition, spawned)
    }

    fun onBarracksSelectMonster(player: ServerPlayer, site: SiteCoreBlockEntity, monster: MonsterDefinition) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBarracksSelectMonster(level.server, session, player, site, monster)
    }

    fun onBarracksTick(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBarracksTick(session, site)
    }

    fun onOreMined(player: ServerPlayer) {
        val level = player.level()
        if (!isTutorialWorld(level)) return
        val session = sessionOf(player.uuid) ?: return
        TutorialDirector.onOreMined(level.server, session, player)
    }

    fun onMinerDelivered(level: ServerLevel, team: String, delivered: Int) {
        if (!isTutorialWorld(level) || delivered <= 0) return
        val session = sessionByTeam(team) ?: return
        if (team != session.redTeam) return
        TutorialDirector.onMinerDelivered(level.server, session, delivered)
    }

    fun onReactorCaptureStart(site: SiteCoreBlockEntity, villager: SummonedVillager) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onReactorCaptureStart(level.server, level, session, site, villager)
    }

    fun onReactorCaptured(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onReactorCaptured(level.server, level, session, site)
    }

    fun onModuleInstalled(site: SiteCoreBlockEntity, slot: ModuleSlot) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onModuleInstalled(level.server, level, session, site, slot)
    }

    fun onBuildingDestroyed(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!isTutorialWorld(level)) return
        val session = sessionAt(site.blockPos) ?: return
        TutorialDirector.onBuildingDestroyed(level.server, level, session, site)
    }

    fun onBaseFallen(level: ServerLevel, team: String) {
        val session = sessionByTeam(team) ?: return
        TutorialDirector.onBaseFallen(level.server, level, session, team)
    }
}
