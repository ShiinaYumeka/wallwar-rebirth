package shina.wallwarRebirth.shop

import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.Container
import org.slf4j.LoggerFactory
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.shop.gui.MaterialConsumeAccess
import shina.wallwarRebirth.targeting.Targeting

internal object ShopPurchase {
    private val logger = LoggerFactory.getLogger(ShopPurchase::class.java)

    fun run(
        access: MaterialConsumeAccess,
        costs: Map<Identifier, Int>,
        deliver: (MaterialConsumeAccess.DeductResult.Success) -> Unit,
    ): MaterialConsumeAccess.DeductResult.Success? {
        val player = access.getPlayer()
        if (Targeting.isAiming(player.uuid)) return null
        val menu = player.containerMenu
        val cursor = menu.carried.copy()
        val member = Match.member(player.uuid)
        val cooldown = member?.swordPassiveReadyAt
        val restoreInventory = checkpoint(player.inventory)
        val restoreCrafting = checkpoint(player.inventoryMenu.craftSlots)
        val team = player.team
        val restoreTeam = if (team != null && access.shouldConsiderTeamRepo()) {
            TeamStores.find(player, team)?.checkpoint()
        } else null
        fun restore() {
            menu.carried = cursor
            if (member != null && cooldown != null) member.swordPassiveReadyAt = cooldown
            restoreInventory()
            restoreCrafting()
            restoreTeam?.invoke()
            player.containerMenu.broadcastChanges()
        }
        val result = try {
            val receipt = access.tryDeduct(costs)
            if (receipt !is MaterialConsumeAccess.DeductResult.Success) {
                restore()
                return null
            }
            deliver(receipt)
            receipt
        } catch (error: Exception) {
            restore()
            logger.error("商店交易失败", error)
            player.sendSystemMessage(Component.literal("购买失败，材料已退回"))
            access.playFailSound()
            return null
        }
        access.announceTeamDeduction(result)
        return result
    }

    fun checkpoint(container: Container): () -> Unit {
        val before = List(container.containerSize) { slot -> container.getItem(slot).copy() }
        return {
            for ((slot, stack) in before.withIndex()) container.setItem(slot, stack)
            container.setChanged()
        }
    }
}
