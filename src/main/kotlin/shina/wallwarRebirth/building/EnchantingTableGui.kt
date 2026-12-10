package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound

class EnchantingTableGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(MenuType.GENERIC_9x4, viewer, false) {
    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)

    init {
        title = Component.literal(definition.displayName)
        for (slot in 0 until STORAGE_ORIGIN) setSlot(slot, blank)
        for (slot in 0 until STORAGE_SLOTS) {
            setSlotRedirect(
                STORAGE_ORIGIN + slot,
                FilterSlot(site.storage, slot) { it.`is`(Items.LAPIS_LAZULI) },
            )
        }
        paintButtons()
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site || site.health <= 0 ||
            (site.team.isNotEmpty() && !site.isAlly(viewer))
        ) {
            close()
            return
        }
        paintButtons()
    }

    private fun paintButtons() {
        setSlot(PROGRESS_SLOT, GuiElement(progressIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            if (site.demolish(viewer)) close()
        })
        setSlot(AUTO_SLOT, GuiElement(autoSwitchIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            site.enchantAutoOn = !site.enchantAutoOn
            site.setChanged()
            viewer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, if (site.enchantAutoOn) 1.2f else 0.8f)
            paintButtons()
        })
        setSlot(PLAYER_ENCHANT_SLOT, GuiElement(playerEnchantIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = EnchantingTableWork.enchantPlayer(site, viewer)
            viewer.sendSystemMessage(Component.literal(message).withStyle(if (ok) ChatFormatting.LIGHT_PURPLE else ChatFormatting.RED))
            if (!ok) viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
            paintButtons()
        })
        setSlot(LAPIS_HINT_SLOT, GuiElement(lapisHintIcon(), GuiElementInterface.EMPTY_CALLBACK))
    }

    private fun progressIcon(): ItemStack {
        val idx = (site.buildingLevel - 1).coerceIn(0, 2)
        val radius = MatchRules.ENCHANTING_TABLE_RADIUS[idx].toInt()
        val mobCost = MatchRules.ENCHANTING_TABLE_MOB_LAPIS[idx]
        val playerCost = MatchRules.ENCHANTING_TABLE_PLAYER_LAPIS
        return ItemStackBuilder.of(Items.BOOKSHELF)
            .setName(line("书架进度：${site.enchantBookshelves}/${MatchRules.ENCHANTING_TABLE_MAX_SHELVES}", ChatFormatting.LIGHT_PURPLE))
            .appendLore(line("当前等级：${site.buildingLevel} 级"))
            .appendLore(line("自动附魔半径 $radius 格"))
            .appendLore(line("唤灵消耗 $mobCost 青金石，含护甲时 ${mobCost * 2}"))
            .appendLore(line("玩家洗词条消耗：$playerCost 青金石"))
            .appendLore(line("由同队图书管理员搬运书架升级："))
            .appendLore(line("${MatchRules.ENCHANTING_TABLE_LV2_SHELVES} 个书架升 2 级，${MatchRules.ENCHANTING_TABLE_LV3_SHELVES} 个书架升 3 级（升级回 20 血）"))
            .build()
    }

    private fun infoIcon(): ItemStack {
        val builder = ItemStackBuilder.of(definition.icon)
            .setName(line("${definition.displayName}（${levelMark(site.buildingLevel)}级）", ChatFormatting.YELLOW))
        builder.appendLore(line("类别：${definition.categoryText()}"))
        builder.appendLore(line("生命：${site.health}/${site.maxHealth(definition)}"))
        builder.appendLore(line("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        for (text in GameCopy.buildingLines(definition.id)) {
            builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, maxLevel = definition.maxLevel))
        }
        return builder.build()
    }

    private fun autoSwitchIcon(): ItemStack {
        val on = site.enchantAutoOn
        val idx = (site.buildingLevel - 1).coerceIn(0, 2)
        val radius = MatchRules.ENCHANTING_TABLE_RADIUS[idx].toInt()
        val cost = MatchRules.ENCHANTING_TABLE_MOB_LAPIS[idx]
        return ItemStackBuilder.of(if (on) Items.LIME_DYE else Items.GRAY_DYE)
            .setName(line(if (on) "自动附魔：已开启" else "自动附魔：已关闭", if (on) ChatFormatting.GREEN else ChatFormatting.RED))
            .appendLore(line("点击切换开关"))
            .appendLore(line("开启时自动为 ${radius} 格内有装备己方唤灵附魔"))
            .appendLore(line("每只唤灵限 1 次，消耗 $cost 青金石"))
            .appendLore(line("含护甲时消耗 ${cost * 2} 青金石"))
            .appendLore(line("当前可用青金石：${EnchantingTableWork.countSiteLapis(site)} 个"))
            .build()
    }

    private fun playerEnchantIcon(): ItemStack {
        val cost = MatchRules.ENCHANTING_TABLE_PLAYER_LAPIS
        return ItemStackBuilder.of(Items.ENCHANTED_BOOK)
            .setName(line("玩家附魔（消耗 $cost 青金石）", ChatFormatting.AQUA))
            .appendLore(line("左键为主手的一件装备重新附魔"))
            .appendLore(line("使用当前 ${site.buildingLevel} 级附魔台词条池"))
            .appendLore(line("可重复洗词条，保留绑定和消失诅咒"))
            .appendLore(line("优先扣除背包青金石，不足再扣团队仓库"))
            .build()
    }

    private fun lapisHintIcon(): ItemStack = ItemStackBuilder.of(Items.LAPIS_LAZULI)
        .setName(line("青金石暂存槽", ChatFormatting.BLUE))
        .appendLore(line("自动附魔优先消耗此处青金石，不足再扣团队仓库"))
        .build()

    private fun demolishIcon(): ItemStack {
        val dropBooks = site.enchantBookshelves * MatchRules.ENCHANTING_TABLE_DROPPED_BOOKS_PER_SHELF
        val builder = ItemStackBuilder.of(Items.TNT)
            .setName(line("拆除", ChatFormatting.RED))
            .appendLore(line("不返还建造成本，槽内青金石掉在地上"))
        if (dropBooks > 0) {
            builder.appendLore(line("拆除后掉落 $dropBooks 本普通书，可放回大图书馆复用", ChatFormatting.YELLOW))
        }
        return builder.build()
    }

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }

    private companion object {
        const val PROGRESS_SLOT = 0
        const val INFO_SLOT = 4
        const val DEMOLISH_SLOT = 8
        const val AUTO_SLOT = 11
        const val PLAYER_ENCHANT_SLOT = 15
        const val LAPIS_HINT_SLOT = 22
        const val STORAGE_ORIGIN = 27
        const val STORAGE_SLOTS = 9
    }
}
