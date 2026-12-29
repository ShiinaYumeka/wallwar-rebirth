package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.world.ArenaMaps

internal class MapSelectBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x3, viewer, false) {
    private var shown = ""

    init {
        title = line("选择地图", ChatFormatting.YELLOW)
        fillGlass(this)
        setSlot(22, GuiElement(named(Items.ARROW, "返回", ChatFormatting.YELLOW)) { _, _, _, _ -> back() })
        paint()
    }

    override fun onTick() {
        super.onTick()
        if (!Match.canConfigureLobby() || !LobbyTerminal.isLobby(viewer)) close()
        else if (shown != Match.selectedMapId) paint()
    }

    private fun paint() {
        shown = Match.selectedMapId
        val choices = listOf(ArenaMaps.RANDOM_ID) + ArenaMaps.maps.map { it.id }
        val slots = listOf(10, 11, 12, 14, 15, 16)
        for ((index, id) in choices.withIndex()) {
            val spec = ArenaMaps.find(id)
            val name = spec?.name ?: "随机地图"
            val lore = buildList {
                if (spec != null) {
                    add(line(spec.subtitle, ChatFormatting.GOLD))
                    spec.description.forEach { add(line(it)) }
                    add(line("左键选择 · 右键查看地图详解", ChatFormatting.YELLOW))
                } else {
                    add(line("开局时从全部五张地图中等概率抽取"))
                    add(line("左键选择", ChatFormatting.YELLOW))
                }
            }
            val card = named(spec?.icon ?: Items.COMPASS, name, ChatFormatting.AQUA,
                glow = shown == id, bold = true, loreComponents = lore)
            setSlot(slots[index], GuiElement(card) { _, click, _, _ ->
                if (click.shift || !LobbyTerminal.isLobby(viewer)) return@GuiElement
                if (click.isRight && spec != null) {
                    close()
                    MapDetailBoard(viewer, spec, returnToSelect = true).open()
                    return@GuiElement
                }
                if (!click.isLeft || !Match.canConfigureLobby()) return@GuiElement
                if (Match.selectedMapId != id) {
                    Match.selectedMapId = id
                    val server = viewer.level().server
                    MatchPersistence.save(server)
                    server.playerList.players.filter(LobbyTerminal::isLobby).forEach {
                        it.sendSystemMessage(Component.literal("地图已切换为 $name"))
                    }
                }
                back()
            })
        }
    }

    private fun back() {
        close()
        if (LobbyTerminal.isLobby(viewer)) JoinGameBoard(viewer).open()
    }

    companion object {
        fun current(): net.minecraft.world.item.ItemStack {
            val lobby = Match.phase == Match.Phase.LOBBY && !Match.generating
            val spec = if (lobby) ArenaMaps.find(Match.selectedMapId) else ArenaMaps.active()
            return named(spec?.icon ?: Items.COMPASS, "地图：${spec?.name ?: "随机地图"}", ChatFormatting.YELLOW,
                if (lobby) listOf("左键选择地图") else listOf(ArenaMaps.active().subtitle))
        }
    }
}
