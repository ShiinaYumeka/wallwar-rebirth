package shina.wallwarRebirth.shop.match

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores

object PortableShop {
    fun open(player: ServerPlayer) {
        val team = player.team?.name ?: ""
        if (team.isEmpty()) {
            player.sendSystemMessage(Component.literal("该界面尚未开放"))
            return
        }
        val base = baseOf(team)
        if (base == null) {
            player.sendSystemMessage(Component.literal("基地不在"))
            return
        }
        BaseShop.open(player, base, BaseShop.Page.WAREHOUSE, 0, BaseShop.Access.TERMINAL)
    }

    internal fun openForProfession(player: ServerPlayer): Boolean {
        val team = player.team?.name ?: return false
        val base = baseOf(team) ?: return false
        BaseShop.open(player, base, BaseShop.Page.BUILDING)
        return true
    }

    fun baseOf(team: String): SiteCoreBlockEntity? = SiteCores.all().firstOrNull { site ->
        !site.isRemoved &&
            site.health > 0 &&
            site.buildingId == Buildings.BASE.id &&
            site.team == team
    }
}
