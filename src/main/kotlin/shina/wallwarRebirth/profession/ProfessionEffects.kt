package shina.wallwarRebirth.profession

import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.building.BuildingDefinition
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.ItemAmount
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.ShopMaterialRegistry
import shina.wallwarRebirth.shop.element.BaseShopItem
import shina.wallwarRebirth.shop.match.TeamWarehouses

object ProfessionEffects {
    private const val CHAMPION_HELMET_TAG = "WallwarChampionHelmet"
    private val championHelmetTag = CompoundTag().apply { putBoolean(CHAMPION_HELMET_TAG, true) }
    private val championHealth = AttributeModifier(
        WallwarMod.idOf("champion_health"),
        MatchRules.CHAMPION_HEALTH_MULTIPLIER,
        AttributeModifier.Operation.ADD_MULTIPLIED_BASE,
    )
    private val championKnockback = AttributeModifier(
        WallwarMod.idOf("champion_knockback"),
        MatchRules.CHAMPION_KNOCKBACK_RESISTANCE,
        AttributeModifier.Operation.ADD_VALUE,
    )

    fun givePurchased(player: ServerPlayer, item: BaseShopItem): Boolean {
        if (!item.icon.`is`(ItemTags.SWORDS) && !item.icon.`is`(ItemTags.SPEARS)) return false
        val stack = item.icon.copy()
        val member = Match.member(player.uuid)
        val now = player.level().server.overworld().gameTime
        val enchanted = member?.takeIf {
            Classes.isSwordsman(it.classLocked, it.classId) && it.swordPassiveReadyAt <= now
        }
        if (enchanted != null) Classes.applySwordEnchants(player, stack)
        player.inventory.add(stack)
        check(stack.isEmpty) { "无法把商品放入背包" }
        if (enchanted != null) {
            enchanted.swordPassiveReadyAt = now + MatchRules.SWORDSMAN_PASSIVE_COOLDOWN_TICKS
            MatchPersistence.save(player.level().server)
        }
        return true
    }

    fun refundIfBastionWall(player: ServerPlayer, item: BaseShopItem) {
        if (!item.icon.`is`(ModItems.CORE_WALL)) return
        refund(player, amountsOf(player, item.costs))
    }

    fun refundWallUpgrade(player: ServerPlayer, costs: List<ItemAmount>) {
        refund(player, costs)
    }

    internal fun refundBaseDiffusion(player: ServerPlayer, site: SiteCoreBlockEntity) {
        if (site.buildingId != Buildings.BASE.id || !site.isAlly(player)) return
        if (!Classes.hasProfession(player, Classes.WORMHOLE)) return
        val lapis = MatchRules.MODULE_DIFFUSION_LAPIS
        grantResource(player, ItemStack(Items.LAPIS_LAZULI, lapis))
        player.sendSystemMessage(Component.literal("扩散模块返还青金石 ×$lapis"))
    }

    fun rewardWrecker(site: SiteCoreBlockEntity, attacker: Player?) {
        val player = attacker as? ServerPlayer ?: return
        val member = Match.member(player.uuid) ?: return
        if (!Classes.isWrecker(member.classLocked, member.classId)) return
        if (site.team.isEmpty() || site.isAlly(player)) return
        val definition = Buildings.byId(site.buildingId) ?: return
        val rewards = share(spent(definition, site.buildingLevel), MatchRules.WRECKER_SALVAGE_NUM, MatchRules.WRECKER_SALVAGE_DEN)
        if (rewards.isEmpty()) return
        for ((item, count) in rewards) giveResource(player, member.team, ItemStack(item, count))
        val summary = rewards.joinToString("、") { "${it.name} ×${it.count}" }
        player.sendSystemMessage(Component.literal("拆毁返还 $summary"))
    }

    fun rewardConqueror(site: SiteCoreBlockEntity, attacker: Player?) {
        val player = attacker as? ServerPlayer ?: return
        val member = Match.member(player.uuid) ?: return
        if (!Classes.isConqueror(member.classLocked, member.classId)) return
        if (site.team.isEmpty() || site.isAlly(player)) return
        var lapis = 0
        if (!site.reinforce.isEmpty) lapis += MatchRules.MODULE_LAPIS
        if (!site.reinforceTwo.isEmpty) lapis += MatchRules.MODULE_TWO_LAPIS
        if (!site.diffuse.isEmpty) lapis += MatchRules.MODULE_DIFFUSION_LAPIS
        if (lapis == 0) return
        val stack = Items.LAPIS_LAZULI.defaultInstance
        var remaining = lapis
        while (remaining > 0) {
            val count = minOf(remaining, stack.maxStackSize)
            grantResource(player, stack.copyWithCount(count))
            remaining -= count
        }
        player.sendSystemMessage(Component.literal("获得青金石 ×$lapis"))
    }

    fun facingDefense(player: ServerPlayer, context: UseOnContext?): SiteCoreBlockEntity? {
        val clicked = (context?.level as? ServerLevel)?.getBlockEntity(context.clickedPos) as? SiteCoreBlockEntity
        val site = clicked ?: lookedCore(player) ?: return null
        if (site.isRemoved || site.health <= 0) return null
        val definition = Buildings.byId(site.buildingId) ?: return null
        if (!definition.defensive) return null
        if (site.team.isEmpty() || site.isAlly(player)) return null
        return site
    }

    fun targetCore(player: ServerPlayer, context: UseOnContext?, definition: BuildingDefinition): SiteCoreBlockEntity? {
        val level = player.level()
        if (!Match.isArena(level) || context == null || context.level !== level) return null
        val site = level.getBlockEntity(context.clickedPos) as? SiteCoreBlockEntity ?: return null
        return site.takeIf { !it.isRemoved && it.health > 0 && it.buildingId == definition.id }
    }

