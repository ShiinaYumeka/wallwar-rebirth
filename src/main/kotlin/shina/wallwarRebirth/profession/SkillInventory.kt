package shina.wallwarRebirth.profession

import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import shina.wallwarRebirth.item.SkillItem
import shina.wallwarRebirth.match.BoundItems
import shina.wallwarRebirth.match.Match

object SkillInventory {
    fun tick(server: MinecraftServer) {
        for (player in server.playerList.players) ProfessionEffects.syncChampion(player)
        if (!Match.isFight()) return
        WorkshopMechanic.tick(server)
        for (player in server.playerList.players) offer(player)
    }

    fun offer(player: ServerPlayer) {
        if (shina.wallwarRebirth.tutorial.TutorialManager.inTutorial(player)) return
        if (!Match.isFight()) return
        if (player.isSpectator) return
        val member = Match.member(player.uuid) ?: return
        if (member.team.isEmpty()) return
        val item = Classes.spec(member.classId).item()
        if (BoundItems.holds(player) { it.`is`(item) }) {
            BoundItems.recoverMisplaced(player)
            return
        }
        BoundItems.offerToMain(player, ItemStack(item))
    }

    fun strip(player: Player) {
        val inventory = player.inventory
        for (slot in 0 until inventory.containerSize) {
            if (SkillItem.isSkill(inventory.getItem(slot))) inventory.setItem(slot, ItemStack.EMPTY)
        }
        if (SkillItem.isSkill(player.containerMenu.carried)) {
            player.containerMenu.carried = ItemStack.EMPTY
        }
    }

}
