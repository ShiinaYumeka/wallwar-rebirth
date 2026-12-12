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
import net.minecraft.tags.ItemTags
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound
import kotlin.math.ceil

class VillagerCommandGui(
    private val viewer: ServerPlayer,
    private val villager: SummonedVillager,
) : SimpleGui(MenuType.GENERIC_9x4, viewer, false) {
    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)

    init {
        title = Component.literal("指挥村民 · ${professionLabel()}")
        paint()
    }

    override fun onTick() {
        super.onTick()
        val level = villager.level() as? ServerLevel
        if (level == null || !villager.isAlive || villager.isRemoved ||
            viewer.level() !== level || (viewer.team?.name ?: "") != villager.summonedTeam ||
            !AgricultureWork.active(level, villager.blockPosition())
        ) {
            close()
            return
        }
        title = Component.literal("指挥村民 · ${professionLabel()}")
        paint()
    }

    private fun paint() {
        val level = villager.level() as? ServerLevel ?: return
        for (slot in 0 until size) setSlot(slot, blank)

        setSlot(INFO_SLOT, GuiElement(statusIcon(level), GuiElementInterface.EMPTY_CALLBACK))
        setSlot(CANCEL_SLOT, GuiElement(cancelIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            villager.cancelAllTasks(viewer)
            viewer.sendSystemMessage(Component.literal("已取消该村民当前指派，恢复自由活动"))
            viewer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.8f, 1f)
            paint()
        })
        setSlot(FOLLOW_SLOT, GuiElement(followIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val nowFollowing = !villager.mind.following()
            if (nowFollowing) {
                MineralReactorCapture.cancelFor(villager)
                villager.mind.finishCall()
                villager.callRequester = null
                villager.longTravel.reset()
            }
            villager.mind.applyCommand(viewer, follow = nowFollowing)
            viewer.sendSystemMessage(Component.literal(if (nowFollowing) "该村民开始跟随你" else "该村民已解除跟随"))
            viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
            paint()
        })
        if (villager.isFarmer() && !villager.mainHandItem.isEmpty && villager.mainHandItem.`is`(ItemTags.HOES)) {
            setSlot(HOE_SLOT, GuiElement(takeHoeIcon()) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                if (villager.takeBackHoe(viewer)) {
                    viewer.sendSystemMessage(Component.literal("已从农民手中取回锄头"))
                    paint()
                }
            })
        }
        setSlot(CLOSE_SLOT, GuiElement(closeIcon()) { _, click, _, _ ->
            if (click.isLeft && !click.shift) close()
        })

        val sites = collectWorkSites(level)
        if (sites.isEmpty()) {
            setSlot(EMPTY_HINT_SLOT, GuiElement(emptyHintIcon(), GuiElementInterface.EMPTY_CALLBACK))
            return
        }
        for ((index, entry) in sites.take(WORK_SLOTS).withIndex()) {
            setSlot(WORK_ORIGIN + index, siteButton(level, entry))
        }
    }

    private fun professionLabel(): String = when {
        villager.isLibrarian() -> "图书管理员"
        villager.isFarmer() -> "农民"
        else -> "无职业村民"
    }

    private fun statusIcon(level: ServerLevel): ItemStack {
        val icon = when {
            villager.isLibrarian() -> Items.LECTERN
            villager.isFarmer() -> Items.COMPOSTER
            else -> Items.EMERALD
        }
        val builder = ItemStackBuilder.of(icon)
            .setName(line("当前身份：${professionLabel()}", ChatFormatting.YELLOW))
            .appendLore(line("生命：${ceil(villager.health).toInt()}/${ceil(villager.maxHealth).toInt()}"))
            .appendLore(line("状态：${villager.statusSummary(level)}", ChatFormatting.AQUA))
        if (villager.isFarmer()) {
            builder.appendLore(line("携带小麦：${villager.wheatCount()}/${MatchRules.FARMER_WHEAT_CAP}"))
            val hoeName = if (!villager.mainHandItem.isEmpty && villager.mainHandItem.`is`(ItemTags.HOES)) {
                villager.mainHandItem.hoverName.string
            } else {
                "无（持锄右键农民可交付）"
            }
            builder.appendLore(line("手持工具：$hoeName"))
        } else if (villager.isLibrarian()) {
            builder.appendLore(line("记录点：${villager.librarianNotes}/${MatchRules.LIBRARY_MAX_NOTES}"))
            if (villager.librarianShelvesCarried > 0) {
                builder.appendLore(line("正携带书架：${villager.librarianShelvesCarried} 个", ChatFormatting.LIGHT_PURPLE))
            }
        }
        return builder.build()
    }

    private fun cancelIcon(): ItemStack = ItemStackBuilder.of(Items.BARRIER)
        .setName(line("取消指派 / 自由活动", ChatFormatting.RED))
        .appendLore(line("清除当前的召集、指定农田、占领或跟随状态"))
        .build()

    private fun followIcon(): ItemStack {
        val following = villager.mind.following()
        return ItemStackBuilder.of(Items.LEAD)
            .setName(line(if (following) "正在跟随你（点击解除）" else "点击跟随我", if (following) ChatFormatting.GREEN else ChatFormatting.GOLD))
            .appendLore(line(if (following) "解除后将恢复自由活动或工作" else "让该村民暂时跟在你身边移动"))
            .build()
    }

    private fun takeHoeIcon(): ItemStack = ItemStackBuilder.of(villager.mainHandItem.copy())
        .setName(line("取回锄头：${villager.mainHandItem.hoverName.string}", ChatFormatting.AQUA))
        .appendLore(line("左键立刻退回你的背包", ChatFormatting.YELLOW))
        .build()

    private fun closeIcon(): ItemStack = ItemStackBuilder.of(Items.OAK_DOOR)
        .setName(line("关闭", ChatFormatting.WHITE))
        .build()

    private fun emptyHintIcon(): ItemStack = ItemStackBuilder.of(Items.PAPER)
        .setName(line("暂无可指派的工作建筑", ChatFormatting.GRAY))
        .appendLore(line("建造农田、大图书馆或发现未占领的矿物反应堆后"))
        .appendLore(line("即可在这里直接指派该村民前往工作"))
        .build()

    private fun collectWorkSites(level: ServerLevel): List<SiteCoreBlockEntity> {
        val team = villager.summonedTeam
        val origin = villager.position()
        val libraries = ArrayList<SiteCoreBlockEntity>()
        val farmlands = ArrayList<SiteCoreBlockEntity>()
        val reactors = ArrayList<SiteCoreBlockEntity>()
        for (site in SiteCores.inLevel(level)) {
            if (site.isRemoved || site.health <= 0) continue
            when {
                site.buildingId == Buildings.LIBRARY.id && site.team == team -> libraries.add(site)
                site.buildingId == Buildings.FARMLAND.id && site.team == team -> farmlands.add(site)
                site.buildingId == Buildings.MINERAL_REACTOR.id && site.team != team -> reactors.add(site)
            }
        }
        farmlands.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        reactors.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        return buildList {
            addAll(libraries)
            addAll(farmlands)
            addAll(reactors)
        }
    }

    private fun siteButton(level: ServerLevel, site: SiteCoreBlockEntity): GuiElement {
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        val posText = "(${site.blockPos.x}, ${site.blockPos.y}, ${site.blockPos.z})"
        return when (site.buildingId) {
            Buildings.LIBRARY.id -> libraryButton(level, site, dist, posText)
            Buildings.FARMLAND.id -> farmlandButton(level, site, dist, posText)
            Buildings.MINERAL_REACTOR.id -> reactorButton(site, dist, posText)
            else -> blank
        }
    }

    private fun libraryButton(level: ServerLevel, site: SiteCoreBlockEntity, dist: Int, posText: String): GuiElement {
        val existing = LibraryWork.existingLibrarian(level, villager.summonedTeam)
        val blocked = existing != null && existing !== villager
        val targeted = villager.mind.callDestination() == site.blockPos
        val builder = ItemStackBuilder.of(Items.LECTERN)
            .setName(
                line(
                    "大图书馆 · 距村民 $dist 格${if (targeted) " [前往中]" else ""}",
                    if (blocked) ChatFormatting.GRAY else ChatFormatting.LIGHT_PURPLE,
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${site.health}/${site.maxHealth(Buildings.LIBRARY)}"))
            .appendLore(line("模式：${if (site.librarySupplyShelves) "供给附魔台书架" else "产书入库（默认）"}"))
        if (blocked) {
            builder.appendLore(line("本队已有其他存活的图书管理员，无法重复转职", ChatFormatting.RED))
        } else if (villager.isLibrarian()) {
            builder.appendLore(line("左键令该图书管理员立刻返回大图书馆", ChatFormatting.YELLOW))
        } else if (villager.isFarmer()) {
            builder.appendLore(line("左键指派前往大图书馆转职（安全归还锄头）", ChatFormatting.YELLOW))
        } else {
            builder.appendLore(line("左键指派前往大图书馆成为图书管理员", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val nowExisting = LibraryWork.existingLibrarian(level, villager.summonedTeam)
            if (nowExisting != null && nowExisting !== villager) {
                viewer.sendSystemMessage(Component.literal("本队已有其他存活的图书管理员"))
                viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                return@GuiElement
            }
            MineralReactorCapture.cancelFor(villager)
            villager.callRequester = viewer.uuid
            villager.mind.acceptCall(site.blockPos, viewer.uuid)
            viewer.sendSystemMessage(Component.literal("已指派该村民前往大图书馆（距此约 $dist 格）"))
            viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
            close()
        }
    }

    private fun farmlandButton(level: ServerLevel, site: SiteCoreBlockEntity, dist: Int, posText: String): GuiElement {
        val blocked = villager.isLibrarian()
        val assigned = villager.assignedFarm == site.blockPos || villager.mind.callDestination() == site.blockPos
        val mature = FarmlandWork.countMatureWheat(level, site)
        val farmers = FarmlandWork.farmerCount(level, site)
        val builder = ItemStackBuilder.of(Items.COMPOSTER)
            .setName(
                line(
                    "农田（${levelMark(site.buildingLevel)}级）· 距村民 $dist 格${if (assigned) " [已指定]" else ""}",
                    when {
                        blocked -> ChatFormatting.GRAY
                        assigned -> ChatFormatting.GREEN
                        else -> ChatFormatting.GOLD
                    },
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${site.health}/${site.maxHealth(Buildings.FARMLAND)}"))
            .appendLore(line("成熟小麦：$mature 株 · 驻守农民：$farmers 名"))
        if (blocked) {
            builder.appendLore(line("图书管理员无法改派农田（避免损失记录点）", ChatFormatting.RED))
        } else if (villager.isFarmer()) {
            builder.appendLore(line("左键指派该农民转场并优先照看此农田", ChatFormatting.YELLOW))
        } else {
            builder.appendLore(line("左键指派该村民前往此处成为农民", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            if (villager.isLibrarian()) {
                viewer.sendSystemMessage(Component.literal("图书管理员无法改派农田"))
                viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                return@GuiElement
            }
            MineralReactorCapture.cancelFor(villager)
            villager.callRequester = viewer.uuid
            villager.assignedFarm = site.blockPos.immutable()
            villager.mind.acceptCall(site.blockPos, viewer.uuid)
            viewer.sendSystemMessage(Component.literal("已指派该村民前往目标农田（距此约 $dist 格）"))
            viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
            close()
        }
    }

    private fun reactorButton(site: SiteCoreBlockEntity, dist: Int, posText: String): GuiElement {
        val ownerText = if (site.team.isEmpty()) "中立" else "敌方占领"
        val blocked = !villager.unemployed()
        val builder = ItemStackBuilder.of(Items.FURNACE)
            .setName(
                line(
                    "矿物反应堆（$ownerText）· 距村民 $dist 格",
                    if (blocked) ChatFormatting.GRAY else ChatFormatting.AQUA,
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${site.health}/${site.maxHealth(Buildings.MINERAL_REACTOR)}"))
        if (blocked) {
            builder.appendLore(line("仅无职业唤灵·村民可占领矿物反应堆", ChatFormatting.RED))
        } else {
            builder.appendLore(line("左键指派该村民前往占领此反应堆", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = MineralReactorCapture.tryAssign(site, viewer, villager)
            viewer.sendSystemMessage(Component.literal(message))
            viewer.playNotifySound(
                if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO,
                SoundSource.PLAYERS,
                1f,
                1f,
            )
            if (ok) close()
        }
    }

    private fun line(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { style -> style.withColor(color).withItalic(false) }

    private companion object {
        const val INFO_SLOT = 0
        const val CANCEL_SLOT = 2
        const val FOLLOW_SLOT = 4
        const val HOE_SLOT = 6
        const val CLOSE_SLOT = 8
        const val WORK_ORIGIN = 9
        const val WORK_SLOTS = 27
        const val EMPTY_HINT_SLOT = 22
    }
}
