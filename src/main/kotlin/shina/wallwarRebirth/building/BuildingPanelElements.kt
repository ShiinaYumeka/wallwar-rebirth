package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.ceil

internal fun upgradeButton(
    viewer: ServerPlayer,
    site: SiteCoreBlockEntity,
    definition: BuildingDefinition,
    repaint: () -> Unit,
): GuiElement {
    val level = site.buildingLevel
    val maxed = level >= definition.maxLevel
    val builder = ItemStackBuilder.of(Items.EXPERIENCE_BOTTLE)
        .setCount(level.coerceAtLeast(1))
        .setName(panelLine(if (maxed) "已满级" else "升级至 ${level + 1} 级", if (maxed) ChatFormatting.GREEN else ChatFormatting.YELLOW))
        .appendLore(panelLine("当前等级：$level/${definition.maxLevel}"))
    if (!maxed) {
        val preview = upgradePreviewLines(definition, level, level + 1)
        if (preview.isNotEmpty()) {
            builder.appendLore(panelLine("下级提升：", ChatFormatting.AQUA))
            for (text in preview) builder.appendLore(panelLine("· $text", ChatFormatting.GREEN))
        }
    }
    for (upgrade in definition.upgrades) {
        val color = if (upgrade.toLevel == level + 1) ChatFormatting.YELLOW else ChatFormatting.GRAY
        builder.appendLore(panelLine(upgrade.describe(), color))
    }
    if (!maxed) builder.appendLore(panelLine("左键立即升级", ChatFormatting.YELLOW))
    return GuiElement(builder.build()) { _, click, _, _ ->
        if (click.isLeft && !click.shift && site.isAlly(viewer) && site.tryUpgrade(viewer)) repaint()
    }
}

internal fun moduleButton(
    viewer: ServerPlayer,
    site: SiteCoreBlockEntity,
    definition: BuildingDefinition,
    slot: ModuleSlot,
    afterInstall: () -> Unit,
    chooseReleaseCount: (() -> Unit)? = null,
): GuiElement {
    val filled = site.moduleStack(slot)
    val name = moduleName(slot)
    val builder = ItemStackBuilder.of(if (filled.isEmpty) ItemStack(emptyPane(slot)) else filled)
        .setName(panelLine(name, if (filled.isEmpty) ChatFormatting.YELLOW else ChatFormatting.GREEN))
    if (filled.isEmpty) {
        builder.appendLore(panelLine("状态：未装配", ChatFormatting.GRAY))
        builder.appendLore(panelLine("鼠标拿起「$name」左键点击此槽装配", ChatFormatting.YELLOW))
        builder.appendLore(panelLine("装配后不可拆卸", ChatFormatting.RED))
    } else {
        builder.appendLore(panelLine("状态：已装配（不可拆卸）", ChatFormatting.GREEN))
    }
    val moduleColor = if (filled.isEmpty) ChatFormatting.GRAY else ChatFormatting.GREEN
    for (text in BuildingModuleEffects.lines(definition, slot)) builder.appendLore(panelLine(text, moduleColor))
    if (chooseReleaseCount != null) {
        builder.appendLore(panelLine("装配后空手左键可设定放出轮数", ChatFormatting.AQUA))
        builder.appendLore(panelLine("当前放出：${site.releaseCount.coerceAtLeast(MatchRules.BARRACKS_RELEASE_MIN)} 轮", ChatFormatting.WHITE))
    }
    return GuiElement(builder.build()) { _, click, _, _ ->
        if (!site.isAlly(viewer) || site.isRemoved || site.health <= 0) return@GuiElement
        val installed = !site.moduleStack(slot).isEmpty
        val menu = viewer.containerMenu
        val cursor = menu.carried
        if (click.shift || click.isRight || (!cursor.isEmpty && installed)) {
            if (installed) viewer.sendSystemMessage(Component.literal("这个模块不能拆卸"))
            return@GuiElement
        }
        if (!click.isLeft) return@GuiElement
        if (cursor.isEmpty) {
            if (installed) chooseReleaseCount?.invoke()
            return@GuiElement
        }
        val refusal = site.moduleRefusal(slot, cursor)
        if (refusal != null) {
            viewer.sendSystemMessage(Component.literal(refusal))
            return@GuiElement
        }
        site.exchangeModule(slot, cursor)
        menu.carried = cursor.copyWithCount(cursor.count - 1)
        menu.broadcastChanges()
        afterInstall()
    }
}

