package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.DescriptionWrap
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.Classes

class ProfessionBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("大厅终端 · 职业", ChatFormatting.YELLOW)
        paint()
    }

    override fun onTick() {
        super.onTick()
        paint()
    }

    private fun paint() {
        fillGlass(this)
        val slots = (19..25).toList() + (28..34).toList()
        for ((slot, spec) in slots.zip(Classes.specs)) {
            val current = Match.member(viewer.uuid)?.classId == spec.id
            val lore = buildList<Component> {
                add(line(if (current) "✔ 当前已选职业" else "左键选择该职业", if (current) ChatFormatting.GREEN else ChatFormatting.YELLOW))
                roleTag(spec.id)?.let { add(line("定位：$it", ChatFormatting.GOLD)) }
                add(line("被动", ChatFormatting.GREEN))
                spec.passive.lines().forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain("· $it"))) }
                add(line("主动", ChatFormatting.AQUA))
                spec.active.lines().forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain("· $it"))) }
            }
            val stack = named(
                spec.icon,
                spec.displayName,
                if (current) ChatFormatting.GREEN else ChatFormatting.AQUA,
                glow = current,
                bold = true,
                loreComponents = lore,
            )
            setSlot(slot, GuiElement(stack) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                Match.chooseClass(viewer, spec.id)
            })
        }
        placeBack(this, viewer)
    }

    private fun roleTag(id: String): String? = when (id) {
        Classes.MINER -> "经济 · 采集爆发"
        Classes.WRECKER -> "突袭 · 隐身拆家"
        Classes.BASTION -> "防线 · 城墙续航"
        Classes.SWORDSMAN -> "战斗 · 驱魔机动"
        Classes.CONQUEROR -> "克制 · 反模块破防"
        Classes.CHAMPION -> "核心 · 后期重装战神"
        Classes.COMMANDER -> "兵团 · 机动三本兵营"
        Classes.EDGAR -> "兵团 · 尸海推进"
        Classes.FARMER -> "经济 · 密集农业"
        Classes.CARPENTER -> "防线 · 机动二本弩架"
        Classes.TREASURE -> "经济 · 反应堆与钻石"
        Classes.LORD -> "防线 · 塔防无敌庇护"
        Classes.WORMHOLE -> "后勤 · 远程商店"
        Classes.MECHANIC -> "情报 · 全图空中指挥"
        else -> null
    }
}
