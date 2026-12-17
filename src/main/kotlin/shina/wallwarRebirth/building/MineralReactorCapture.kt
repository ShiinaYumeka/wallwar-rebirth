package shina.wallwarRebirth.building

import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.BridgeRepair
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPlacement
import shina.wallwarRebirth.monster.MonsterRules
import shina.wallwarRebirth.monster.SummonedEscape
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonPathBudget
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.tutorial.TutorialManager
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showTitle
import java.util.UUID

object MineralReactorCapture {
    private const val REACH = MatchRules.MINERAL_REACTOR_CAPTURE_RANGE
    private const val REACH_SQR = REACH * REACH
    private const val STUCK_TICKS = 10 * MatchRules.TICKS_PER_SECOND
    private const val DROP_REPATH_DISTANCE = 1.5

    private data class Job(
        val dimension: ResourceKey<Level>,
        val pos: BlockPos,
        val villagerId: UUID,
        val playerId: UUID,
        val team: String,
        val treasureCapture: Boolean,
        var lastPosition: Vec3,
        var lastProgressAt: Int,
    ) {
        val escape = SummonedEscape.Memory()
        var nextPathAt = lastProgressAt
        var lastGroundY = lastPosition.y
    }

    private val jobs = HashMap<UUID, Job>()

    fun openRefusal(player: ServerPlayer): String? {
        val team = player.team?.name ?: ""
        if (team.isEmpty()) return "先加入队伍"
        return null
    }

    fun canOccupy(site: SiteCoreBlockEntity, player: ServerPlayer): Boolean {
        val team = player.team?.name ?: ""
        val world = site.level as? ServerLevel ?: return false
        return team.isNotEmpty() && team != site.team && player.level() === world &&
            MatchPlacement.insideTeamMap(world, team, site.blockPos) && AgricultureWork.active(world, site.blockPos)
    }

    fun isBusy(villager: SummonedVillager): Boolean = villager.uuid in jobs

    fun pauseWhileRetreating(villager: SummonedVillager) {
        val job = jobs[villager.uuid] ?: return
        job.lastPosition = villager.position()
        job.lastProgressAt = villager.tickCount
        job.nextPathAt = villager.tickCount
    }

    fun cancelFor(villager: SummonedVillager) {
        val job = jobs.remove(villager.uuid) ?: return
        villager.navigation.stop()
        val world = villager.level() as? ServerLevel
        val player = world?.server?.playerList?.getPlayer(job.playerId)
        player?.sendSystemMessage(Component.literal("已取消矿物反应堆占领指派"))
    }

    fun tryAssign(site: SiteCoreBlockEntity, player: ServerPlayer, villager: SummonedVillager): Pair<Boolean, String> =
        start(site, player, villager)

    fun tryStart(site: SiteCoreBlockEntity, player: ServerPlayer): String = start(site, player, null).second

