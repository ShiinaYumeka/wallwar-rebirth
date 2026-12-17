package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import shina.wallwarRebirth.building.MineralReactorCapture
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import java.util.UUID

internal object BridgeRepair {
    private class Job(val bridge: ArenaBridge, val head: BlockPos, val requester: UUID, val mob: SummonedVillager) {
        val team = mob.summonedTeam
        var progress = mob.position()
        var lastMove = mob.tickCount
    }

    private val jobs = mutableMapOf<UUID, Job>()
    fun isBusy(mob: SummonedVillager) = mob.uuid in jobs

    private fun available(mob: SummonedVillager, level: ServerLevel, team: String) =
        mob.isAlive && mob.level() === level && mob.summonedTeam == team && mob.unemployed() &&
            !isBusy(mob) && !mob.mind.called() && !MineralReactorCapture.isBusy(mob)

    fun tryAssign(bridge: ArenaBridge, player: ServerPlayer, selected: SummonedVillager?, start: BlockPos? = null): Pair<Boolean, String> {
        val level = player.level()
        val team = player.team?.name
        if (!ArenaBridges.hasBridges(level) || !Match.isFight() || player.isSpectator || !player.isAlive ||
            team.isNullOrEmpty() || Match.member(player.uuid)?.team != team) return false to "仅参战玩家可修桥"
        if (bridge !in ArenaBridges.broken(level)) return false to "桥梁无需修复"
        if (selected != null && !selected.unemployed()) return false to "仅无职业唤灵·村民可修复桥梁"
        prune(level)
        if (jobs.values.any { it.bridge === bridge && it.team == team }) return false to "本队已有村民前往修桥"
        val head = start ?: selected?.let { ArenaBridges.repairHead(bridge, it.blockPosition()) }
            ?: return false to "请选择桥头或村民"
        if (head !in bridge.span.heads) return false to "桥头无效"
        val mob = selected ?: SummonedUnits.all().filterIsInstance<SummonedVillager>()
            .filter { available(it, level, team) && ArenaRuntime.reachable(level, it.blockPosition(), head) }
            .minByOrNull { head.distToCenterSqr(it.position()) }
            ?: return false to "没有空闲的无职业村民"
        if (!available(mob, level, team)) return false to "村民已有任务或不可用"
        if (!ArenaRuntime.reachable(level, mob.blockPosition(), head)) return false to "村民无法抵达该桥头"
        if (mob.mind.following()) mob.mind.applyCommand(player, follow = false)
        mob.longTravel.reset()
        mob.navigation.stop()
        jobs[mob.uuid] = Job(bridge, head, player.uuid, mob)
        return true to "已派村民前往${bridge.span.name}，修复后将消耗该村民"
    }

    fun pauseWhileRetreating(mob: SummonedVillager) {
        val job = jobs[mob.uuid] ?: return
        job.progress = mob.position()
        job.lastMove = mob.tickCount
    }

    fun redirect(mob: SummonedVillager, level: ServerLevel): Boolean {
        val job = jobs[mob.uuid] ?: return false
        if (!valid(job, level)) {
            cancelFor(mob)
            return false
        }
        val range = MatchRules.BRIDGE_REPAIR_RANGE
        if (mob.onGround() && job.head.distToCenterSqr(mob.position()) <= range * range) {
            jobs.remove(mob.uuid)
            jobs.values.filter { it.bridge === job.bridge }.forEach { cancelFor(it.mob, "该桥梁已被修复") }
            mob.discard()
            ArenaBridges.repair(level, job.bridge, job.team)
            return true
        }
        if (mob.position().distanceToSqr(job.progress) > 1.0) pauseWhileRetreating(mob)
        if (mob.tickCount - job.lastMove > 20 * MatchRules.TICKS_PER_SECOND || mob.longTravel.isStalled(job, 12)) {
            cancelFor(mob, "通往${job.bridge.span.name}的道路受阻，修复中断")
            return false
        }
        mob.longTravel.travelTo(job, level, job.head, range, MatchRules.VILLAGER_WALK_SPEED) {
            mob.onGround() && job.head.distToCenterSqr(mob.position()) <= range * range
        }
        return true
    }

    private fun valid(job: Job, level: ServerLevel) =
        Match.isFight() && ArenaBridges.hasBridges(level) && job.bridge.broken && job.mob.level() === level &&
            job.mob.isAlive && job.mob.unemployed() && job.mob.summonedTeam == job.team &&
            !job.mob.mind.following() && !job.mob.mind.called()

    fun cancelFor(mob: SummonedVillager, message: String = "已取消修桥指派") {
        val job = jobs.remove(mob.uuid) ?: return
        mob.longTravel.reset()
        val level = mob.level() as? ServerLevel ?: return
        level.server.playerList.getPlayer(job.requester)?.sendSystemMessage(Component.literal(message))
    }

    fun prune(level: ServerLevel) {
        jobs.values.filterNot { valid(it, level) }.forEach { cancelFor(it.mob) }
    }

    fun clear() {
        jobs.values.forEach { it.mob.longTravel.reset() }
        jobs.clear()
    }
}
