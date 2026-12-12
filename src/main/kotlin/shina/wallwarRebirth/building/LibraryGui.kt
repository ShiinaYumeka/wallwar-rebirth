package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound

class LibraryGui(
    private val viewer: ServerPlayer,
    private val site: SiteCoreBlockEntity,
    private val definition: BuildingDefinition,
) : SimpleGui(MenuType.GENERIC_9x4, viewer, false) {
    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)

    init {
        title = Component.literal(definition.displayName)
        for (slot in 0 until STORAGE_ORIGIN) setSlot(slot, blank)
        for (slot in 0 until STORAGE_SLOTS) {
            setSlotRedirect(
                STORAGE_ORIGIN + slot,
                FilterSlot(site.storage, slot) { it.`is`(Items.BOOK) || it.`is`(Items.WHEAT) },
            )
        }
        paintButtons()
    }

    override fun onTick() {
        super.onTick()
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site || site.health <= 0 ||
            (site.team.isNotEmpty() && !site.isAlly(viewer))
        ) {
            close()
            return
        }
        paintButtons()
    }

    private fun paintButtons() {
        setSlot(INFO_SLOT, GuiElement(infoIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(DEMOLISH_SLOT, GuiElement(demolishIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            if (site.demolish(viewer)) close()
        })
        setSlot(STATUS_SLOT, GuiElement(statusIcon(), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(MODE_SLOT, GuiElement(modeIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            site.librarySupplyShelves = !site.librarySupplyShelves
            if (!site.librarySupplyShelves && site.libraryBooks > 0) {
                val flush = site.libraryBooks
                site.libraryBooks = 0
                LibraryWork.deliverBooks(site, flush)
            } else {
                site.setChanged()
            }
            viewer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.8f, 1f)
            paintButtons()
        })
        setSlot(CALL_SLOT, GuiElement(callIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val world = site.level as? ServerLevel ?: return@GuiElement
            val (ok, message) = LibraryWork.call(site, world, viewer.uuid)
            viewer.sendSystemMessage(Component.literal(message))
            viewer.playNotifySound(
                if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO,
                SoundSource.PLAYERS,
                1f,
                1f,
            )
            paintButtons()
        })
        setSlot(STORAGE_HINT_SLOT, GuiElement(storageHintIcon(), GuiElementInterface.EMPTY_CALLBACK))
    }

    private fun infoIcon(): ItemStack {
        val builder = ItemStackBuilder.of(definition.icon)
            .setName(line("${definition.displayName}（${levelMark(site.buildingLevel)}级）", ChatFormatting.YELLOW))
        builder.appendLore(line("类别：${definition.categoryText()}"))
        builder.appendLore(line("生命：${site.health}/${site.maxHealth(definition)}"))
        builder.appendLore(line("队伍：${shina.wallwarRebirth.tutorial.TutorialManager.displayTeamName(site.team).ifEmpty { "无" }}"))
        for (text in GameCopy.buildingLines(definition.id)) {
            builder.appendLore(DescriptionStyle.styled(text, site.buildingLevel, maxLevel = definition.maxLevel))
        }
        return builder.build()
    }

    private fun statusIcon(): ItemStack {
        val world = site.level as? ServerLevel
        val librarian = world?.let { LibraryWork.existingLibrarian(it, site.team) }
        val incoming = world?.let { LibraryWork.incomingCandidate(it, site.team, site.blockPos) }
        val icon = if ((librarian?.librarianShelvesCarried ?: 0) > 0) Items.BOOKSHELF else Items.WRITABLE_BOOK
        val statusText = when {
            librarian != null -> librarian.librarianState
            incoming != null -> "村民赶来进驻中"
            else -> "未招募图书管理员"
        }
        val builder = ItemStackBuilder.of(icon)
            .setName(line("图书管理员状态", ChatFormatting.AQUA))
            .appendLore(line("状态：$statusText", if (librarian != null) ChatFormatting.GREEN else ChatFormatting.YELLOW))
        if (librarian != null) {
            val speedSec = MatchRules.secondsText(LibraryWork.writeTicks(librarian.librarianNotes))
            builder.appendLore(line("记录点：${librarian.librarianNotes}/${MatchRules.LIBRARY_MAX_NOTES}"))
            builder.appendLore(line("当前写书速度：约 $speedSec 秒/本"))
            if (librarian.librarianBatchBooks > 0) {
                builder.appendLore(line("本批编写 ${librarian.librarianBatchBooks} 本"))
            }
            if (librarian.librarianShelvesCarried > 0) {
                builder.appendLore(line("正携带 ${librarian.librarianShelvesCarried} 个书架", ChatFormatting.LIGHT_PURPLE))
            }
        }
        builder.appendLore(
            line(
                "输出模式：${if (site.librarySupplyShelves) "供给附魔台书架" else "产书入库（默认）"}",
                if (site.librarySupplyShelves) ChatFormatting.LIGHT_PURPLE else ChatFormatting.AQUA,
            ),
        )
        builder.appendLore(line("馆藏书籍：${site.libraryBooks} 本"))
        builder.appendLore(line("暂存书架：${site.libraryShelves}/${MatchRules.LIBRARY_MAX_STORED_SHELVES}"))
        builder.appendLore(line("回收槽书籍：${LibraryWork.countRecoveredBooks(site)} 本"))
        builder.appendLore(line("可用小麦：${LibraryWork.countWheat(site)} 个"))
        return builder.build()
    }

    private fun modeIcon(): ItemStack {
        val shelves = site.librarySupplyShelves
        val builder = ItemStackBuilder.of(if (shelves) Items.BOOKSHELF else Items.BOOK)
            .setName(line(if (shelves) "当前模式：供给附魔台书架" else "当前模式：产书入库（默认）", if (shelves) ChatFormatting.LIGHT_PURPLE else ChatFormatting.AQUA))
        if (shelves) {
            builder.appendLore(line("写出的书每 3 本制成 1 个书架，由管理员运往附魔台"))
            builder.appendLore(line("若无未满级附魔台，写出的书仍直接进入团队仓库"))
            builder.appendLore(line("左键切换为【产书入库】", ChatFormatting.YELLOW))
        } else {
            builder.appendLore(line("写出的书直接进入团队仓库，供农业线升级与造兵"))
            builder.appendLore(line("不会向附魔台搬运书架（纯农业流推荐）"))
            builder.appendLore(line("左键切换为【供给附魔台书架】", ChatFormatting.YELLOW))
        }
        return builder.build()
    }

    private fun callIcon(): ItemStack {
        val world = site.level as? ServerLevel
        val librarian = world?.let { LibraryWork.existingLibrarian(it, site.team) }
        val builder = ItemStackBuilder.of(Items.BELL)
            .setName(line("召集图书管理员", if (librarian == null) ChatFormatting.GOLD else ChatFormatting.GRAY))
        if (librarian != null) {
            builder.appendLore(line("本队已有存活的图书管理员", ChatFormatting.YELLOW))
            builder.appendLore(line("该管理员会自动返回本馆工作"))
        } else {
            builder.appendLore(line("优先召集最近的空闲唤灵·村民"))
            builder.appendLore(line("若无空闲村民，则召集最近农民转职（安全归还锄头）"))
        }
        return builder.build()
    }

    private fun storageHintIcon(): ItemStack = ItemStackBuilder.of(Items.BOOK)
        .setName(line("藏书回收槽与小麦槽", ChatFormatting.YELLOW))
        .appendLore(line("下方可放入附魔台掉落的普通书或小麦"))
        .appendLore(line("开启【供给附魔台书架】时，每 3 本书制成 1 个书架"))
        .appendLore(line("写书优先消耗此处小麦，不足再扣团队仓库"))
        .build()

    private fun demolishIcon(): ItemStack = ItemStackBuilder.of(Items.TNT)
        .setName(line("拆除", ChatFormatting.RED))
        .appendLore(line("不返还建造成本，槽内物品掉在地上"))
        .appendLore(line("存活的图书管理员保留身份与记录点"))
        .build()

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }

    private companion object {
        const val INFO_SLOT = 4
        const val DEMOLISH_SLOT = 8
        const val STATUS_SLOT = 11
        const val MODE_SLOT = 13
        const val CALL_SLOT = 15
        const val STORAGE_HINT_SLOT = 22
        const val STORAGE_ORIGIN = 27
        const val STORAGE_SLOTS = 9
    }
}
