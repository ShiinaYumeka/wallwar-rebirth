package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip

internal class ReleaseCountGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(MenuType.GENERIC_9x1, viewer, false) {
    init {
        title = Component.literal("选择放出只数")
        val glass = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
        for (index in 0 until size) setSlot(index, GuiElement(glass, GuiElementInterface.EMPTY_CALLBACK))
        for (count in MatchRules.BARRACKS_RELEASE_MIN..MatchRules.BARRACKS_RELEASE_MAX) {
            setSlot(count - MatchRules.BARRACKS_RELEASE_MIN, GuiElement(choiceIcon(count)) { _, clickType, _, _ ->
                if (!clickType.isLeft || clickType.shift) return@GuiElement
                if (!site.isAlly(viewer)) {
                    viewer.sendSystemMessage(Component.literal("敌方打不开"))
                    return@GuiElement
                }
                site.chooseReleaseCount(count)
                close()
                viewer.level().server.execute { UpgradePanelGui(viewer, site, definition).open() }
            })
        }
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site) close()
    }

    private fun choiceIcon(count: Int): ItemStack {
        val selected = site.releaseCount == count
        val stack = ItemStackBuilder.of(Items.PAPER)
            .setName(Component.literal("$count").withStyle { style ->
                style.withColor(ChatFormatting.YELLOW).withItalic(false)
            })
            .appendLore(Component.literal(if (selected) "当前选中" else "点击选定").withStyle { style ->
                style.withColor(ChatFormatting.GRAY).withItalic(false)
            })
            .build()
        if (selected) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        return stack
    }
}
