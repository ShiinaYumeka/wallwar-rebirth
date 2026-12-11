package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.util.hideTooltip

internal class AgricultureGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(
    if (definition.id == Buildings.BREWING_SHED.id) MenuType.GENERIC_9x6 else MenuType.GENERIC_9x3,
    viewer,
    false,
) {
    private val brewing = definition.id == Buildings.BREWING_SHED.id

    init {
        title = Component.literal(definition.displayName)
        val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)
        for (slot in 0 until size) setSlot(slot, blank)
        if (brewing) {
            setSlotRedirect(29, FilterSlot(site.storage, AgricultureWork.BREW_INPUT) { it.`is`(Items.WHEAT) })
            for ((offset, slot) in AgricultureWork.brewOutputs.withIndex()) {
                setSlotRedirect(36 + offset, FilterSlot(site.storage, slot) { false })
            }
        } else {
            setSlotRedirect(22, FilterSlot(site.storage, GranaryWork.OUTPUT) { false })
        }
        paint()
    }

    override fun onTick() {
        super.onTick()
        val level = site.level as? ServerLevel
        if (level == null || viewer.level() !== level || level.getBlockEntity(site.blockPos) !== site ||
            !site.isAlly(viewer) || site.health <= 0
        ) {
            close()
            return
        }
        paint()
    }

    private fun paint() {
        val info = ItemStackBuilder.of(definition.icon)
            .setName(line(definition.displayName, ChatFormatting.YELLOW))
            .appendLore(line("生命 ${site.health}/${site.maxHealth(definition)}"))
        if (brewing) {
            info.appendLore(line("左侧暂存小麦，底部两排领取药水"))
            setSlot(0, upgradeButton(viewer, site, definition, ::paint))
            for ((index, recipe) in BrewRecipe.available.withIndex()) {
                val slot = 10 + index + (index / 5) * 4
                setSlot(slot, recipeButton(recipe))
            }
            val brewing = site.brewing
            val recipe = brewing.orders.firstOrNull()?.recipe
            val progress = ItemStackBuilder.of(Items.CLOCK)
                .setName(line(when {
                    recipe == null -> "等待炼制"
                    brewing.ticksRemaining == 0 -> "${recipe.title} · 等待仓库空位"
                    else -> "${recipe.title} · ${remaining(brewing.ticksRemaining)} 秒"
                }))
            val waiting = (brewing.orders.size - 1).coerceAtLeast(0)
            progress.appendLore(line("队列中有 $waiting 瓶等待炼制"))
            for ((index, order) in brewing.orders.asSequence().drop(1).take(5).withIndex()) {
                progress.appendLore(line("${index + 1}. ${order.recipe.title}"))
            }
            show(31, progress.build())
        } else {
            val wheat = TeamWarehouses.count(site.team, Items.WHEAT)
            val tier = GranaryWork.tier(wheat)
            info.appendLore(line("存粮 $wheat · ${tier.ordinal + 1} 档"))
                .appendLore(line("${tier.radius.toInt()} 格内回复 ${tier.heal.toInt()} 点生命"))
                .appendLore(line("每次治疗消耗 ${tier.cost} 小麦"))
                .appendLore(line("面包生产剩余 ${remaining(tier.breadTicks - site.granaryBreadTicks)} 秒"))
                .appendLore(line("消耗 3 小麦，满槽或缺粮时暂停"))
        }
        show(4, info.build())
        val remove = ItemStackBuilder.of(Items.TNT).setName(line("拆除建筑", ChatFormatting.RED)).build()
        setSlot(8, GuiElement(remove) { _, click, _, _ ->
            if (click.isLeft && !click.shift && site.demolish(viewer)) close()
        })
    }

    private fun recipeButton(recipe: BrewRecipe): GuiElement {
        val unlocked = recipe.rank <= site.buildingLevel
        val icon = if (unlocked) ItemStackBuilder.of(recipe.stack())
            else ItemStackBuilder.of(Items.BARRIER).setName(line("${recipe.title} · ${recipe.rank} 级解锁"))
        icon.appendLore(line("每瓶小麦 ×${recipe.wheat} · ${recipe.seconds} 秒"))
        if (unlocked) icon.appendLore(line("左键加 1 瓶，Shift + 左键最多加 5 瓶"))
        return GuiElement(icon.build()) { _, click, _, _ ->
            val level = site.level as? ServerLevel ?: return@GuiElement
            if (!unlocked || !click.isLeft || !site.isAlly(viewer) || viewer.level() !== level ||
                site.health <= 0 || level.getBlockEntity(site.blockPos) !== site
            ) return@GuiElement
            val (queued, message) = AgricultureWork.enqueue(site, level, recipe, if (click.shift) 5 else 1)
            viewer.displayClientMessage(line(message, if (queued) ChatFormatting.GREEN else ChatFormatting.RED), true)
            paint()
        }
    }

    private fun show(slot: Int, stack: ItemStack) = setSlot(slot, GuiElement(stack, GuiElementInterface.EMPTY_CALLBACK))

    private fun remaining(ticks: Int): Int = (ticks.coerceAtLeast(0) + 19) / 20

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle(color).withStyle { it.withItalic(false) }
}
