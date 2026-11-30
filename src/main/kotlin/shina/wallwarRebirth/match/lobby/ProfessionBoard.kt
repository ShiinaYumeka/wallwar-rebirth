package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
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
        val slots = (19..25).toList() + (30..32)
        for ((slot, spec) in slots.zip(Classes.specs)) {
            val current = Match.member(viewer.uuid)?.classId == spec.id
            val stack = named(
                spec.icon,
                spec.displayName,
                ChatFormatting.AQUA,
                listOf(
                    if (current) "当前职业" else "点击选择",
                    spec.passive,
                    spec.active,
                ),
                glow = current,
                bold = true,
            )
            setSlot(slot, GuiElement(stack) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                Match.chooseClass(viewer, spec.id)
            })
        }
        placeBack(this, viewer)
    }
}
