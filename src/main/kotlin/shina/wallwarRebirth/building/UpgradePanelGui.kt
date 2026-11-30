package shina.wallwarRebirth.building

import eu.pb4.sgui.api.ClickType
import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip

internal class UpgradePanelGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(MenuType.GENERIC_9x1, viewer, false) {
    init {
        title = Component.literal("${definition.displayName}升级")
        paint()
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site) close()
    }

    private fun paint() {
        val glass = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
        for (slot in 0 until size) setSlot(slot, GuiElement(glass, GuiElementInterface.EMPTY_CALLBACK))
        setSlot(0, GuiElement(upgradeIcon()) { _, clickType, _, _ ->
            if (!clickType.isLeft || clickType.shift) return@GuiElement
            if (site.tryUpgrade(viewer)) paint()
        })
        if (definition.acceptsModules) {
            paintModule(1, ModuleSlot.PRIMARY, "强化槽")
            paintModule(2, ModuleSlot.SECONDARY, "强化槽 II")
        }
        if (definition.acceptsDiffusion) paintModule(3, ModuleSlot.DIFFUSION, "扩散槽")
    }

    private fun paintModule(index: Int, slot: ModuleSlot, label: String) {
        setSlot(index, GuiElement(moduleIcon(slot, label)) { _, clickType, _, _ ->
            handleModule(slot, clickType)
        })
    }

    private fun handleModule(slot: ModuleSlot, clickType: ClickType) {
        val cursor = viewer.containerMenu.carried
        if (clickType.shift || clickType.isRight) {
            if (!site.moduleStack(slot).isEmpty) viewer.sendSystemMessage(Component.literal("这个模块不能拆卸"))
            return
        }
        if (!clickType.isLeft) return
        if (!cursor.isEmpty && !site.moduleStack(slot).isEmpty) {
            viewer.sendSystemMessage(Component.literal("这个模块不能拆卸"))
            return
        }
        if (cursor.isEmpty) {
            if (!definition.acceptsModules) {
                viewer.sendSystemMessage(Component.literal("这座建筑不能装模块"))
                return
            }
            if (site.moduleStack(slot).isEmpty || slot == ModuleSlot.DIFFUSION) return
            if (definition.id == Buildings.BARRACKS.id && slot == ModuleSlot.SECONDARY) {
                if (!site.isAlly(viewer)) {
                    viewer.sendSystemMessage(Component.literal("敌方打不开"))
                    return
                }
                close()
                viewer.level().server.execute { ReleaseCountGui(viewer, site, definition).open() }
            }
            return
        }
        val refusal = site.moduleRefusal(slot, cursor)
        if (refusal != null) {
            viewer.sendSystemMessage(Component.literal(refusal))
            return
        }
        val previous = site.exchangeModule(slot, cursor)
        viewer.containerMenu.carried = previous
        viewer.containerMenu.broadcastChanges()
        paint()
    }

    private fun moduleIcon(slot: ModuleSlot, label: String): ItemStack {
        val filled = site.moduleStack(slot)
        val builder = if (filled.isEmpty) {
            ItemStackBuilder.of(emptyPane(slot))
        } else {
            ItemStackBuilder.of(filled)
        }
        builder.setName(line(label, ChatFormatting.YELLOW))
        if (filled.isEmpty) builder.appendLore(line("左键放入${moduleName(slot)}"))
        val moduleColor = if (filled.isEmpty) ChatFormatting.GRAY else ChatFormatting.GREEN
        for (text in effectLines(definition, slot)) builder.appendLore(line(text, moduleColor))
        if (definition.id == Buildings.BARRACKS.id && slot == ModuleSlot.SECONDARY) {
            builder.appendLore(line("放好后左键选择只数"))
            val count = site.releaseCount
            val current = if (count in MatchRules.BARRACKS_RELEASE_MIN..MatchRules.BARRACKS_RELEASE_MAX) {
                count.toString()
            } else {
                "未选择，按 1 只"
            }
            builder.appendLore(line("当前：$current"))
        }
        return builder.build()
    }

    private fun effectLines(definition: BuildingDefinition, slot: ModuleSlot): List<String> =
        BuildingModuleEffects.lines(definition, slot)

    private fun upgradeIcon(): ItemStack {
        val builder = ItemStackBuilder.of(Items.EXPERIENCE_BOTTLE)
            .setName(line(if (site.buildingLevel >= definition.maxLevel) "已满级" else "升级", ChatFormatting.YELLOW))
        for (upgrade in definition.upgrades) {
            val color = if (upgrade.toLevel == site.buildingLevel + 1) ChatFormatting.YELLOW else ChatFormatting.GRAY
            builder.appendLore(line(upgrade.describe(), color))
        }
        return builder.build()
    }

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }
}
