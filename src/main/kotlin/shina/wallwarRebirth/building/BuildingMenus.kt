package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchSurrender
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.shop.gui.ShopGui
import shina.wallwarRebirth.shop.match.BaseShop
import shina.wallwarRebirth.util.hideTooltip

object BuildingMenus {
    private const val LAST_STAND_SLOT = 45
    private val baseModuleSlots = intArrayOf(39, 40, 41)

    fun open(player: ServerPlayer, site: SiteCoreBlockEntity) {
        if (!SuperWeaponAim.allowsPanel(player, site)) return
        val definition = Buildings.byId(site.buildingId)
        if (definition == null) {
            player.sendSystemMessage(Component.literal("对局里要购买建筑核心再放置"))
            return
        }
        when (definition.id) {
            Buildings.BASE.id -> BaseShop.open(player, site)
            Buildings.MINERAL_REACTOR.id -> MineralReactorGui(player, site, definition).open()
            Buildings.GRANARY.id, Buildings.BREWING_SHED.id -> AgricultureGui(player, site, definition).open()
            Buildings.LIBRARY.id -> LibraryGui(player, site, definition).open()
            Buildings.ENCHANTING_TABLE.id -> EnchantingTableGui(player, site, definition).open()
            else -> BuildingPanelGui(player, site, definition).open()
        }
    }


    fun paintBaseShop(gui: ShopGui, site: SiteCoreBlockEntity) {
        val viewer = gui.player
        gui.setSlot(22, GuiElement(baseInfo(site), GuiElementInterface.EMPTY_CALLBACK))
        gui.setSlot(18, upgradeButton(viewer, site, Buildings.BASE) { paintBaseShop(gui, site) })
        val inTutorial = shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(viewer.level())
        if (BaseLastStand.active(site) || inTutorial) {
            val empty = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
            gui.setSlot(LAST_STAND_SLOT, GuiElement(empty, GuiElementInterface.EMPTY_CALLBACK))
        } else {
            gui.setSlot(LAST_STAND_SLOT, GuiElement(lastStandIcon()) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                BaseLastStand.activate(site, viewer)
                paintBaseShop(gui, site)
            })
        }
        Buildings.BASE.minerals().forEachIndexed { index, mineral ->
            gui.setSlot(29 + index, GuiElement(mineralIcon(site, mineral), GuiElementInterface.EMPTY_CALLBACK))
        }
        ModuleSlot.entries.forEachIndexed { index, slot ->
            gui.setSlot(baseModuleSlots[index], moduleButton(viewer, site, Buildings.BASE, slot, afterInstall = {
                if (slot == ModuleSlot.DIFFUSION) ProfessionEffects.refundBaseDiffusion(viewer, site)
                paintBaseShop(gui, site)
            }))
        }
        if (inTutorial) {
            val empty = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
            gui.setSlot(53, GuiElement(empty, GuiElementInterface.EMPTY_CALLBACK))
        } else {
            gui.setSlot(53, GuiElement(surrenderIcon(site)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                MatchSurrender.toggle(viewer)
                paintBaseShop(gui, site)
            })
        }
        gui.markDirty()
    }

    private fun baseInfo(site: SiteCoreBlockEntity): ItemStack {
        val definition = Buildings.BASE
        val builder = ItemStackBuilder.of(Items.BOOK)
            .setName(plain(definition.displayName, ChatFormatting.YELLOW))
        builder.appendLore(plain("类别：${definition.categoryText()}"))
        builder.appendLore(plain("等级：${site.buildingLevel}"))
        builder.appendLore(plain("生命：${site.health}/${definition.maxHealth(site.buildingLevel)}"))
        builder.appendLore(plain("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        if (BaseLastStand.active(site)) builder.appendLore(plain("${BaseLastStand.NAME}已发动", ChatFormatting.RED))
        val installed = ModuleSlot.entries.filterNot { site.moduleStack(it).isEmpty }.toSet()
        for (text in GameCopy.buildingLines(definition.id)) {
            builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, installed, definition.maxLevel))
        }
        return builder.build()
    }

    private fun lastStandIcon(): ItemStack = ItemStackBuilder.of(Items.NETHER_STAR)
        .setName(plain(BaseLastStand.NAME, ChatFormatting.GOLD))
        .appendLore(plain("左键发动，每局限 1 次", ChatFormatting.YELLOW))
        .appendLore(plain("矿物产量翻倍"))
        .appendLore(plain("全队获得唤灵杀手 III 剑，材质取决于基地等级"))
        .appendLore(plain("友方玩家 8 格内的唤灵获得速度 I、抗性提升 I"))
        .appendLore(plain("基地每秒扣 1 点生命，低于 20 点时可用资源抵扣", ChatFormatting.RED))
        .appendLore(plain("抵扣顺序：钻石 ×1 → 青金石、红石各 ×1", ChatFormatting.GRAY))
        .appendLore(plain("最后消耗铁锭、铜锭各 ×2"))
        .build()

    private fun surrenderIcon(site: SiteCoreBlockEntity): ItemStack {
        val (done, total) = MatchSurrender.counts(site.team)
        val builder = ItemStackBuilder.of(Items.RED_BANNER)
            .setName(plain("投降（$done/$total）", ChatFormatting.RED))
        builder.appendLore(plain("本队在线成员全部同意后，对方获胜"))
        val names = MatchSurrender.names(site.team)
        if (names.isEmpty()) {
            builder.appendLore(plain("还没有人同意"))
        } else {
            builder.appendLore(plain("已同意：" + names.joinToString("、")))
        }
        if (Match.phase != Match.Phase.FIGHT) {
            builder.appendLore(plain("观察和结算阶段不能投降"))
        }
        return builder.build()
    }

    private fun plain(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }
}
