package shina.wallwarRebirth.contract

import net.minecraft.ChatFormatting
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.DyeColor
import net.minecraft.world.scores.Scoreboard

/**
 * Hostile when the team strings differ. Two empty strings are the same side.
 * Spectators and creative players are not removed here.
 */
interface Teams {
    val red: String
    val blue: String
    fun hostile(left: String, right: String): Boolean
    fun ensure(server: MinecraftServer)
}

object WallwarTeams : Teams {
    override val red: String = "红队"
    override val blue: String = "蓝队"
    const val RED: String = "红队"
    const val BLUE: String = "蓝队"

    override fun hostile(left: String, right: String): Boolean {
        if (left == right) return false
        val leftSlot = shina.wallwarRebirth.tutorial.TutorialManager.slotPrefixOf(left)
        val rightSlot = shina.wallwarRebirth.tutorial.TutorialManager.slotPrefixOf(right)
        if (leftSlot != null || rightSlot != null) {
            return leftSlot != null && leftSlot == rightSlot
        }
        return true
    }

    fun dye(team: String, color: ChatFormatting?): DyeColor = when (color) {
        ChatFormatting.RED, ChatFormatting.DARK_RED -> DyeColor.RED
        ChatFormatting.BLUE, ChatFormatting.DARK_BLUE -> DyeColor.BLUE
        ChatFormatting.AQUA -> DyeColor.LIGHT_BLUE
        ChatFormatting.DARK_AQUA -> DyeColor.CYAN
        ChatFormatting.GREEN -> DyeColor.LIME
        ChatFormatting.DARK_GREEN -> DyeColor.GREEN
        ChatFormatting.YELLOW -> DyeColor.YELLOW
        ChatFormatting.GOLD -> DyeColor.ORANGE
        ChatFormatting.LIGHT_PURPLE -> DyeColor.MAGENTA
        ChatFormatting.DARK_PURPLE -> DyeColor.PURPLE
        ChatFormatting.GRAY -> DyeColor.LIGHT_GRAY
        ChatFormatting.DARK_GRAY -> DyeColor.GRAY
        ChatFormatting.BLACK -> DyeColor.BLACK
        ChatFormatting.WHITE -> DyeColor.WHITE
        else -> when (team) {
            RED -> DyeColor.RED
            BLUE -> DyeColor.BLUE
            else -> DyeColor.WHITE
        }
    }

    override fun ensure(server: MinecraftServer) {
        val board = server.scoreboard
        ensure(board, RED, ChatFormatting.RED)
        ensure(board, BLUE, ChatFormatting.BLUE)
    }

    private fun ensure(board: Scoreboard, name: String, color: ChatFormatting) {
        val existing = board.getPlayerTeam(name)
        val team = existing ?: board.addPlayerTeam(name)
        if (existing == null) team.color = color
        team.setAllowFriendlyFire(false)
    }
}
