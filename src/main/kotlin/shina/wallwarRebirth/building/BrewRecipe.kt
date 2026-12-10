package shina.wallwarRebirth.building

import net.minecraft.ChatFormatting
import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.component.ItemLore
import shina.wallwarRebirth.item.ModItems

internal enum class BrewRecipe(
    val title: String,
    val rank: Int,
    val wheat: Int,
    val seconds: Int,
    val friendly: Boolean,
    val effect: Holder<MobEffect>,
    val duration: Int,
    val amplifier: Int = 0,
) {
    SWIFTNESS("迅捷", 1, 8, 35, true, MobEffects.SPEED, 45),
    HEALING("治疗", 1, 10, 35, true, MobEffects.INSTANT_HEALTH, 0, 1),
    WEAKNESS("虚弱", 1, 10, 35, false, MobEffects.WEAKNESS, 30),
    STRENGTH("力量", 2, 14, 45, true, MobEffects.STRENGTH, 45),
    REGENERATION("再生", 2, 14, 45, true, MobEffects.REGENERATION, 30),
    POISON("剧毒", 2, 14, 45, false, MobEffects.POISON, 15),
    GREATER_SWIFTNESS("狂迅", 3, 20, 55, true, MobEffects.SPEED, 45, 1),
    GREATER_STRENGTH("狂力", 3, 24, 60, true, MobEffects.STRENGTH, 45, 1),
    RESISTANCE("坚韧", 3, 24, 60, true, MobEffects.RESISTANCE, 30),
    HARMING("剧痛", 3, 20, 55, false, MobEffects.INSTANT_DAMAGE, 0, 1),
    SLOWNESS("缓慢", 0, 0, 0, false, MobEffects.SLOWNESS, 20),
    ;

    fun instance(): MobEffectInstance = MobEffectInstance(effect, (duration * 20).coerceAtLeast(1), amplifier)

    fun stack(): ItemStack = ItemStack(ModItems.BREWED_POTION).also {
        it.set(DataComponents.ITEM_NAME, Component.literal("喷溅型${title}药水"))
        val contents = PotionContents.EMPTY.withEffectAdded(instance())
        it.set(DataComponents.POTION_CONTENTS, PotionContents(contents.potion, contents.customColor, contents.customEffects, java.util.Optional.of(name)))
        it.set(DataComponents.LORE, ItemLore(listOf(
            Component.literal(if (friendly) "仅对友方生效" else "仅对敌方生效").withStyle(ChatFormatting.GRAY),
            Component.literal("对亡灵同样生效").withStyle(ChatFormatting.GRAY),
        )))
    }

    companion object {
        val available = entries.filter { it.rank > 0 }

        fun byName(name: String?): BrewRecipe? = entries.firstOrNull { it.name == name }
    }
}
