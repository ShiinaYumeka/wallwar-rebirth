package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.ClickType
import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.StartingResources

internal class StartingResourcesBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x3, viewer, false) {
    private var shown: StartingResources? = null
    private var editable = false

    init {
        title = line("初始资源", ChatFormatting.YELLOW)
        fillGlass(this)
        setSlot(18, GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE)) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            close()
            LobbyTerminal.open(viewer, LobbyTab.JOIN)
        })
        refresh()
    }

    override fun onTick() {
        super.onTick()
        refresh()
    }

    private fun refresh() {
        val resources = Match.startingResources
        val allowed = Match.canConfigureStartingResources()
        if (shown == resources && editable == allowed) return
        shown = resources
        editable = allowed
        setSlot(11, resource(Items.IRON_INGOT, "铁锭", resources.iron) { current, change ->
            current.withIron(current.iron + change)
        })
        setSlot(15, resource(Items.COPPER_INGOT, "铜锭", resources.copper) { current, change ->
            current.withCopper(current.copper + change)
        })
        setSlot(13, GuiElement(named(Items.CHEST, "恢复默认", ChatFormatting.YELLOW, listOf("每队 128 铁锭和 128 铜锭"))) { _, click, _, _ ->
            if (click.isLeft && !click.shift) Match.configureStartingResources(viewer, StartingResources())
        })
    }

    private fun resource(item: Item, name: String, count: Int, change: (StartingResources, Int) -> StartingResources): GuiElement {
        val hint = if (editable) {
            listOf("左键减少 64，右键增加 64", "Shift+点击，每次调整 1 个")
        } else listOf("游戏已开始准备，初始资源已锁定")
        return GuiElement(named(item, "每队 $name ×$count", ChatFormatting.YELLOW, hint)) { _, click, _, _ ->
            val delta = when (click) {
                ClickType.MOUSE_LEFT -> -StartingResources.STACK_SIZE
                ClickType.MOUSE_RIGHT -> StartingResources.STACK_SIZE
                ClickType.MOUSE_LEFT_SHIFT -> -1
                ClickType.MOUSE_RIGHT_SHIFT -> 1
                else -> return@GuiElement
            }
            Match.configureStartingResources(viewer, change(Match.startingResources, delta))
        }
    }
}
