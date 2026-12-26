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
import shina.wallwarRebirth.contract.Ports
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
    if (definition.showsContainer || isProducer(definition)) MenuType.GENERIC_9x6 else MenuType.GENERIC_9x3,
    viewer,
    false,
) {
    private val producer = isProducer(definition)
    private val pillagerTower = definition.id == Buildings.PILLAGER.id
    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)

    init {
        title = Component.literal(definition.displayName)
        val decorated = if (definition.showsContainer) STORAGE_ORIGIN else size
        for (slot in 0 until decorated) setSlot(slot, blank)
        if (definition.showsContainer) {
            for (slot in 0 until site.storage.containerSize) {
                setSlotRedirect(STORAGE_ORIGIN + slot, Slot(site.storage, slot, 0, 0))
            }
        }
        if (producer) {
            MATERIAL_SLOTS.forEachIndexed { index, slot ->
                setSlotRedirect(slot, FilterSlot(site.barracksMaterials, index) { BarracksSlots.acceptsMaterial(it, wheat = pillagerTower) })
            }
            paintLegacyStorage()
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
        if (producer) paintLegacyStorage()
        paintButtons()
    }

    private fun paintLegacyStorage() {
        // Keep materials from the old 16-slot panels accessible until they are used or withdrawn.
        for (index in MATERIAL_SLOTS.size until site.barracksMaterials.containerSize) {
            val slot = 9 + index - MATERIAL_SLOTS.size
            val alreadyShown = getSlotRedirect(slot) != null
            val occupied = !site.barracksMaterials.getItem(index).isEmpty
            if (occupied && !alreadyShown) setSlotRedirect(slot, FilterSlot(site.barracksMaterials, index) { false })
            if (!occupied && alreadyShown) setSlot(slot, blank)
        }
    }

    private fun paintButtons() {
        setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, clickType, _, _ ->
            if (!clickType.isLeft || clickType.shift) return@GuiElement
            if (site.demolish(viewer)) close()
        })
        if (definition.id == Buildings.RELAY.id) {
            if (!SuperWeaponAim.reconActive(viewer)) setSlot(ACTION_SLOT, GuiElement(openShopIcon()) { _, clickType, _, _ ->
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
            setSlot(UPGRADE_SLOT, GuiElement(callIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft) return@GuiElement
                val world = site.level as? ServerLevel ?: return@GuiElement
                val (ok, message) = Relay.summon(site, world, viewer.uuid, all = clickType.shift)
                viewer.sendSystemMessage(Component.literal(message))
                viewer.playNotifySound(
                    if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO,
                    SoundSource.PLAYERS,
                    1f,
                    1f,
                )
            })
            return
        }
        if (definition.id == Buildings.FARMLAND.id) {
            setSlot(ACTION_SLOT, GuiElement(farmCallIcon()) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                val world = site.level as? ServerLevel ?: return@GuiElement
                val (ok, message) = FarmlandWork.call(site, world, viewer.uuid)
                viewer.sendSystemMessage(Component.literal(message))
                viewer.playNotifySound(
                    if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO,
                    SoundSource.PLAYERS,
                    1f,
                    1f,
                )
            })
        }
        if (definition.upgrades.isNotEmpty()) setSlot(UPGRADE_SLOT, upgradeButton(viewer, site, definition, ::paintButtons))
        if (definition.acceptsModules) paintModules()
        if (SuperWeapons.isSuperWeapon(definition.id)) {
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

    private fun paintModules() {
        val slots = if (producer) PRODUCER_MODULE_SLOTS else DEFENSE_MODULE_SLOTS
        ModuleSlot.entries.forEachIndexed { index, slot ->
            if (slot == ModuleSlot.DIFFUSION && !definition.acceptsDiffusion) return@forEachIndexed
            val releasePicker = if (definition.id == Buildings.BARRACKS.id && slot == ModuleSlot.SECONDARY) {
                ::openReleaseCount
            } else null
            setSlot(slots[index], moduleButton(viewer, site, definition, slot, ::paintButtons, releasePicker))
        }
    }

    private fun openReleaseCount() {
        close()
        viewer.level().server.execute { ReleaseCountGui(viewer, site).open() }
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
                val refusal = productionRefusal(monster)
                if (refusal != null) {
                    viewer.sendSystemMessage(line(refusal))
                    return@GuiElement
                }
                if (!monster.productionReady) {
                    viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                    return@GuiElement
                }
                if (site.producedMonster != monster.id) {
                    site.producedMonster = monster.id
                    site.actionAge = 0
                    site.setChanged()
                    viewer.sendSystemMessage(Component.literal("生产切换为${monster.displayName}，重新计时"))
                }
                Ports.gameplayEvents.onBarracksSelectMonster(viewer, site, monster)
                paintButtons()
            })
        }
    }

    private fun monsterIcon(monster: MonsterDefinition): ItemStack {
        val refusal = productionRefusal(monster)
        if (refusal != null) {
            return ItemStackBuilder.of(Items.BARRIER)
                .setName(line(monster.displayName, ChatFormatting.RED))
                .appendLore(line(refusal))
                .build()
        }
        val selected = site.producedMonster == monster.id
        val lore = buildList {
            if (selected) add(line("当前生产", ChatFormatting.GREEN))
            for (text in monster.detailLines(site.buildingLevel)) {
                add(DescriptionStyle.styled(text, site.buildingLevel, maxLevel = 3))
            }
            for (cost in monster.cost) add(line("${cost.name} ×${cost.count}"))
            if (BarracksWork.enhances(site, monster)) {
                add(line("博士的僵尸：建筑伤害 +1"))
                add(line("生命上限 ${MatchRules.EDGAR_ZOMBIE_HEALTH.toInt()}"))
                add(line("外观为僵尸村民"))
            }
            add(line("生产间隔：${MatchRules.secondsText(BarracksWork.productionTicks(site, monster))} 秒"))
        }
        val seconds = productionSeconds(BarracksWork.productionTicks(site, monster), site.actionAge)
        val stack = ItemStackBuilder.of(monster.egg)
            .setName(line(monster.displayName, if (selected) ChatFormatting.GREEN else ChatFormatting.YELLOW))
            .setLore(lore)
            .build()
        if (selected) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        if (selected) stack.withCountdownCount(seconds)
        return stack
    }

    private fun openShopIcon(): ItemStack =
        ItemStackBuilder.of(Items.EMERALD)
            .setName(line("打开商店", ChatFormatting.GREEN))
            .build()

    private fun callIcon(): ItemStack =
        ItemStackBuilder.of(Items.BELL)
            .setName(line("召集矿工", ChatFormatting.GOLD))
            .appendLore(line("左键召集最近的 1 只空闲矿工"))
            .appendLore(line("Shift + 左键召集全部空闲矿工"))
            .appendLore(line("解除矿工原有的跟随，到达后交矿并就近采矿"))
            .build()

    private fun farmCallIcon(): ItemStack =
        ItemStackBuilder.of(Items.BELL)
            .setName(line("召集村民", ChatFormatting.GOLD))
            .appendLore(line("召集最近的无职业友方村民"))
            .appendLore(line("赶到后成为农民并优先照看此农田"))
            .appendLore(line("也可直接右键任意村民打开指派界面"))
            .build()

    private fun infoIcon(): ItemStack {
        val builder = ItemStackBuilder.of(definition.icon)
            .setName(line("${definition.displayName}（${levelMark(site.buildingLevel)}级）", ChatFormatting.YELLOW))
        builder.appendLore(line("类别：${definition.categoryText()}"))
        builder.appendLore(line("生命：${site.health}/${site.maxHealth(definition)}"))
        builder.appendLore(line("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        site.colony?.let { builder.appendLore(line(it.status(site))) }
        if ((producer || site.colony != null && !site.diffuse.isEmpty) && ReinforcementLoad.paused(viewer.level())) {
            builder.appendLore(line(if (producer) "当前负载较高，自动出兵暂缓" else "当前负载较高，溢出蜂暂缓出征", ChatFormatting.YELLOW))
        }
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
            val refusal = productionRefusal(monster)
            if (refusal != null) {
                builder.appendLore(line("生产暂停：$refusal"))
            } else {
                builder.appendLore(line("当前间隔：${MatchRules.secondsText(BarracksWork.productionTicks(site, monster))} 秒"))
            }
        }
        val built = builder.build()
        if (definition.id == Buildings.PILLAGER.id) {
            OminousBanners.apply(built, viewer.registryAccess())
        }
        return built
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
        val title = if (teleport) "传送" else "开炮"
        val ready = SuperWeapons.ready(site) && Match.phase == Match.Phase.FIGHT
        val builder = ItemStackBuilder.of(Items.TARGET)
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
        val builder = ItemStackBuilder.of(Items.BELL)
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

    private fun productionRefusal(monster: MonsterDefinition): String? = when {
        site.buildingLevel < monster.rank -> "需要${monster.rank}级${if (pillagerTower) "哨塔" else "兵营"}"
        BarracksWork.workshopLocked(site, monster) -> "需要己方有一座仍存在的晶核工坊"
        BarracksWork.brewingLocked(site, monster) -> "需要己方有一座仍存在的酿造药棚"
        else -> null
    }

    private fun marchIcon(): ItemStack {
        val marching = site.marching
        return ItemStackBuilder.of(if (marching) Items.EMERALD else Items.REDSTONE)
            .setName(line(if (marching) "出征" else "休整", if (marching) ChatFormatting.GREEN else ChatFormatting.RED))
            .appendLore(line(if (marching) "正在出征，点击切换为休整" else "已停摆，点击切换为出征"))
            .build()
    }

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }

    private companion object {
        const val UPGRADE_SLOT = 0
        const val INFO_SLOT = 4
        const val DEMOLISH_SLOT = 8
        const val ACTION_SLOT = 22
        const val STORAGE_ORIGIN = 18
        const val MARCH_SLOT = 53
        const val HOLD_SLOT = 52
        val MATERIAL_SLOTS = intArrayOf(18, 19, 20, 27, 28, 29, 36, 37, 38)
        val PRODUCTION_SLOTS = intArrayOf(22, 23, 24, 25, 26, 31, 32, 33, 34, 35, 40, 41, 42, 43, 44)
        val DEFENSE_MODULE_SLOTS = intArrayOf(20, 22, 24)
        val PRODUCER_MODULE_SLOTS = intArrayOf(45, 46, 47)
    }
}

private fun isProducer(definition: BuildingDefinition): Boolean =
    definition.id == Buildings.BARRACKS.id || definition.id == Buildings.PILLAGER.id
