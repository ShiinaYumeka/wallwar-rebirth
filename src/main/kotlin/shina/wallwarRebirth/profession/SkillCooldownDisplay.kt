package shina.wallwarRebirth.profession

import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.util.showTitle
import java.util.UUID

internal object SkillCooldownDisplay {
    private const val REFRESH_TICKS = 10L
    private const val FAILURE_TICKS = 35L
    private const val WARNING_INTERVAL = 10L

    private class View {
        var refreshedAt: Long? = null
        var warnedAt: Long? = null
        var failure: Component? = null
        var failureUntil = 0L
    }

    private val views = HashMap<UUID, View>()

    fun secondsLeft(readyAt: Long, now: Long): Long =
        Math.ceilDiv((readyAt - now).coerceAtLeast(0), MatchRules.TICKS_PER_SECOND.toLong())

    fun tick(server: MinecraftServer) {
        if (!Match.isFight() && !shina.wallwarRebirth.tutorial.TutorialManager.hasActiveFight()) {
            views.clear()
            return
        }
        val now = server.overworld().gameTime
        for (player in server.playerList.players) {
            val member = Match.member(player.uuid)
            if (member == null || !holdingSkill(player, member)) {
                if (views.remove(player.uuid)?.refreshedAt != null && Match.isGamePlayer(player) && !player.isSpectator) {
                    player.showActionBar(Component.empty())
                }
                continue
            }
            val view = views.getOrPut(player.uuid) { View() }
            val refreshed = view.refreshedAt
            if (refreshed == null || now - refreshed >= REFRESH_TICKS) show(player, member, now, view)
        }
    }

    fun used(player: ServerPlayer, member: Match.Member, now: Long) {
        val view = views.getOrPut(player.uuid) { View() }
        view.failure = null
        show(player, member, now, view)
    }

    fun failed(player: ServerPlayer, member: Match.Member, now: Long, message: String) {
        val hint = Component.literal(message).withStyle(ChatFormatting.RED)
        if (!Match.isFighting(player) || !holdingSkill(player, member)) {
            player.showActionBar(hint)
            return
        }
        val view = views.getOrPut(player.uuid) { View() }
        view.failure = hint
        view.failureUntil = now + FAILURE_TICKS
        show(player, member, now, view)
    }

    fun warn(player: ServerPlayer, member: Match.Member, now: Long, seconds: Long) {
        val view = views.getOrPut(player.uuid) { View() }
        val warned = view.warnedAt
        if (warned != null && now - warned < WARNING_INTERVAL) return
        view.warnedAt = now
        player.showTitle(
            skillName(member), Component.literal("冷却剩余 ${seconds}秒").withStyle(ChatFormatting.RED),
            fadeIn = 0, stay = 20, fadeOut = 5,
        )
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.UI, 0.6f, 0.85f)
    }

    fun disconnect(player: ServerPlayer) {
        views.remove(player.uuid)
    }

    private fun holdingSkill(player: ServerPlayer, member: Match.Member): Boolean {
        if (!member.classLocked || !player.isAlive || player.isSpectator || !Match.isGamePlayer(player)) return false
        val item = Classes.spec(member.classId).item()
        return player.mainHandItem.`is`(item) || player.offhandItem.`is`(item)
    }

    private fun skillName(member: Match.Member): Component {
        val spec = Classes.spec(member.classId)
        return spec.item().components()[DataComponents.CUSTOM_NAME] ?: Component.literal(spec.active.substringBefore('：'))
    }

    private fun show(player: ServerPlayer, member: Match.Member, now: Long, view: View) {
        val bar = skillName(member).copy().append("：").append(status(member.skillReadyAt, now))
        val passiveReadyAt = when (member.classId) {
            Classes.SWORDSMAN -> member.swordPassiveReadyAt
            Classes.CARPENTER -> member.carpenterPassiveReadyAt
            else -> null
        }
        if (passiveReadyAt != null) {
            bar.append(Component.literal("  |  被动：").withStyle(ChatFormatting.GRAY))
            bar.append(status(passiveReadyAt, now))
        }
        if (member.classId == Classes.MECHANIC) {
            val (allies, enemies) = Observer.summonCounts(player.level(), member.team)
            bar.append(Component.literal("  |  唤灵 ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("我方 $allies").withStyle(ChatFormatting.GREEN))
                .append(" / ").append(Component.literal("敌方 $enemies").withStyle(ChatFormatting.RED))
        }
        if (member.classId == Classes.WRECKER && member.skillReadyAt <= now && Classes.wreckerCanHide(player)) {
            bar.append(Component.literal("  |  可隐身").withStyle(ChatFormatting.AQUA))
        }
        view.failure?.takeIf { now < view.failureUntil }?.let { bar.append("  |  ").append(it) }
        player.showActionBar(bar)
        view.refreshedAt = now
    }

    private fun status(readyAt: Long, now: Long): Component {
        val seconds = secondsLeft(readyAt, now)
        return if (seconds == 0L) Component.literal("就绪").withStyle(ChatFormatting.GREEN)
        else Component.literal("冷却 ${seconds}秒").withStyle(ChatFormatting.GOLD)
    }
}
