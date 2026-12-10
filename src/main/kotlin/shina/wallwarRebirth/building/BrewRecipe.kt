package shina.wallwarRebirth.building

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.ChatFormatting
import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.util.StringRepresentable
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.component.ItemLore
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.rules.MatchRules

internal enum class BrewRecipe(
    val title: String,
    val rank: Int,
    val wheat: Int,
    val seconds: Int,
    val friendly: Boolean,
    val effect: Holder<MobEffect>,
    val duration: Int,
    val amplifier: Int = 0,
) : StringRepresentable {
    SWIFTNESS("迅捷", 1, 4, 12, true, MobEffects.SPEED, 45),
    HEALING("治疗", 1, 5, 12, true, MobEffects.INSTANT_HEALTH, 0, 1),
    WEAKNESS("虚弱", 1, 5, 12, false, MobEffects.WEAKNESS, 30),
    STRENGTH("力量", 2, 7, 16, true, MobEffects.STRENGTH, 45),
    REGENERATION("再生", 2, 7, 16, true, MobEffects.REGENERATION, 30),
    POISON("剧毒", 2, 7, 16, false, MobEffects.POISON, 15),
    GREATER_SWIFTNESS("狂迅", 3, 10, 20, true, MobEffects.SPEED, 45, 1),
    GREATER_STRENGTH("狂力", 3, 12, 20, true, MobEffects.STRENGTH, 45, 1),
    RESISTANCE("坚韧", 3, 12, 20, true, MobEffects.RESISTANCE, 30),
    HARMING("剧痛", 3, 10, 20, false, MobEffects.INSTANT_DAMAGE, 0, 1),
    SLOWNESS("缓慢", 0, 0, 0, false, MobEffects.SLOWNESS, 20),
    ;

    override fun getSerializedName(): String = name

    val brewTicks: Int get() = seconds * MatchRules.TICKS_PER_SECOND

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
        val CODEC: Codec<BrewRecipe> = StringRepresentable.fromEnum(BrewRecipe::values)
        val available = entries.filter { it.rank > 0 }

        fun byName(name: String?): BrewRecipe? = entries.firstOrNull { it.name == name }
    }
}

internal data class BrewOrder(val recipe: BrewRecipe, val paidWheat: Int) {
    companion object {
        val CODEC: Codec<BrewOrder> = RecordCodecBuilder.create { instance ->
            instance.group(
                BrewRecipe.CODEC.fieldOf("recipe").forGetter(BrewOrder::recipe),
                Codec.intRange(1, Int.MAX_VALUE).fieldOf("paid_wheat").forGetter(BrewOrder::paidWheat),
            ).apply(instance, ::BrewOrder)
        }

        fun legacy(recipe: BrewRecipe): BrewOrder = BrewOrder(recipe, when (recipe) {
            BrewRecipe.SWIFTNESS -> 8
            BrewRecipe.HEALING, BrewRecipe.WEAKNESS -> 10
            BrewRecipe.STRENGTH, BrewRecipe.REGENERATION, BrewRecipe.POISON -> 14
            BrewRecipe.GREATER_SWIFTNESS, BrewRecipe.HARMING -> 20
            BrewRecipe.GREATER_STRENGTH, BrewRecipe.RESISTANCE -> 24
            BrewRecipe.SLOWNESS -> 0
        })
    }
}