    private fun start(
        site: SiteCoreBlockEntity,
        player: ServerPlayer,
        selected: SummonedVillager?,
    ): Pair<Boolean, String> {
        val team = player.team?.name ?: return false to "先加入队伍"
        if (site.buildingId != Buildings.MINERAL_REACTOR.id) return false to "不是矿物反应堆"
        val world = site.level as? ServerLevel ?: return false to "这个位置不能占领"
        if (site.health <= 0 || site.isRemoved || world.getBlockEntity(site.blockPos) !== site) {
            return false to "这座反应堆已经不在了"
        }
        if (team == site.team) return false to "已经是本队的反应堆"
        if (!Match.isFighting(world)) return false to "只有战斗阶段可以占领"
        if (!player.isAlive || player.isSpectator || !canOccupy(site, player)) return false to "这个位置不能占领"
        val occupied = jobs.values.any {
            it.pos == site.blockPos && it.team == team && it.villagerId != selected?.uuid && stillValid(world, site, it)
        }
        if (occupied) return false to "已经有其他无职业村民正在前往占领该反应堆"
        val villager = selected ?: nearestUnemployed(world, site, team)
        if (villager == null) {
            player.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
            return false to "没有无职业村民"
        }
        if (!villager.isAlive || villager.isRemoved || villager.level() !== world || villager.summonedTeam != team) {
            return false to "该村民当前不可用"
        }
        if (!villager.unemployed()) return false to "仅无职业唤灵·村民可以占领矿物反应堆"
        if (BridgeRepair.isBusy(villager)) return false to "该村民正在修桥，请先取消指派"
        if (!insideMap(villager)) return false to "该村民不在地图范围内"
        villager.mind.finishCall()
        villager.assignedFarm = null
        villager.workCrop = null
        if (villager.mind.following()) villager.mind.applyCommand(player, follow = false)
        villager.longTravel.reset()
        val treasureCapture = Classes.hasProfession(player, Classes.TREASURE)
        val job = Job(
            world.dimension(), site.blockPos.immutable(), villager.uuid, player.uuid, team,
            treasureCapture, villager.position(), villager.tickCount,
        )
        jobs[villager.uuid] = job
        if (arrived(villager, job.pos)) {
            capture(world, site, job, villager)
            return true to "已占领矿物反应堆"
        }
        villager.navigation.stop()
        Ports.gameplayEvents.onReactorCaptureStart(site, villager)
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return true to "已指派该村民前往占领矿物反应堆（距此约 $dist 格）"
    }

    internal fun clear(level: ServerLevel) {
        jobs.values.removeIf { it.dimension == level.dimension() }
    }

    fun redirect(mob: SummonedVillager, level: ServerLevel): Boolean {
        val job = jobOf(mob) ?: return false
        val site = SiteCores.find(level, job.pos)
        if (site == null || !stillValid(level, site, job, mob)) {
            cancel(job, mob, "未能到达，占领中断")
            return false
        }
        if (arrived(mob, job.pos)) {
            capture(level, site, job, mob)
            return true
        }
        val now = mob.tickCount
        val navigation = mob.navigation
        val grounded = mob.onGround()
        if (grounded) {
            if (job.lastGroundY - mob.y >= DROP_REPATH_DISTANCE) {
                navigation.stop()
                job.lastPosition = mob.position()
                job.lastProgressAt = now
                job.nextPathAt = now
                job.escape.pillarFloor = Int.MIN_VALUE
            }
            job.lastGroundY = mob.y
        }
        if (navigation.isInProgress && (grounded || mob.isInWater)) {
            val step = mob.position().subtract(job.lastPosition)
            val minStep = MatchRules.ESCAPE_STUCK_DISTANCE
            if (step.lengthSqr() >= minStep * minStep) {
                job.lastPosition = mob.position()
                job.lastProgressAt = now
                if (step.horizontalDistanceSqr() >= minStep * minStep) {
                    job.escape.pillarFloor = Int.MIN_VALUE
                }
            }
        }
        val idle = now - job.lastProgressAt
        val stillTrying = idle < STUCK_TICKS
        when (SummonedEscape.pillarFromPit(mob, level, job.escape, stillTrying && idle >= MatchRules.ESCAPE_STUCK_TICKS)) {
            SummonedEscape.PillarStep.PLACED -> {
                job.lastPosition = mob.position()
                job.lastProgressAt = now
                job.nextPathAt = now
                return true
            }
            SummonedEscape.PillarStep.WORKING -> return true
            SummonedEscape.PillarStep.NONE -> Unit
        }
        if (!grounded && !mob.isInWater) return true
        if (!stillTrying) {
            cancel(job, mob, "未能到达，占领中断")
            return false
        }
        if (navigation.isInProgress && idle < MatchRules.ESCAPE_STUCK_TICKS) return true
        if (now < job.nextPathAt) return true
        SummonPathBudget.request(mob, job, urgent = true) {
            if (jobs[job.villagerId] !== job) return@request
            job.nextPathAt = now + MonsterRules.REPATH_TICKS + (mob.id and 3)
            navigation.stop()
            val path = approachPath(mob, level, job.pos)
            if (path != null && path.nodeCount >= 2) navigation.moveTo(path, MatchRules.VILLAGER_WALK_SPEED)
        }
        return true
    }

