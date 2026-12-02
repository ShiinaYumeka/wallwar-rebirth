package shina.wallwarRebirth.building

import eu.pb4.sgui.api.ClickType
import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Item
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
    private const val LAST_STAND_SLOT = 20

    fun open(player: ServerPlayer, site: SiteCoreBlockEntity) {
        val definition = Buildings.byId(site.buildingId)
        if (definition == null) {
            player.sendSystemMessage(Component.literal("对局里要购买建筑核心再放置"))
            return
        }
        if (definition.id == Buildings.MINERAL_REACTOR.id) {
            MineralReactorGui(player, site, definition).open()
        } else {
            BuildingPanelGui(player, site, definition).open()
        }
    }


    fun paintBaseShop(gui: ShopGui, site: SiteCoreBlockEntity) {
        val viewer = gui.player
        gui.setSlot(18, GuiElement(baseInfo(site), GuiElementInterface.EMPTY_CALLBACK))
        gui.setSlot(19, GuiElement(baseUpgrade(site)) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            site.tryUpgrade(viewer)
            paintBaseShop(gui, site)
        })
        if (BaseLastStand.active(site)) {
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
            if (index >= 5) return@forEachIndexed
            gui.setSlot(27 + index, GuiElement(baseMineral(site, mineral), GuiElementInterface.EMPTY_CALLBACK))
        }
        gui.setSlot(36, GuiElement(baseModule(site, ModuleSlot.PRIMARY, "强化槽")) { _, click, _, _ ->
            baseModuleClick(gui, site, ModuleSlot.PRIMARY, click)
        })
        gui.setSlot(37, GuiElement(baseModule(site, ModuleSlot.SECONDARY, "强化槽 II")) { _, click, _, _ ->
            baseModuleClick(gui, site, ModuleSlot.SECONDARY, click)
        })
        gui.setSlot(38, GuiElement(baseModule(site, ModuleSlot.DIFFUSION, "扩散槽")) { _, click, _, _ ->
            baseModuleClick(gui, site, ModuleSlot.DIFFUSION, click)
        })
        gui.setSlot(53, GuiElement(surrenderIcon(site)) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            MatchSurrender.toggle(viewer)
            paintBaseShop(gui, site)
        })
    }

    private fun baseModuleClick(gui: ShopGui, site: SiteCoreBlockEntity, slot: ModuleSlot, click: ClickType) {
        val viewer = gui.player
        val cursor = viewer.containerMenu.carried
        if (click.shift || click.isRight) {
            if (!site.moduleStack(slot).isEmpty) viewer.sendSystemMessage(Component.literal("这个模块不能拆卸"))
            return
        }
        if (!click.isLeft) return
        if (!cursor.isEmpty && !site.moduleStack(slot).isEmpty) {
            viewer.sendSystemMessage(Component.literal("这个模块不能拆卸"))
            return
        }
        if (cursor.isEmpty) return
        val refusal = site.moduleRefusal(slot, cursor)
        if (refusal != null) {
            viewer.sendSystemMessage(Component.literal(refusal))
            return
        }
        val previous = site.exchangeModule(slot, cursor)
        viewer.containerMenu.carried = previous
        viewer.containerMenu.broadcastChanges()
        if (slot == ModuleSlot.DIFFUSION) {
            if (previous.isEmpty) ProfessionEffects.refundBaseDiffusion(viewer, site)
            gui.close()
            viewer.level().server.execute { BaseShop.open(viewer, site, BaseShop.Page.BASE) }
        } else {
            paintBaseShop(gui, site)
        }
    }

    private fun baseUpgrade(site: SiteCoreBlockEntity): ItemStack {
        val definition = Buildings.BASE
        val builder = ItemStackBuilder.of(Items.ANVIL)
            .setName(plain(if (site.buildingLevel >= definition.maxLevel) "已满级" else "升级", ChatFormatting.YELLOW))
        for (upgrade in definition.upgrades) {
            val color = if (upgrade.toLevel == site.buildingLevel + 1) ChatFormatting.YELLOW else ChatFormatting.GRAY
            builder.appendLore(plain(upgrade.describe(), color))
        }
        return builder.build()
    }

    private fun baseInfo(site: SiteCoreBlockEntity): ItemStack {
        val definition = Buildings.BASE
        val builder = ItemStackBuilder.of(Items.BOOK)
            .setName(plain(definition.displayName, ChatFormatting.YELLOW))
        builder.appendLore(plain("类别：${definition.categoryText()}"))
        builder.appendLore(plain("等级：${site.buildingLevel}"))
        builder.appendLore(plain("生命：${site.health}/${definition.maxHealth(site.buildingLevel)}"))
        builder.appendLore(plain("队伍：${site.team.ifEmpty { "无" }}"))
        if (BaseLastStand.active(site)) builder.appendLore(plain("${BaseLastStand.NAME}已发动", ChatFormatting.RED))
        val installed = ModuleSlot.entries.filterNot { site.moduleStack(it).isEmpty }.toSet()
        for (text in GameCopy.buildingLines(definition.id)) {
            builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, installed, definition.maxLevel))
        }
        return builder.build()
    }

    private fun baseModule(site: SiteCoreBlockEntity, slot: ModuleSlot, label: String): ItemStack {
        val filled = site.moduleStack(slot)
        val builder = if (filled.isEmpty) {
            ItemStackBuilder.of(emptyPane(slot))
        } else {
            ItemStackBuilder.of(filled)
        }
        builder.setName(plain(label, ChatFormatting.YELLOW))
        if (filled.isEmpty) builder.appendLore(plain("左键放入${moduleName(slot)}"))
        val moduleColor = if (filled.isEmpty) ChatFormatting.GRAY else ChatFormatting.GREEN
        for (text in BuildingModuleEffects.lines(Buildings.BASE, slot)) builder.appendLore(plain(text, moduleColor))
        return builder.build()
    }

    private fun baseMineral(site: SiteCoreBlockEntity, mineral: MineralOutput): ItemStack {
        val unlocked = site.buildingLevel >= mineral.minLevel
        val interval = site.intervalOf(mineral)
        val builder = ItemStackBuilder.of(mineral.item)
            .setName(plain(mineral.name, if (unlocked) ChatFormatting.YELLOW else ChatFormatting.GRAY))
        when {
            !unlocked -> builder.appendLore(plain("尚未解锁"))
            interval == null -> builder.appendLore(plain("不生成"))
            else -> builder.appendLore(plain(mineral.describe(interval, site.diamondPercent(mineral), site.outputCount(mineral))))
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

internal fun emptyPane(slot: ModuleSlot): Item = when (slot) {
    ModuleSlot.PRIMARY -> Items.LIGHT_BLUE_STAINED_GLASS_PANE
    ModuleSlot.SECONDARY -> Items.BLUE_STAINED_GLASS_PANE
    ModuleSlot.DIFFUSION -> Items.PURPLE_STAINED_GLASS_PANE
}

internal fun moduleName(slot: ModuleSlot): String = when (slot) {
    ModuleSlot.PRIMARY -> "强化模块"
    ModuleSlot.SECONDARY -> "强化模块 2"
    ModuleSlot.DIFFUSION -> "扩散模块"
}