    fun championArmed(player: ServerPlayer): Boolean {
        if (!Match.isFight() || player.isSpectator) return false
        val member = Match.member(player.uuid) ?: return false
        if (!Classes.isChampion(member.classLocked, member.classId)) return false
        val helmet = player.getItemBySlot(EquipmentSlot.HEAD)
        if (!helmet.`is`(Items.DIAMOND_HELMET) ||
            !player.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.DIAMOND_CHESTPLATE) ||
            !player.getItemBySlot(EquipmentSlot.LEGS).`is`(Items.DIAMOND_LEGGINGS) ||
            !player.getItemBySlot(EquipmentSlot.FEET).`is`(Items.DIAMOND_BOOTS)
        ) return false
        if (!isChampionHelmet(helmet)) {
            val curse = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BINDING_CURSE)
            if (EnchantmentHelper.getItemEnchantmentLevel(curse, helmet) == 0) helmet.enchant(curse, 1)
            CustomData.update(DataComponents.CUSTOM_DATA, helmet) { it.putBoolean(CHAMPION_HELMET_TAG, true) }
        }
        return true
    }

    internal fun removeChampionHelmetOnDeath(player: ServerPlayer) {
        if (Match.isFight() && isChampionHelmet(player.getItemBySlot(EquipmentSlot.HEAD))) {
            player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY)
        }
    }

    private fun isChampionHelmet(stack: ItemStack): Boolean =
        stack.`is`(Items.DIAMOND_HELMET) && stack.get(DataComponents.CUSTOM_DATA)?.matchedBy(championHelmetTag) == true

    fun syncChampion(player: ServerPlayer) {
        val health = player.getAttribute(Attributes.MAX_HEALTH)
        val knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE)
        if (championArmed(player)) {
            health?.addOrUpdateTransientModifier(championHealth)
            knockback?.addOrUpdateTransientModifier(championKnockback)
            return
        }
        clearChampion(player)
    }

    internal fun clearChampion(player: ServerPlayer) {
        player.getAttribute(Attributes.MAX_HEALTH)?.removeModifier(championHealth.id)
        player.getAttribute(Attributes.KNOCKBACK_RESISTANCE)?.removeModifier(championKnockback.id)
        if (player.health > player.maxHealth) player.health = player.maxHealth
    }

    private fun lookedCore(player: ServerPlayer): SiteCoreBlockEntity? {
        val world = player.level()
        val from = player.eyePosition
        val to = from.add(player.lookAngle.scale(MatchRules.CONQUEROR_REACH))
        val hit = world.clip(ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        if (hit.type != HitResult.Type.BLOCK) return null
        return world.getBlockEntity(hit.blockPos) as? SiteCoreBlockEntity
    }

    private fun refund(player: ServerPlayer, costs: List<ItemAmount>) {
        val member = Match.member(player.uuid) ?: return
        if (!Classes.isBastion(member.classLocked, member.classId)) return
        val given = share(costs, MatchRules.BASTION_REFUND_NUM, MatchRules.BASTION_REFUND_DEN)
        for ((item, count) in given) {
            giveResource(player, member.team, ItemStack(item, count))
        }
    }

    private fun giveResource(player: ServerPlayer, team: String, stack: ItemStack): ItemStack {
        player.inventory.add(stack)
        return TeamWarehouses.deposit(team, stack)
    }

    internal fun grantResource(player: ServerPlayer, stack: ItemStack) {
        val team = Match.member(player.uuid)?.team ?: ""
        val leftover = giveResource(player, team, stack)
        if (!leftover.isEmpty) player.drop(leftover, false)
    }

    private fun amountsOf(player: ServerPlayer, costs: Map<net.minecraft.resources.Identifier, Int>): List<ItemAmount> {
        val access = player.registryAccess()
        return costs.mapNotNull { (id, count) ->
            if (count <= 0) return@mapNotNull null
            val material = ShopMaterialRegistry.getMaterial(access, id) ?: return@mapNotNull null
            val stack = material.representativeStack
            if (stack.isEmpty || stack.`is`(Items.BARRIER)) return@mapNotNull null
            ItemAmount(stack.item, count, material.description.string)
        }
    }

    private fun spent(definition: BuildingDefinition, level: Int): List<ItemAmount> {
        val merged = LinkedHashMap<Item, ItemAmount>()
        fun add(list: List<ItemAmount>) {
            for (part in list) {
                if (part.count <= 0) continue
                val old = merged[part.item]
                merged[part.item] = if (old == null) part else ItemAmount(part.item, old.count + part.count, part.name)
            }
        }
        add(definition.purchaseCosts)
        for ((toLevel, costs) in definition.upgrades) {
            if (toLevel <= level) add(costs)
        }
        return merged.values.toList()
    }

    private fun share(costs: List<ItemAmount>, num: Int, den: Int): List<ItemAmount> =
        costs.map { ItemAmount(it.item, (it.count * num + den - 1) / den, it.name) }.filter { it.count > 0 }

    fun boughtMessage(item: BaseShopItem, materialSuffix: Component?): Component {
        val msg = Component.literal("已购买 ").withStyle(ChatFormatting.YELLOW)
            .append(Component.empty().withStyle(ChatFormatting.WHITE).append(item.icon.hoverName))
        if (!materialSuffix?.string.isNullOrEmpty()) {
            msg.append("  ").append(materialSuffix)
        }
        return msg
    }
}