internal fun mineralIcon(site: SiteCoreBlockEntity, mineral: MineralOutput): ItemStack {
    val active = site.team.isNotEmpty() && site.buildingLevel >= mineral.minLevel
    val interval = site.intervalOf(mineral)
    val builder = ItemStackBuilder.of(mineral.item)
        .setName(panelLine(mineral.name, if (active) ChatFormatting.YELLOW else ChatFormatting.GRAY))
    if (site.team.isEmpty()) return builder.appendLore(panelLine("占领后开始生产")).build()
    if (interval == null) return builder.appendLore(panelLine("${mineral.minLevel}级解锁")).build()

    val seconds = productionSeconds(interval, site.mineralAges[SiteCoreBlockEntity.itemKey(mineral.item)] ?: 0)
    builder.appendLore(panelLine(mineral.describe(interval, site.diamondPercent(mineral), site.outputCount(mineral))))
    builder.appendLore(panelLine("下次生产：${seconds}秒"))
    return builder.build().withCountdownCount(seconds)
}

internal fun productionSeconds(interval: Int, elapsed: Int): Int =
    Math.ceilDiv((interval - elapsed).coerceAtLeast(0), MatchRules.TICKS_PER_SECOND).coerceAtLeast(1)

internal fun ItemStack.withCountdownCount(seconds: Int): ItemStack = apply {
    val shown = seconds.coerceAtMost(99)
    if (maxStackSize < shown) set(DataComponents.MAX_STACK_SIZE, shown)
    count = shown
}

