package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Items

class UpdateNoticeBoard(
    private val viewer: ServerPlayer,
    private val noticeIndex: Int,
    private val page: Int,
) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        paint()
    }

    private fun paint() {
        val notice = UpdateNotices.all.getOrNull(noticeIndex)
        title = line(notice?.title ?: "更新公告", ChatFormatting.YELLOW)
        fillGlass(this)
        if (notice == null) {
            setSlot(
                22,
                GuiElement(
                    named(Items.BOOK, "暂无更新公告", ChatFormatting.WHITE),
                ) { _, _, _, _ -> },
            )
            placeBack(this, viewer, 53)
            return
        }
        val contentSlots = (9..44).toList()
        val pages = notice.entries.chunked(contentSlots.size).ifEmpty { listOf(emptyList()) }
        val index = page.mod(pages.size)
        setSlot(
            4,
            GuiElement(named(notice.icon, notice.title, ChatFormatting.YELLOW), GuiElementInterface.EMPTY_CALLBACK),
        )
        for ((slot, entry) in contentSlots.zip(pages[index])) {
            setSlot(
                slot,
                GuiElement(
                    named(entry.item, entry.title, ChatFormatting.WHITE, entry.lore),
                ) { _, _, _, _ -> },
            )
        }
        setSlot(
            45,
            GuiElement(
                named(Items.BOOKSHELF, "历次更新公告", ChatFormatting.YELLOW, listOf("按版本从新到旧查看。")),
            ) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                UpdateHistoryBoard(viewer).open()
            },
        )
        if (pages.size > 1) {
            setSlot(
                50,
                GuiElement(
                    named(Items.ARROW, "下一页", ChatFormatting.WHITE, listOf("第${index + 1}/${pages.size}页，左键循环切换。")),
                ) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    close()
                    UpdateNoticeBoard(viewer, noticeIndex, index + 1).open()
                },
            )
        }
        placeBack(this, viewer, 53)
    }
}

class UpdateHistoryBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("历次更新公告", ChatFormatting.YELLOW)
        fillGlass(this)
        val notices = UpdateNotices.all.asReversed()
        for ((index, notice) in notices.withIndex()) {
            val slot = 9 + index
            if (slot >= 45) break
            val original = UpdateNotices.all.lastIndex - index
            setSlot(
                slot,
                GuiElement(
                    named(notice.icon, notice.title, ChatFormatting.WHITE, listOf("左键打开。")),
                ) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    close()
                    UpdateNoticeBoard(viewer, original, 0).open()
                },
            )
        }
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                UpdateNoticeBoard(viewer, UpdateNotices.latestIndex(), 0).open()
            },
        )
    }
}
