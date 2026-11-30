package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.BaseShop
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound

class BuildingPanelGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(
    if (definition.showsContainer || isProducer(definition)) MenuType.GENERIC_9x6 else MenuType.GENERIC_9x2,
    viewer,
    false,
) {
    private val producer = isProducer(definition)
    private val pillagerTower = definition.id == Buildings.PILLAGER.id

    init {
        title = Component.literal(definition.displayName)
        val glass = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
        val decorated = when {
            producer -> size
            definition.showsContainer -> STORAGE_ORIGIN
            else -> size
        }
        for (slot in 0 until decorated) {
            setSlot(slot, GuiElement(glass, GuiElementInterface.EMPTY_CALLBACK))
        }
        if (definition.showsContainer) {
            for (slot in 0 until site.storage.containerSize) {
                setSlotRedirect(STORAGE_ORIGIN + slot, Slot(site.storage, slot, 0, 0))
            }
        }
        if (producer) {
            for (row in 0 until 4) {
                for (column in 0 until 4) {
                    val guiSlot = STORAGE_ORIGIN + row * 9 + column
                    setSlotRedirect(guiSlot, FilterSlot(site.barracksMaterials, row * 4 + column) { BarracksSlots.acceptsMaterial(it, wheat = definition.id == Buildings.PILLAGER.id) })
                }
            }
        }
        paintButtons()
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site) {
            close()
            return
        }
        paintButtons()
    }

    private fun paintButtons() {
        if (definition.category == BuildingCategory.CORE) {
            setSlot(UPGRADE_SLOT, GuiElement(shopIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                close()
                viewer.level().server.execute { BaseShop.open(viewer, site) }
            })
            setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
            return
        }
        if (definition.id == Buildings.RELAY.id) {
            setSlot(0, GuiElement(openShopIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                val world = site.level as? ServerLevel ?: return@GuiElement
                val base = Relay.teamBase(world, site.team)
                if (base == null) {
                    viewer.sendSystemMessage(Component.literal("基地不在"))
                    return@GuiElement
                }
                close()
                viewer.level().server.execute { BaseShop.open(viewer, base) }
            })
            setSlot(8, GuiElement(callIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                val world = site.level as? ServerLevel
                if (world == null || !Relay.summon(site, world)) {
                    viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                }
            })
            setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
            setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                if (site.demolish(viewer)) close()
            })
            return
        }
        if (definition.id == Buildings.FARMLAND.id) {
            setSlot(0, GuiElement(farmCallIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                val world = site.level as? ServerLevel
                if (world == null || !FarmlandWork.call(site, world)) {
                    viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                }
            })
            setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
            setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                if (site.demolish(viewer)) close()
            })
            return
        }
        if (definition.maxLevel > 1) {
            setSlot(UPGRADE_SLOT, GuiElement(upgradeIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                close()
                viewer.level().server.execute { UpgradePanelGui(viewer, site, definition).open() }
            })
        }
        setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, clickType, _, _ ->
            if (!clickType.isLeft || clickType.shift) return@GuiElement
            if (site.demolish(viewer)) close()
        })
        if (definition.teamUnique) {
            setSlot(ACTION_SLOT, GuiElement(superWeaponIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                useSuperWeapon()
            })
        }
        if (definition.id == Buildings.CRYSTAL_FURNACE.id) {
            setSlot(ACTION_SLOT, GuiElement(furnaceSwitchIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                CrystalFurnaceWork.toggle(site, viewer)
                paintButtons()
            })
        }
        if (producer) {
            paintProduction()
            setSlot(MARCH_SLOT, GuiElement(marchIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                site.marching = !site.marching
                site.setChanged()
                paintButtons()
            })
        }
        if (pillagerTower) {
            setSlot(HOLD_SLOT, GuiElement(holdIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                site.holding = !site.holding
                if (site.holding) {
                    site.holdEpoch++
                    shina.wallwarRebirth.monster.SummonedUnits.recallHold(site)
                }
                site.setChanged()
                shina.wallwarRebirth.monster.SummonedUnits.reassertHome(site)
                paintButtons()
            })
        }
    }

    private fun paintProduction() {
        val monsters = Monsters.selectable(
            if (pillagerTower) shina.wallwarRebirth.monster.MonsterSource.TOWER
            else shina.wallwarRebirth.monster.MonsterSource.BARRACKS,
        )
        monsters.forEachIndexed { index, monster ->
            val slot = PRODUCTION_SLOTS.getOrElse(index) { return@forEachIndexed }
            setSlot(slot, GuiElement(monsterIcon(monster)) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                if (!monster.productionReady) {
                    viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                    return@GuiElement
                }
                if (site.buildingLevel < monster.rank) {
                    viewer.sendSystemMessage(Component.literal(rankShortage()))
                    return@GuiElement
                }
                if (site.producedMonster != monster.id) {
                    site.producedMonster = monster.id
                    site.actionAge = 0
                    site.setChanged()
                    viewer.sendSystemMessage(Component.literal("已改为生产${monster.displayName}，这一轮重新计时"))
                }
                paintButtons()
            })
        }
    }

    private fun monsterIcon(monster: MonsterDefinition): ItemStack {
        val selected = site.producedMonster == monster.id
        val lore = buildList {
            if (selected) add(line("当前生产", ChatFormatting.GREEN))
            if (site.buildingLevel < monster.rank) add(line(rankShortage()))
            for (text in monster.detailLines(site.buildingLevel)) {
                add(DescriptionStyle.styled(text, site.buildingLevel, maxLevel = 3))
            }
            if (BarracksWork.enhances(site, monster)) {
                add(line("埃德加博士强化：对建筑额外造成1点伤害"))
            }
            if (BarracksWork.enhances(site, monster) || (pillagerTower && site.holding)) {
                add(line("当前生产间隔：${MatchRules.secondsText(BarracksWork.productionTicks(site, monster))}秒"))
            }
        }
        val stack = ItemStackBuilder.of(monster.egg)
            .setName(line(monster.displayName, if (selected) ChatFormatting.GREEN else ChatFormatting.YELLOW))
            .setLore(lore)
            .build()
        if (selected) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        if (selected && producer) showRemainingSeconds(stack, monster)
        return stack
    }

    private fun showRemainingSeconds(stack: ItemStack, monster: MonsterDefinition) {
        val interval = BarracksWork.productionTicks(site, monster)
        val remainingTicks = (interval - site.actionAge).coerceAtLeast(0)
        val seconds = ((remainingTicks + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND)
            .coerceAtLeast(1)
        val count = seconds.coerceAtMost(MAX_DISPLAY_STACK)
        stack.set(DataComponents.MAX_STACK_SIZE, count)
        stack.count = count
    }

    private fun openShopIcon(): ItemStack =
        ItemStackBuilder.of(Items.EMERALD)
            .setName(line("打开商店", ChatFormatting.GREEN))
            .appendLore(line("打开本队基地商店"))
            .build()

    private fun callIcon(): ItemStack =
        ItemStackBuilder.of(Items.BELL)
            .setName(line("召集", ChatFormatting.GOLD))
            .appendLore(line("召最近的我方矿工到这里"))
            .appendLore(line("赶到后交掉身上的矿，再去挖"))
            .build()

    private fun farmCallIcon(): ItemStack =
        ItemStackBuilder.of(Items.BELL)
            .setName(line("召集", ChatFormatting.GOLD))
            .appendLore(line("召最近的我方无职业唤灵·村民到这里"))
            .appendLore(line("赶到后成为农民"))
            .build()

    private fun shopIcon(): ItemStack =
        ItemStackBuilder.of(Items.EMERALD)
            .setName(line("商店", ChatFormatting.GREEN))
            .appendLore(line("建筑核心、强化、装备"))
            .appendLore(line("只在战斗阶段可以购买"))
            .build()

    private fun infoIcon(): ItemStack {
        val builder = ItemStackBuilder.of(definition.icon)
            .setName(line("${definition.displayName}（${levelMark(site.buildingLevel)}级）", ChatFormatting.YELLOW))
        builder.appendLore(line("类别：${definition.categoryText()}"))
        builder.appendLore(line("等级：${site.buildingLevel}"))
        builder.appendLore(line("生命：${site.health}/${definition.maxHealth(site.buildingLevel)}"))
        builder.appendLore(line("队伍：${site.team.ifEmpty { "无" }}"))
        val installed = ModuleSlot.entries.filterNot { site.moduleStack(it).isEmpty }.toSet()
        val copy = GameCopy.buildingLines(definition.id)
        if (copy.isNotEmpty()) {
            for (text in copy) {
                builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, installed, definition.maxLevel))
            }
        } else if (definition.summary.isNotEmpty()) {
            builder.appendLore(line(definition.summary))
        }
        if (definition.id == Buildings.CRYSTAL_FURNACE.id) {
            for (line in CrystalFurnaceWork.infoLines(site)) builder.appendLore(line(line))
        }
        if (producer) {
            val monster = Monsters.byId(site.producedMonster) ?: if (pillagerTower) Monsters.PILLAGER else Monsters.ZOMBIE
            builder.appendLore(line("当前生产：${monster.displayName}"))
            builder.appendLore(line("当前间隔：${MatchRules.secondsText(BarracksWork.productionTicks(site, monster))} 秒"))
        }
        val built = builder.build()
        if (definition.id == Buildings.PILLAGER.id) {
            OminousBanners.apply(built, viewer.registryAccess())
        }
        return built
    }

    private fun upgradeIcon(): ItemStack {
        val builder = ItemStackBuilder.of(Items.EXPERIENCE_BOTTLE)
            .setName(line(if (site.buildingLevel >= definition.maxLevel) "已满级" else "升级", ChatFormatting.YELLOW))
        for (upgrade in definition.upgrades) {
            val color = if (upgrade.toLevel == site.buildingLevel + 1) ChatFormatting.YELLOW else ChatFormatting.GRAY
            builder.appendLore(line(upgrade.describe(), color))
        }
        return builder.build()
    }

    private fun useSuperWeapon() {
        if (Match.phase != Match.Phase.FIGHT) return
        if (!SuperWeapons.ready(site)) return
        val teleport = definition.id == Buildings.TELEPORT_SPIRE.id
        close()
        SuperWeaponAim.tryStart(site, viewer, teleport)
    }

    private fun superWeaponIcon(): ItemStack {
        val teleport = definition.id == Buildings.TELEPORT_SPIRE.id
        val icon = if (teleport) Items.AMETHYST_SHARD else Items.TNT
        val title = if (teleport) "传送" else "开炮"
        val ready = SuperWeapons.ready(site) && Match.phase == Match.Phase.FIGHT
        val builder = ItemStackBuilder.of(if (ready) icon else Items.BARRIER)
            .setName(line(title, if (ready) ChatFormatting.YELLOW else ChatFormatting.GRAY))
        if (Match.phase != Match.Phase.FIGHT) {
            builder.appendLore(line("只有战斗阶段能用"))
        } else if (!SuperWeapons.ready(site)) {
            val seconds = (site.weaponCooldown + MatchRules.TICKS_PER_SECOND - 1) / MatchRules.TICKS_PER_SECOND
            builder.appendLore(line("冷却剩余 $seconds 秒"))
        } else {
            builder.appendLore(line("进入旁观视角选定地表位置"))
        }
        return builder.build()
    }

    private fun furnaceSwitchIcon(): ItemStack {
        val on = site.crystalFurnaceOn
        val canToggleOn = Match.isFight()
        val builder = ItemStackBuilder.of(if (on) Items.REDSTONE_TORCH else Items.LEVER)
            .setName(line(if (on) "关闭" else "开启", if (on) ChatFormatting.RED else if (canToggleOn) ChatFormatting.GREEN else ChatFormatting.GRAY))
        builder.appendLore(line(if (on) "已开启" else "已关闭"))
        if (!on && !canToggleOn) {
            builder.appendLore(line("只有战斗阶段能开启"))
        } else if (on) {
            builder.appendLore(line("关闭后不再开始新批次，正在转化的那批会做完"))
        } else {
            builder.appendLore(line("开启后自动从团队仓库扣料转化"))
        }
        return builder.build()
    }

    private fun demolishIcon(): ItemStack =
        ItemStackBuilder.of(Items.TNT)
            .setName(line("拆除", ChatFormatting.RED))
            .appendLore(line("不返还购买或升级花掉的材料，容器物品掉在地上"))
            .build()

    private fun holdIcon(): ItemStack {
        val holding = site.holding
        return ItemStackBuilder.of(if (holding) Items.SHIELD else Items.IRON_AXE)
            .setName(line(if (holding) "固守" else "掠夺", if (holding) ChatFormatting.AQUA else ChatFormatting.GOLD))
            .appendLore(line(if (holding) "正在固守，点击切换为掠夺" else "正在掠夺，点击切换为固守"))
            .appendLore(line("固守期间生产间隔延长50%"))
            .build()
    }

    private fun rankShortage(): String = if (pillagerTower) "哨塔等级不够" else "兵营等级不够"

    private fun marchIcon(): ItemStack {
        val marching = site.marching
        return ItemStackBuilder.of(if (marching) Items.EMERALD else Items.REDSTONE)
            .setName(line(if (marching) "出征" else "休整", if (marching) ChatFormatting.GREEN else ChatFormatting.RED))
            .appendLore(line(if (marching) "正在出征，点击切换为休整" else "已停摆，点击切换为出征"))
            .build()
    }

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }

    companion object {
        const val UPGRADE_SLOT = 2
        const val INFO_SLOT = 4
        const val DEMOLISH_SLOT = 6
        const val ACTION_SLOT = 8
        const val STORAGE_ORIGIN = 18
        const val MARCH_SLOT = 53
        const val HOLD_SLOT = 52
        val PRODUCTION_SLOTS = intArrayOf(23, 24, 25, 26, 32, 33, 34, 35, 41, 42, 43, 44)
        const val MAX_DISPLAY_STACK = 99
    }
}

private fun isProducer(definition: BuildingDefinition): Boolean =
    definition.id == Buildings.BARRACKS.id || definition.id == Buildings.PILLAGER.id
