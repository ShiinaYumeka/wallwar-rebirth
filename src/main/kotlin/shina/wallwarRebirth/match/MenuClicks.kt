package shina.wallwarRebirth.match

import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import shina.wallwarRebirth.item.ReturnLobbyItem
import shina.wallwarRebirth.item.SettleResetItem

object MenuClicks {
    @JvmStatic
    fun onSlotClick(player: Player, stack: ItemStack): Boolean {
        val serverPlayer = player as? ServerPlayer ?: return false
        if (stack.isEmpty) return false
        if (ReturnLobbyItem.isReturn(stack)) {
            ReturnLobbyItem.activate(serverPlayer)
            return true
        }
        if (SettleResetItem.isReset(stack)) {
            SettleResetItem.activate(serverPlayer)
            return true
        }
        return false
    }
}