    fun tickSite(site: SiteCoreBlockEntity, level: ServerLevel) {
        val here = jobs.values.filter { it.dimension == level.dimension() && it.pos == site.blockPos }
        for (job in here) {
            val villager = level.getEntity(job.villagerId) as? SummonedVillager
            if (villager == null || !stillValid(level, site, job, villager)) {
                cancel(job, villager, "未能到达，占领中断")
            }
        }
    }

    private fun arrived(villager: SummonedVillager, pos: BlockPos): Boolean =
        villager.onGround() && villager.position().distanceToSqr(Vec3.atCenterOf(pos)) <= REACH_SQR

    private fun approachPath(mob: SummonedVillager, level: ServerLevel, pos: BlockPos): Path? {
        ArenaBridges.waypoint(level, mob.blockPosition(), pos)?.let { bank ->
            val stand = StandingTargets.at(level, mob, bank) ?: bank
            return mob.navigation.createPath(stand, 1) ?: StandingTargets.approach(level, mob, bank, 2.5)
        }
        val center = Vec3.atCenterOf(pos)
        if (mob.position().distanceToSqr(center) > 26.0 * 26.0) {
            val origin = mob.position()
            val delta = center.subtract(origin).multiply(1.0, 0.0, 1.0)
            val horiz = delta.horizontalDistance()
            if (horiz >= 1.0) {
                val forward = delta.scale(1.0 / horiz)
                val waypoints = LinkedHashSet<BlockPos>()
                for (step in doubleArrayOf(22.0, 16.0, 10.0)) {
                    val dist = minOf(step, horiz)
                    for (angle in floatArrayOf(0f, 0.35f, -0.35f, 0.7f, -0.7f)) {
                        val candidate = origin.add(forward.yRot(angle).scale(dist))
                        val feet = StandingTargets.at(level, mob, BlockPos.containing(candidate)) ?: continue
                        if (Vec3.atBottomCenterOf(feet).distanceToSqr(origin) >= 9.0) waypoints.add(feet)
                    }
                    if (waypoints.isNotEmpty()) break
                }
                if (waypoints.isNotEmpty()) {
                    mob.navigation.createPath(waypoints, 0)?.let { return it }
                }
            }
        }
        val radius = REACH.toInt()
        val targets = HashSet<BlockPos>()
        val box = mob.boundingBox
        val min = pos.offset(-radius, -radius, -radius)
        val max = pos.offset(radius, radius + 1, radius)
        for (feet in BlockPos.betweenClosed(min, max)) {
            val stand = Vec3.atBottomCenterOf(feet)
            if (stand.distanceToSqr(center) > REACH_SQR) continue
            if (!level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(feet.x), SectionPos.blockToSectionCoord(feet.z))) continue
            val floor = feet.below()
            if (level.getBlockState(floor).getCollisionShape(level, floor).isEmpty) continue
            if (level.getBlockCollisions(mob, box.move(stand.subtract(mob.position()))).iterator().hasNext()) continue
            targets.add(feet.immutable())
        }
        return if (targets.isEmpty()) null else mob.navigation.createPath(targets, 0)
    }

    private fun capture(level: ServerLevel, site: SiteCoreBlockEntity, job: Job, villager: SummonedVillager) {
        if (jobs.remove(job.villagerId) !== job) return
        villager.navigation.stop()
        villager.discard()
        site.dropInstalledModules()
        site.team = job.team
        site.treasureReactor = job.treasureCapture
        site.refreshTeamAppearance(level, Buildings.MINERAL_REACTOR)
        site.mineralAges.clear()
        site.healAge = 0
        site.setChanged()
        val player = level.server.playerList.getPlayer(job.playerId)
        player?.sendSystemMessage(Component.literal("已占领矿物反应堆"))
        announceCapture(level, site.blockPos, job.team)
        Ports.gameplayEvents.onReactorCaptured(site)
    }

    private fun announceCapture(level: ServerLevel, pos: BlockPos, team: String) {
        val color = level.server.scoreboard.getPlayerTeam(team)?.color ?: ChatFormatting.WHITE
        val displayTeam = TutorialManager.displayTeamName(team)
        val title = Component.literal("${displayTeam}已占领").withStyle(color)
        val recipients = if (TutorialManager.isTutorialWorld(level)) {
            TutorialManager.sessionAt(pos)?.onlinePlayers(level.server).orEmpty()
        } else {
            level.players()
        }
        for (viewer in recipients) {
            val location = captureLocation(pos, viewer.team?.name)
            viewer.showTitle(title, Component.literal("${location}矿物反应堆"))
        }
    }

    private fun captureLocation(pos: BlockPos, viewerTeam: String?): String {
        if (viewerTeam != null && TutorialManager.isTutorialTeam(viewerTeam)) {
            val session = TutorialManager.sessionAt(pos) ?: return ""
            val origin = if (viewerTeam == session.blueTeam) session.blueBasePos else session.redBasePos
            val other = if (viewerTeam == session.blueTeam) session.redBasePos else session.blueBasePos
            val left = (other.z - origin.z).toLong() * (pos.x - origin.x) -
                (other.x - origin.x).toLong() * (pos.z - origin.z)
            val side = when {
                left > 0 -> "左侧"
                left < 0 -> "右侧"
                else -> return ""
            }
            return "己方基地${side}的"
        }
        val blue = viewerTeam == WallwarTeams.BLUE
        val origin = if (blue) Match.blueBase else Match.redBase
        val other = if (blue) Match.redBase else Match.blueBase
        // Facing the other base, the left vector in Minecraft's XZ plane is (dz, -dx).
        val left = (other.z - origin.z).toLong() * (pos.x - origin.x) -
            (other.x - origin.x).toLong() * (pos.z - origin.z)
        val side = when {
            left > 0 -> "左侧"
            left < 0 -> "右侧"
            else -> return ""
        }
        val base = if (blue || viewerTeam == WallwarTeams.RED) "己方基地" else "红队基地"
        return "$base${side}的"
    }

    private fun cancel(job: Job, villager: SummonedVillager?, message: String) {
        if (jobs.remove(job.villagerId) !== job) return
        villager?.navigation?.stop()
        val world = villager?.level() as? ServerLevel
        val player = world?.server?.playerList?.getPlayer(job.playerId)
        player?.sendSystemMessage(Component.literal(message))
    }

    private fun stillValid(level: ServerLevel, site: SiteCoreBlockEntity, job: Job, mob: SummonedVillager? = null): Boolean {
        if (job.dimension != level.dimension() || !AgricultureWork.active(level, site.blockPos)) return false
        if (!MatchPlacement.insideTeamMap(level, job.team, site.blockPos)) return false
        if (site.isRemoved || site.health <= 0 || site.buildingId != Buildings.MINERAL_REACTOR.id) return false
        if (site.team == job.team) return false
        val villager = mob ?: level.getEntity(job.villagerId) as? SummonedVillager ?: return false
        if (!villager.isAlive || villager.isRemoved) return false
        if (!villager.unemployed()) return false
        if (villager.summonedTeam != job.team) return false
        return insideMap(villager)
    }

    private fun insideMap(villager: SummonedVillager): Boolean =
        MatchPlacement.insideTeamMap(villager.level(), villager.summonedTeam, villager.blockPosition())

    private fun jobOf(mob: SummonedVillager): Job? = jobs[mob.uuid]

    private fun nearestUnemployed(world: ServerLevel, site: SiteCoreBlockEntity, team: String): SummonedVillager? {
        val origin = Vec3.atCenterOf(site.blockPos)
        return SummonedUnits.all().filterIsInstance<SummonedVillager>().filter { villager ->
            villager.isAlive &&
                !villager.isRemoved &&
                villager.level() === world &&
                villager.unemployed() &&
                villager.summonedTeam == team &&
                !villager.mind.called() &&
                villager.uuid !in jobs && !BridgeRepair.isBusy(villager) &&
                insideMap(villager)
        }.minByOrNull { it.position().distanceToSqr(origin) }
    }
}
