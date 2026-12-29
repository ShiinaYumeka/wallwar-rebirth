package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchSurrender
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.gui.ShopGui
import shina.wallwarRebirth.shop.match.BaseShop
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.world.ArenaMaps
import java.util.UUID

object BuildingMenus {
    private const val LAST_STAND_SLOT = 45
    private const val LAST_STAND_CONFIRM_TICKS = 6 * MatchRules.TICKS_PER_SECOND
    private val baseModuleSlots = intArrayOf(39, 40, 41)
    private val lastStandArmed = HashMap<UUID, Pair<BlockPos, Long>>()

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
            lastStandArmed.remove(viewer.uuid)
            val empty = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
            gui.setSlot(LAST_STAND_SLOT, GuiElement(empty, GuiElementInterface.EMPTY_CALLBACK))
        } else {
            val armed = isLastStandArmed(viewer, site)
            gui.setSlot(LAST_STAND_SLOT, GuiElement(lastStandIcon(armed)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                if (!Match.isFight()) {
                    lastStandArmed.remove(viewer.uuid)
                    BaseLastStand.activate(site, viewer)
                    paintBaseShop(gui, site)
                    return@GuiElement
                }
                if (!isLastStandArmed(viewer, site)) {
                    val now = viewer.level().server.overworld().gameTime
                    lastStandArmed[viewer.uuid] = site.blockPos.immutable() to (now + LAST_STAND_CONFIRM_TICKS)
                    viewer.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, 1.4f)
                    viewer.showActionBar(plain("再次左键点击「${BaseLastStand.NAME}」确认发动（6 秒内有效，发动后不可撤销）", ChatFormatting.RED))
                    paintBaseShop(gui, site)
                    return@GuiElement
                }
                lastStandArmed.remove(viewer.uuid)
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

    private fun isLastStandArmed(viewer: ServerPlayer, site: SiteCoreBlockEntity): Boolean {
        val entry = lastStandArmed[viewer.uuid] ?: return false
        val now = viewer.level().server.overworld().gameTime
        if (entry.first != site.blockPos || now > entry.second) {
            lastStandArmed.remove(viewer.uuid)
            return false
        }
        return true
    }

    private fun baseInfo(site: SiteCoreBlockEntity): ItemStack {
        val definition = Buildings.BASE
        val builder = ItemStackBuilder.of(Items.BOOK)
            .setName(plain(definition.displayName, ChatFormatting.YELLOW))
        builder.appendLore(plain("类别：${definition.categoryText()}"))
        builder.appendLore(plain("等级：${site.buildingLevel}"))
        builder.appendLore(plain("生命：${site.health}/${definition.maxHealth(site.buildingLevel)}"))
        builder.appendLore(plain("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        val level = site.level
        if (level != null && !shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            val map = ArenaMaps.active()
            builder.appendLore(plain("本局地图：${map.name}（${map.subtitle}）", ChatFormatting.AQUA))
        }
        if (BaseLastStand.active(site)) builder.appendLore(plain("${BaseLastStand.NAME}已发动", ChatFormatting.RED))
        val installed = ModuleSlot.entries.filterNot { site.moduleStack(it).isEmpty }.toSet()
        for (text in GameCopy.buildingLines(definition.id)) {
            builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, installed, definition.maxLevel))
        }
        return builder.build()
    }

    private fun lastStandIcon(armed: Boolean): ItemStack {
        val title = Component.literal(
            if (armed) "再次左键确认发动「${BaseLastStand.NAME}」" else BaseLastStand.NAME,
        ).withStyle { style ->
            style.withColor(if (armed) ChatFormatting.RED else ChatFormatting.GOLD)
                .withItalic(false)
                .withBold(armed)
        }
        val builder = ItemStackBuilder.of(Items.NETHER_STAR)
            .setName(title)
            .appendLore(
                plain(
                    if (armed) "警告：发动后本局不可撤销，再次左键立即发动！" else "每局限 1 次 · 需左键点击两次确认发动",
                    if (armed) ChatFormatting.RED else ChatFormatting.YELLOW,
                ),
            )
            .appendLore(plain("矿物产量翻倍"))
            .appendLore(plain("全队获得唤灵杀手 III 剑，材质取决于基地等级"))
            .appendLore(plain("友方玩家 8 格内的唤灵获得速度 I、抗性提升 I"))
            .appendLore(plain("基地每秒扣 1 点生命，低于 20 点时可用资源抵扣", ChatFormatting.RED))
            .appendLore(plain("抵扣顺序：钻石 ×1 → 青金石、红石各 ×1", ChatFormatting.GRAY))
            .appendLore(plain("最后消耗铁锭、铜锭各 ×2"))
        val stack = builder.build()
        if (armed) stack[DataComponents.ENCHANTMENT_GLINT_OVERRIDE] = true
        return stack
    }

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
