package shina.wallwarRebirth.building

import net.minecraft.ChatFormatting
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantment
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.util.showTitle

internal object BaseLastStand {
    const val NAME = "背水一战"
    const val AURA_RANGE = 8.0
    const val PROTECTED_BELOW = 20
    private const val SWORD_ENCHANTMENT_LEVEL = 3
    private val enchantment: ResourceKey<Enchantment> = ResourceKey.create(
        Registries.ENCHANTMENT, Identifier.withDefaultNamespace("summkill"),
    )
    private val protectionCosts = listOf(
        listOf(Items.DIAMOND to 1),
        listOf(Items.LAPIS_LAZULI to 1, Items.REDSTONE to 1),
        listOf(Items.IRON_INGOT to 2, Items.COPPER_INGOT to 2),
    )

    fun active(site: SiteCoreBlockEntity): Boolean = site.buildingId == Buildings.BASE.id && site.baseLastStandLevel > 0

    fun activate(site: SiteCoreBlockEntity, player: ServerPlayer) {
        val level = site.level as? ServerLevel ?: return
        if (site.isRemoved || site.health <= 0 || site.buildingId != Buildings.BASE.id || active(site)) return
        if (player.level() !== level || player.isSpectator || !site.isAlly(player)) return
        if (!Match.isFight() || !Match.isArena(level)) {
            player.sendSystemMessage(Component.literal("只有战斗阶段可以发动${NAME}"))
            return
        }
        val sword = sword(level, site.buildingLevel)
        if (sword == null) {
            player.sendSystemMessage(Component.literal("未能读取唤灵杀手附魔"))
            return
        }
        site.baseLastStandLevel = site.buildingLevel
        site.baseLastStandDrainAge = 0
        site.setChanged()
        grantSwords(site, level, sword)
        val color = level.server.scoreboard.getPlayerTeam(site.team)?.color ?: ChatFormatting.GOLD
        val title = Component.literal("${site.team}发动了${NAME}").withStyle(color)
        val subtitle = Component.literal("矿物每次产出2个，友方唤灵获得强化，基地持续失去生命")
        for (viewer in level.players()) viewer.showTitle(title, subtitle)
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (!active(site) || site.health <= 0 || !Match.isFight() || !Match.isArena(level)) return
        site.baseLastStandDrainAge++
        if (site.baseLastStandDrainAge < MatchRules.TICKS_PER_SECOND) return
        site.baseLastStandDrainAge = 0
        site.setChanged()
        grantSwords(site, level)
        if (site.health < PROTECTED_BELOW && protectionCosts.any { TeamWarehouses.tryDeduct(site.team, it) }) return
        site.damage(1)
    }

    private fun grantSwords(site: SiteCoreBlockEntity, level: ServerLevel, firstSword: ItemStack? = null) {
        var template = firstSword
        for (player in level.players()) {
            if (!player.isAlive || !site.isAlly(player) || player.uuid in site.baseLastStandRecipients) continue
            val sword = template ?: sword(level, site.baseLastStandLevel) ?: return
            template = sword
            val stack = sword.copy()
            if (!player.inventory.add(stack)) player.drop(stack, false, true).setTarget(player.uuid)
            site.baseLastStandRecipients.add(player.uuid)
            site.setChanged()
        }
    }

    private fun sword(level: ServerLevel, baseLevel: Int): ItemStack? {
        val holder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(enchantment).orElse(null) ?: return null
        val item = when (baseLevel) {
            1 -> Items.COPPER_SWORD
            2 -> Items.IRON_SWORD
            3 -> Items.DIAMOND_SWORD
            else -> return null
        }
        return ItemStack(item).also { it.enchant(holder, SWORD_ENCHANTMENT_LEVEL) }
    }
}
