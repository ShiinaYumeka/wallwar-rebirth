package shina.wallwarRebirth.building

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.showActionBar
import java.util.UUID

internal object BuildingDeployment {
    private const val MOVE_EPSILON_SQUARED = 1.0e-8

    private class Job(
        val player: ServerPlayer,
        val clicked: BlockPos,
        val hand: InteractionHand,
        val stack: ItemStack,
        val buildingName: String,
        val durationTicks: Int,
        val finish: () -> Boolean,
    ) {
        val level: ServerLevel = player.level()
        val team = player.team?.name
        val origin: Vec3 = player.position()
        val finishAt = level.gameTime + durationTicks
    }

    private val jobs = HashMap<UUID, Job>()

    fun pending(player: ServerPlayer): Boolean = jobs.containsKey(player.uuid)

    fun start(
        player: ServerPlayer,
        clicked: BlockPos,
        hand: InteractionHand,
        stack: ItemStack,
        buildingName: String,
        durationTicks: Int = MatchRules.BUILDING_DEPLOYMENT_TICKS,
        finish: () -> Boolean,
    ) {
        if (pending(player)) return
        val job = Job(player, clicked.immutable(), hand, stack, buildingName, durationTicks, finish)
        jobs[player.uuid] = job
        progress(job, durationTicks.toLong())
    }

    fun tick(server: MinecraftServer) {
        val active = jobs.values.iterator()
        val completed = ArrayList<Job>()
        while (active.hasNext()) {
            val job = active.next()
            val player = job.player
            if (server.playerList.getPlayer(player.uuid) !== player) {
                active.remove()
                continue
            }
            val reason = interruption(job)
            if (reason != null) {
                active.remove()
                cancelled(player, reason)
                continue
            }
            val remaining = job.finishAt - job.level.gameTime
            if (remaining <= 0) {
                active.remove()
                completed.add(job)
            } else if (remaining % 2L == 0L) {
                progress(job, remaining)
            }
        }
        for (job in completed) {
            val reason = interruption(job)
            if (reason != null) {
                cancelled(job.player, reason)
            } else if (job.finish()) {
                job.player.showActionBar(Component.literal("${job.buildingName}部署完成").withStyle(ChatFormatting.GREEN))
            }
        }
    }

    private fun interruption(job: Job): String? {
        val player = job.player
        return when {
            player.level() !== job.level || !player.isAlive || player.isSpectator ||
                player.team?.name != job.team || !Match.isFighting(player) -> "当前无法继续部署"
            player.position().distanceToSqr(job.origin) > MOVE_EPSILON_SQUARED -> "移动打断部署"
            player.getItemInHand(job.hand) !== job.stack || job.stack.isEmpty -> "换手或移走核心打断部署"
            !player.isWithinBlockInteractionRange(job.clicked, 0.0) -> "已离开部署位置"
            else -> null
        }
    }

    fun hurt(player: ServerPlayer) {
        if (jobs.remove(player.uuid) != null) cancelled(player, "受伤打断部署")
    }

    fun disconnect(player: ServerPlayer) {
        jobs.remove(player.uuid)
    }

    fun clear(level: ServerLevel) {
        jobs.values.removeIf { it.level === level }
    }

    fun clear() = jobs.clear()

    private fun progress(job: Job, remaining: Long) {
        val tenths = (remaining * 10L + MatchRules.TICKS_PER_SECOND - 1L) / MatchRules.TICKS_PER_SECOND
        val timeText = "${tenths / 10}.${tenths % 10}"
        val (suffix, color) = when {
            job.durationTicks < MatchRules.BUILDING_DEPLOYMENT_TICKS -> "（我方占优）" to ChatFormatting.AQUA
            job.durationTicks > MatchRules.BUILDING_DEPLOYMENT_TICKS -> "（敌方占优）" to ChatFormatting.GOLD
            else -> "" to ChatFormatting.YELLOW
        }
        job.player.showActionBar(Component.literal("部署${job.buildingName} · 剩余 $timeText 秒$suffix").withStyle(color))
    }

    private fun cancelled(player: ServerPlayer, reason: String) {
        player.showActionBar(Component.literal(reason).withStyle(ChatFormatting.RED))
    }
}
