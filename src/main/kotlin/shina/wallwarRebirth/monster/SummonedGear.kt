package shina.wallwarRebirth.monster

import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.component.ItemAttributeModifiers
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.rules.MatchRules

object SummonedGear {
    internal fun reinforceTowerArmor(mob: LivingEntity) {
        val armor = mob.getAttribute(Attributes.ARMOR) ?: return
        val id = WallwarMod.idOf("tower_armor")
        if (!armor.hasModifier(id)) {
            armor.addPermanentModifier(AttributeModifier(id, MatchRules.PILLAGER_REINFORCE_ARMOR, AttributeModifier.Operation.ADD_VALUE))
        }
    }

    fun applyStats(mob: LivingEntity, definition: MonsterDefinition, fill: Boolean) {
        mob.getAttribute(Attributes.MAX_HEALTH)?.baseValue = definition.health
        val worn = if (definition.wornArmor || definition.copperGear) 0.0 else definition.armor
        // Old tower units saved their reinforcement directly in the vanilla base value.
        val armor = mob.getAttribute(Attributes.ARMOR)
        val legacyArmor = !fill && definition.source == MonsterSource.TOWER &&
            armor?.baseValue == MatchRules.PILLAGER_REINFORCE_ARMOR
        armor?.baseValue = worn
        if (legacyArmor) reinforceTowerArmor(mob)
        mob.getAttribute(Attributes.ATTACK_DAMAGE)?.baseValue = definition.playerAttack
        val speed = mob.getAttribute(Attributes.MOVEMENT_SPEED)
        if (speed != null) {
            val modifierId = WallwarMod.idOf("summon_speed")
            speed.removeModifier(modifierId)
            if (definition.movementSpeedScale != 1.0) {
                speed.addPermanentModifier(
                    AttributeModifier(
                        modifierId,
                        definition.movementSpeedScale - 1.0,
                        AttributeModifier.Operation.ADD_MULTIPLIED_BASE,
                    ),
                )
            }
        }
        if (fill) mob.health = mob.maxHealth
    }

    internal fun applyIdentity(mob: Mob, team: String, name: String): net.minecraft.world.scores.PlayerTeam? {
        val server = (mob.level() as? ServerLevel)?.server
        val scoreTeam = if (team.isEmpty() || server == null) {
            null
        } else {
            server.scoreboard.getPlayerTeam(team)
        }
        if (server != null) {
            if (scoreTeam != null && server.scoreboard.getPlayersTeam(mob.scoreboardName) !== scoreTeam) {
                server.scoreboard.addPlayerToTeam(mob.scoreboardName, scoreTeam)
            } else if (scoreTeam == null) {
                server.scoreboard.removePlayerFromTeam(mob.scoreboardName)
            }
        }
        val color = scoreTeam?.color ?: ChatFormatting.WHITE
        val shown = if (color == ChatFormatting.RESET) ChatFormatting.WHITE else color
        mob.customName = Component.literal(name).withStyle { style ->
            style.withColor(shown).withItalic(false)
        }
        mob.isCustomNameVisible = true
        return scoreTeam
    }

    fun apply(mob: Mob, unit: SummonedUnit) {
        val definition = Monsters.byId(unit.kindId) ?: return
        definition.knockbackResistance?.let { mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE)?.baseValue = it }
        val scoreTeam = applyIdentity(mob, unit.summonedTeam, definition.displayName)
        // The vanilla client uses humanoid armor layers for these two mob families.
        if (mob is Zombie || mob is AbstractSkeleton) {
            val originalHelmet = when {
                definition.copperGear -> Items.COPPER_HELMET
                definition.wornArmor -> Items.IRON_HELMET
                else -> Items.LEATHER_HELMET
            }
            val dye = WallwarTeams.dye(unit.summonedTeam, scoreTeam?.color)
            equipTeamHelmet(mob, originalHelmet, dye.textureDiffuseColor)
        }
        if (definition.copperGear) {
            equip(mob, EquipmentSlot.CHEST, ItemStack(Items.COPPER_CHESTPLATE))
            equip(mob, EquipmentSlot.LEGS, ItemStack(Items.COPPER_LEGGINGS))
            equip(mob, EquipmentSlot.FEET, ItemStack(Items.COPPER_BOOTS))
            val sword = ItemStack(Items.COPPER_SWORD)
            sword.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
            equip(mob, EquipmentSlot.MAINHAND, sword)
        } else if (definition.wornArmor) {
            equip(mob, EquipmentSlot.CHEST, ItemStack(Items.IRON_CHESTPLATE))
            equip(mob, EquipmentSlot.LEGS, ItemStack(Items.IRON_LEGGINGS))
            equip(mob, EquipmentSlot.FEET, ItemStack(Items.IRON_BOOTS))
            equip(mob, EquipmentSlot.MAINHAND, ItemStack(Items.IRON_PICKAXE))
        }
        if (definition.sword) {
            val sword = ItemStack(Items.IRON_SWORD)
            sword.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
            equip(mob, EquipmentSlot.MAINHAND, sword)
        } else if (definition.axe) {
            val axe = ItemStack(Items.IRON_AXE)
            axe.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
            equip(mob, EquipmentSlot.MAINHAND, axe)
        } else if (definition.usesCrossbow) {
            val crossbow = mob.mainHandItem.takeIf { it.`is`(Items.CROSSBOW) } ?: ItemStack(Items.CROSSBOW)
            equip(mob, EquipmentSlot.MAINHAND, crossbow)
        } else if (definition.bowRange != null && !definition.wornArmor && unit !is SummonedWitch) {
            val bow = ItemStack(Items.BOW)
            equip(mob, EquipmentSlot.MAINHAND, bow)
        }
    }

    private fun equipTeamHelmet(mob: Mob, original: Item, color: Int) {
        val helmet = ItemStack(Items.LEATHER_HELMET)
        helmet.set(DataComponents.DYED_COLOR, DyedItemColor(color))
        val attributes = if (original == Items.LEATHER_HELMET) {
            ItemAttributeModifiers.EMPTY
        } else {
            original.components().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
        }
        helmet.set(DataComponents.ATTRIBUTE_MODIFIERS, attributes)
        equip(mob, EquipmentSlot.HEAD, helmet)
    }

    private fun equip(mob: Mob, slot: EquipmentSlot, stack: ItemStack) {
        val previous = mob.getItemBySlot(slot)
        if (previous.`is`(stack.item)) {
            previous.get(DataComponents.ENCHANTMENTS)?.let { stack.set(DataComponents.ENCHANTMENTS, it) }
        }
        stack.set(DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE)
        mob.setItemSlot(slot, stack)
        mob.setDropChance(slot, 0f)
    }
}
