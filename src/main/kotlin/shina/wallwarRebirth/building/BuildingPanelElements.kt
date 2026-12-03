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

internal fun upgradeButton(
    viewer: ServerPlayer,
    site: SiteCoreBlockEntity,
    definition: BuildingDefinition,
    repaint: () -> Unit,
): GuiElement {
    val level = site.buildingLevel
    val builder = ItemStackBuilder.of(Items.EXPERIENCE_BOTTLE)
        .setCount(level.coerceAtLeast(1))
        .setName(panelLine(if (level >= definition.maxLevel) "已满级" else "升级", ChatFormatting.YELLOW))
        .appendLore(panelLine("当前等级：$level"))
    for (upgrade in definition.upgrades) {
        val color = if (upgrade.toLevel == level + 1) ChatFormatting.YELLOW else ChatFormatting.GRAY
        builder.appendLore(panelLine(upgrade.describe(), color))
    }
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
        .setName(panelLine(name, ChatFormatting.YELLOW))
    if (filled.isEmpty) builder.appendLore(panelLine("左键放入$name"))
    val moduleColor = if (filled.isEmpty) ChatFormatting.GRAY else ChatFormatting.GREEN
    for (text in BuildingModuleEffects.lines(definition, slot)) builder.appendLore(panelLine(text, moduleColor))
    if (chooseReleaseCount != null) {
        builder.appendLore(panelLine("装配后可左键设定放出只数"))
        builder.appendLore(panelLine("当前放出：${site.releaseCount.coerceAtLeast(MatchRules.BARRACKS_RELEASE_MIN)}只"))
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

private fun panelLine(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
    Component.literal(text).withStyle { it.withColor(color).withItalic(false) }

private fun emptyPane(slot: ModuleSlot): Item = when (slot) {
    ModuleSlot.PRIMARY -> Items.LIGHT_BLUE_STAINED_GLASS_PANE
    ModuleSlot.SECONDARY -> Items.BLUE_STAINED_GLASS_PANE
    ModuleSlot.DIFFUSION -> Items.PURPLE_STAINED_GLASS_PANE
}

private fun moduleName(slot: ModuleSlot): String = when (slot) {
    ModuleSlot.PRIMARY -> "强化模块"
    ModuleSlot.SECONDARY -> "强化模块 2"
    ModuleSlot.DIFFUSION -> "扩散模块"
}