private fun upgradePreviewLines(definition: BuildingDefinition, currentLevel: Int, nextLevel: Int): List<String> = buildList {
    val currIdx = (currentLevel - 1).coerceAtLeast(0)
    val nextIdx = (nextLevel - 1).coerceAtLeast(0)
    val currHp = definition.maxHealth(currentLevel)
    val nextHp = definition.maxHealth(nextLevel)
    if (nextHp > currHp) {
        add("生命上限 $currHp → $nextHp（升级回满）")
    } else if (nextHp > 0) {
        add("立即回满生命（$nextHp 点）")
    }
    when (definition.id) {
        Buildings.BASE.id -> when (nextLevel) {
            2 -> add("红石与青金石产速提升（${MatchRules.secondsText(MatchRules.BASE_LEVEL1_GEM_TICKS)} → ${MatchRules.secondsText(MatchRules.BASE_REDSTONE_TICKS)} 秒）")
            3 -> add("解锁钻石生产（每 ${MatchRules.secondsText(MatchRules.BASE_DIAMOND_TICKS)} 秒 ${MatchRules.BASE_DIAMOND_PERCENT}% 概率）")
        }
        Buildings.TOWER.id -> {
            val r1 = MatchRules.TOWER_RANGE[currIdx].toInt()
            val r2 = MatchRules.TOWER_RANGE[nextIdx].toInt()
            val s1 = MatchRules.TOWER_SPEED[currIdx].toInt()
            val s2 = MatchRules.TOWER_SPEED[nextIdx].toInt()
            val d1 = ceil(MatchRules.TOWER_SPEED[currIdx] * MatchRules.TOWER_ARROW_BASE_DAMAGE).toInt()
            val d2 = ceil(MatchRules.TOWER_SPEED[nextIdx] * MatchRules.TOWER_ARROW_BASE_DAMAGE).toInt()
            val t1 = MatchRules.secondsText(MatchRules.TOWER_INTERVAL[currIdx])
            val t2 = MatchRules.secondsText(MatchRules.TOWER_INTERVAL[nextIdx])
            add("射程 $r1 → $r2 格 · 箭速 $s1 → $s2")
            add("护甲前伤害 $d1 → $d2 · 间隔 $t1 → $t2 秒")
        }
        Buildings.HIVE.id -> {
            add("留守蜜蜂上限 ${MatchRules.HIVE_CAPACITY[currIdx]} → ${MatchRules.HIVE_CAPACITY[nextIdx]} 只")
            add("蜇击伤害 ${MatchRules.HIVE_STING[currIdx]} → ${MatchRules.HIVE_STING[nextIdx]} 点")
            add("中毒时间 ${MatchRules.HIVE_POISON_SECONDS[currIdx]} → ${MatchRules.HIVE_POISON_SECONDS[nextIdx]} 秒")
        }
        Buildings.TESLA.id -> {
            val d1 = MatchRules.TESLA_DAMAGE[currIdx].toInt()
            val d2 = MatchRules.TESLA_DAMAGE[nextIdx].toInt()
            val t1 = MatchRules.secondsText(MatchRules.TESLA_INTERVAL[currIdx])
            val t2 = MatchRules.secondsText(MatchRules.TESLA_INTERVAL[nextIdx])
            add("闪电伤害 $d1 → $d2 · 间隔 $t1 → $t2 秒")
        }
        Buildings.CANNON.id -> {
            val r1 = MatchRules.CANNON_RANGE[currIdx].toInt()
            val r2 = MatchRules.CANNON_RANGE[nextIdx].toInt()
            val t1 = MatchRules.secondsText(MatchRules.CANNON_INTERVAL[currIdx])
            val t2 = MatchRules.secondsText(MatchRules.CANNON_INTERVAL[nextIdx])
            val c1 = MatchRules.CANNON_CENTER_DAMAGE[currIdx].toInt()
            val c2 = MatchRules.CANNON_CENTER_DAMAGE[nextIdx].toInt()
            val b1 = MatchRules.blastDamage(MatchRules.CANNON_CENTER_DAMAGE[currIdx])
            val b2 = MatchRules.blastDamage(MatchRules.CANNON_CENTER_DAMAGE[nextIdx])
            add("射程 $r1 → $r2 格 · 间隔 $t1 → $t2 秒")
            add("中心伤害 $c1 → $c2 · 建筑伤害 $b1 → $b2")
        }
        Buildings.BARRACKS.id -> when (nextLevel) {
            2 -> {
                add("生产间隔缩短为 2/3")
                add("解锁尸壳、重甲尸壳、苦力怕、战士、死士、矿工、村民")
            }
            3 -> {
                add("生产间隔减半")
                add("解锁高压苦力怕与铁傀儡")
            }
        }
        Buildings.PILLAGER.id -> when (nextLevel) {
            2 -> {
                add("生产间隔缩短为 2/3")
                add("解锁卫道士、劫掠兽与女巫（需药棚）")
            }
            3 -> {
                add("生产间隔减半")
                add("解锁幻术师与唤魔者")
            }
        }
        Buildings.FARMLAND.id -> {
            add("生长间隔 ${MatchRules.FARMLAND_GROWTH_SECONDS[currIdx]} → ${MatchRules.FARMLAND_GROWTH_SECONDS[nextIdx]} 秒/阶段")
        }
        Buildings.SCARECROW.id -> {
            val radii = listOf(10, 14, 18)
            add("嘲讽半径 ${radii[currIdx]} → ${radii[nextIdx]} 格")
        }
        Buildings.BREWING_SHED.id -> {
            val unlocked = BrewRecipe.available.filter { it.rank == nextLevel }.joinToString("、") { it.title }
            if (unlocked.isNotEmpty()) add("解锁药水：$unlocked")
        }
        Buildings.CRYSTAL_FURNACE.id -> {
            add("额外出钻概率 ${MatchRules.CRYSTAL_FURNACE_SUCCESS_RATE[currIdx]}% → ${MatchRules.CRYSTAL_FURNACE_SUCCESS_RATE[nextIdx]}%")
        }
        Buildings.GUIDED_CANNON.id -> {
            add("冷却 ${MatchRules.secondsText(MatchRules.GUIDED_CANNON_COOLDOWN[currIdx])} → ${MatchRules.secondsText(MatchRules.GUIDED_CANNON_COOLDOWN[nextIdx])} 秒")
        }
        Buildings.TELEPORT_SPIRE.id -> {
            add("冷却 ${MatchRules.secondsText(MatchRules.TELEPORT_SPIRE_COOLDOWN[currIdx])} → ${MatchRules.secondsText(MatchRules.TELEPORT_SPIRE_COOLDOWN[nextIdx])} 秒")
        }
        Buildings.QUAKE.id -> {
            add("震击间隔 ${MatchRules.secondsText(MatchRules.QUAKE_INTERVAL[currIdx])} → ${MatchRules.secondsText(MatchRules.QUAKE_INTERVAL[nextIdx])} 秒")
        }
    }
}

private fun panelLine(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
    Component.literal(text).withStyle { it.withColor(color).withItalic(false) }

private fun emptyPane(slot: ModuleSlot): Item = when (slot) {
    ModuleSlot.PRIMARY -> Items.LIGHT_BLUE_STAINED_GLASS_PANE
    ModuleSlot.SECONDARY -> Items.BLUE_STAINED_GLASS_PANE
    ModuleSlot.DIFFUSION -> Items.PURPLE_STAINED_GLASS_PANE
}

private fun moduleName(slot: ModuleSlot): String = when (slot) {
    ModuleSlot.PRIMARY -> "强化模块 I"
    ModuleSlot.SECONDARY -> "强化模块 II"
    ModuleSlot.DIFFUSION -> "扩散模块"
}
