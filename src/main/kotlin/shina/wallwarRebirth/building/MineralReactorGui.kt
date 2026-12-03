package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.util.hideTooltip

class MineralReactorGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(MenuType.GENERIC_9x3, viewer, false) {
    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)

    init {
        title = Component.literal(definition.displayName)
        for (slot in 0 until size) setSlot(slot, blank)
        paint()
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site || site.health <= 0) {
            close()
            return
        }
        val refusal = MineralReactorCapture.openRefusal(viewer)
        if (refusal != null) {
            close()
            return
        }
        paint()
    }

    private fun paint() {
        val ally = site.isAlly(viewer)
        setSlot(22, if (MineralReactorCapture.canOccupy(site, viewer)) {
            GuiElement(occupyIcon()) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                val message = MineralReactorCapture.tryStart(site, viewer)
                viewer.sendSystemMessage(Component.literal(message))
                paint()
            }
        } else blank)
        setSlot(4, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(8, if (ally) {
            GuiElement(demolishIcon()) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                if (site.demolish(viewer)) close()
            }
        } else blank)
        setSlot(20, if (ally) moduleButton(viewer, site, definition, ModuleSlot.PRIMARY, ::paint) else blank)
        setSlot(24, if (ally) moduleButton(viewer, site, definition, ModuleSlot.SECONDARY, ::paint) else blank)
        val minerals = definition.minerals()
        minerals.forEachIndexed { index, mineral ->
            // The reactor presents copper before iron.
            val slot = when (mineral.item) {
                Items.COPPER_INGOT -> 11
                Items.IRON_INGOT -> 12
                else -> 11 + index
            }
            setSlot(slot, GuiElement(mineralIcon(site, mineral), GuiElementInterface.EMPTY_CALLBACK))
        }
    }

    private fun occupyIcon(): ItemStack {
        val builder = ItemStackBuilder.of(Items.EMERALD)
            .setName(line("占领", ChatFormatting.GREEN))
            .appendLore(line("派最近的无职业村民前来接管"))
        if (site.team.isEmpty()) builder.appendLore(line("当前无主"))
        else builder.appendLore(line("当前属于：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team)}"))
        return builder.build()
    }

    private fun infoIcon(): ItemStack {
        val builder = ItemStackBuilder.of(definition.icon)
            .setName(line("${definition.displayName}（三级）", ChatFormatting.YELLOW))
        builder.appendLore(line("类别：${definition.categoryText()}"))
        builder.appendLore(line("生命：${site.health}/${site.maxHealth(definition)}"))
        builder.appendLore(line("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        val installed = ModuleSlot.entries.filterNot { site.moduleStack(it).isEmpty }.toSet()
        val copy = GameCopy.buildingLines(definition.id)
        if (copy.isNotEmpty()) {
            for (text in copy) {
                builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, installed, definition.maxLevel))
            }
        } else if (definition.summary.isNotEmpty()) {
            builder.appendLore(line(definition.summary))
        }
        if (site.team.isEmpty()) builder.appendLore(line("未占领，不产出"))
        return builder.build()
    }

    private fun demolishIcon(): ItemStack =
        ItemStackBuilder.of(Items.TNT)
            .setName(line("拆除", ChatFormatting.RED))
            .appendLore(line("打掉后本局消失，槽里的模块掉在核心处"))
            .build()

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }
}
