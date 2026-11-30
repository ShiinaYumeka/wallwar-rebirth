package shina.wallwarRebirth.profession

import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.context.UseOnContext
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.rules.MatchRules

internal object CarpenterTowers {
    private const val STATE = "RecoveredTower"

    data class State(val level: Int, val damage: Int, val actionAge: Int)

    fun read(stack: ItemStack): State? {
        val data = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return null
        if (!data.contains(STATE)) return null
        val tag = data.getCompoundOrEmpty(STATE)
        return State(
            tag.getIntOr("Level", 1).coerceIn(1, Buildings.TOWER.maxLevel),
            tag.getIntOr("Damage", 0).coerceAtLeast(0),
            tag.getIntOr("ActionAge", 0).coerceAtLeast(0),
        )
    }

    fun restore(site: SiteCoreBlockEntity, state: State) {
        site.health = (site.health - state.damage).coerceAtLeast(1)
        site.actionAge = state.actionAge
        site.setChanged()
    }

    fun reclaim(player: ServerPlayer, context: UseOnContext?, now: Long): Classes.Cast {
        val site = ProfessionEffects.targetCore(player, context, Buildings.TOWER)
        if (site == null || !site.isAlly(player)) return Classes.Cast("请右键己方弩架核心", null)
        val stack = ItemStack(ModItems.CORE_TOWER)
        CustomData.update(DataComponents.CUSTOM_DATA, stack) { data ->
            val tag = net.minecraft.nbt.CompoundTag()
            tag.putInt("Level", site.buildingLevel)
            tag.putInt("Damage", Buildings.TOWER.maxHealth(site.buildingLevel) - site.health)
            tag.putInt("ActionAge", site.actionAge)
            data.put(STATE, tag)
        }
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("${site.buildingLevel}级弩架核心"))
        site.dropModulesOnRemove = true
        site.destroy()
        if (!player.inventory.add(stack)) player.drop(stack, false)
        return Classes.Cast(null, now + MatchRules.CARPENTER_SKILL_COOLDOWN_TICKS)
    }
}
