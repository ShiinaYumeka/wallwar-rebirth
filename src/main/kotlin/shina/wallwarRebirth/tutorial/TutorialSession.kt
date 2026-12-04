package shina.wallwarRebirth.tutorial

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerBossEvent
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.world.BossEvent
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showTitle
import java.util.UUID

data class SlotBounds(
    val slotIndex: Int,
    val originX: Int,
    val minX: Int,
    val maxX: Int,
    val minZ: Int,
    val maxZ: Int,
) {
    fun contains(x: Int, z: Int): Boolean = x in minX..maxX && z in minZ..maxZ

    fun contains(pos: BlockPos): Boolean = contains(pos.x, pos.z)

    fun contains(x: Double, z: Double): Boolean = x >= minX && x < maxX + 1.0 && z >= minZ && z < maxZ + 1.0
}

class SavedLoadout(
    val main: List<ItemStack>,
    val armor: Map<EquipmentSlot, ItemStack>,
    val offhand: ItemStack,
)

class TutorialSession(
    val slotIndex: Int,
    val bounds: SlotBounds,
) {
    val originX: Int get() = bounds.originX
    val redTeam: String = TutorialManager.redTeamName(slotIndex)
    val blueTeam: String = TutorialManager.blueTeamName(slotIndex)

    val members: LinkedHashSet<UUID> = LinkedHashSet()
    val readyMembers: HashSet<UUID> = HashSet()
    val memberStates: HashMap<UUID, Match.Member> = HashMap()
    val offlineSince: HashMap<UUID, Long> = HashMap()
    val respawnAt: HashMap<UUID, Int> = HashMap()
    val deathStash: HashMap<UUID, SavedLoadout> = HashMap()

    var step: TutorialStep = TutorialStep.WAITING_READY
    var stepTicks: Int = 0
    var victoryTicks: Int = -1

    val bossBar: ServerBossEvent = ServerBossEvent(
        Component.literal(TutorialStep.WAITING_READY.bossText).withStyle(ChatFormatting.AQUA),
        TutorialStep.WAITING_READY.color,
        BossEvent.BossBarOverlay.PROGRESS,
    ).apply { progress = 0f }

    // Key building & entity references inside this slot.
    var redBasePos: BlockPos = BlockPos.ZERO
    var blueBasePos: BlockPos = BlockPos.ZERO
    var reactorPos: BlockPos = BlockPos.ZERO
    var wallAPos: BlockPos = BlockPos.ZERO
    var wallBPos: BlockPos = BlockPos.ZERO
    var playerBarracksPos: BlockPos? = null
    var playerTowerPos: BlockPos? = null
    var playerRelayPos: BlockPos? = null
    var playerTeslaPos: BlockPos? = null
    var badCannonPos: BlockPos? = null
    var badCannonLabelId: UUID? = null
    var raiderId: UUID? = null
    var enemyBarracksPos: BlockPos? = null
    var enemyTeslaPos: BlockPos? = null
    val enemyMinerIds: HashSet<UUID> = HashSet()
    val demoMobIds: HashSet<UUID> = HashSet()
    var protectedVillagerId: UUID? = null

    // Per-step trackers.
    var demoStage: Int = 0
    var minerSkillUsed: Boolean = false
    var oresMined: Int = 0
    var villagerShortageHinted: Boolean = false
    var wreckerCooldownRefreshAt: Long = 0L
    var step8KillTimer: Int = -1

    fun isFighting(): Boolean = step.isFighting

    fun bases(): List<Pair<String, BlockPos>> = listOf(redTeam to redBasePos, blueTeam to blueBasePos)

    fun onlinePlayers(server: MinecraftServer): List<ServerPlayer> =
        members.mapNotNull { server.playerList.getPlayer(it) }

    fun broadcastMessage(server: MinecraftServer, text: String, color: ChatFormatting = ChatFormatting.WHITE) {
        val component = Component.literal(text).withStyle(color)
        for (player in onlinePlayers(server)) player.sendSystemMessage(component)
    }

    fun broadcastTitle(server: MinecraftServer, title: String, subtitle: String, color: ChatFormatting = ChatFormatting.GOLD) {
        val t = Component.literal(title).withStyle(color)
        val s = Component.literal(subtitle).withStyle(ChatFormatting.WHITE)
        for (player in onlinePlayers(server)) player.showTitle(t, s, fadeIn = 5, stay = 55, fadeOut = 15)
    }

    fun broadcastSound(server: MinecraftServer, event: SoundEvent, volume: Float = 1f, pitch: Float = 1f) {
        for (player in onlinePlayers(server)) player.playNotifySound(event, SoundSource.PLAYERS, volume, pitch)
    }

    fun updateBossBar(customText: String? = null) {
        val text = customText ?: step.bossText
        bossBar.name = Component.literal(text).withStyle(ChatFormatting.YELLOW)
        bossBar.color = step.color
        bossBar.progress = step.progress()
    }

    fun checkpointPos(): BlockPos = when (step) {
        TutorialStep.STEP_3_CHAIN_TO_REACTOR,
        TutorialStep.STEP_4A_PLACE_RELAY,
        TutorialStep.STEP_4B_MINER_SKILL,
        TutorialStep.STEP_4C_BASE_LV3,
        TutorialStep.STEP_6_CAPTURE_REACTOR,
        -> TutorialMap.surfacePos(originX, -27, -22)

        TutorialStep.STEP_5A_BARRACKS_LV2,
        TutorialStep.STEP_5B_PRODUCE_VILLAGER,
        -> {
            val base = playerBarracksPos ?: TutorialMap.at(originX, TutorialMap.BARRACKS_HINT_OFFSET)
            TutorialMap.surfacePos(originX, (base.x - originX) + 4, base.z)
        }

        TutorialStep.STEP_7_WALL_DEMO -> TutorialMap.vantagePos(originX)

        TutorialStep.STEP_8A_PLACE_TESLA,
        TutorialStep.STEP_8B_MODULE_TWO,
        TutorialStep.STEP_8C_UPGRADE_TESLA,
        -> TutorialMap.surfacePos(originX, -22, -15)

        TutorialStep.STEP_9_WRECKER_RAID -> TutorialMap.surfacePos(originX, 14, -15)

        else -> TutorialMap.surfacePos(originX, -28, 28)
    }
}
