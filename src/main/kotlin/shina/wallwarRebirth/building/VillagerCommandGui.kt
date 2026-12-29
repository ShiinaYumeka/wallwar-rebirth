package shina.wallwarRebirth.building

import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.BridgeRepair
import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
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
    private data class HeaderKey(
        val profession: String,
        val health: Int,
        val maxHealth: Int,
        val status: String,
        val wheat: Int,
        val notes: Int,
        val shelves: Int,
        val following: Boolean,
        val hoeName: String?,
    )

    private data class SiteKey(
        val pos: BlockPos,
        val buildingId: String,
        val level: Int,
        val health: Int,
        val maxHealth: Int,
        val dist: Int,
        val flagA: Boolean,
        val flagB: Boolean,
        val metricA: Int,
        val metricB: Int,
        val extraText: String,
    )

    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)
    private var lastHeaderKey: HeaderKey? = null
    private var lastSiteKeys: List<SiteKey> = emptyList()
    private var showingEmptyHint = false

    init {
        title = Component.literal("指挥村民 · ${professionLabel()}")
        for (slot in 0 until size) setSlot(slot, blank)
        setSlot(CANCEL_SLOT, GuiElement(cancelIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            villager.cancelAllTasks(viewer)
            viewer.sendSystemMessage(Component.literal("已取消该村民当前指派，恢复自由活动"))
            viewer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.8f, 1f)
            sync()
        })
        setSlot(CLOSE_SLOT, GuiElement(closeIcon()) { _, click, _, _ ->
            if (click.isLeft && !click.shift) close()
        })
        sync()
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
        sync()
    }

    private fun sync() {
        val level = villager.level() as? ServerLevel ?: return
        syncHeader(level)
        syncSites(level)
    }

    private fun syncHeader(level: ServerLevel) {
        val profession = professionLabel()
        val hoeName = if (villager.isFarmer() && !villager.mainHandItem.isEmpty && villager.mainHandItem.`is`(ItemTags.HOES)) {
            villager.mainHandItem.hoverName.string
        } else {
            null
        }
        val key = HeaderKey(
            profession = profession,
            health = ceil(villager.health).toInt(),
            maxHealth = ceil(villager.maxHealth).toInt(),
            status = villager.statusSummary(level),
            wheat = if (villager.isFarmer()) villager.wheatCount() else 0,
            notes = if (villager.isLibrarian()) villager.librarianNotes else 0,
            shelves = if (villager.isLibrarian()) villager.librarianShelvesCarried else 0,
            following = villager.mind.following(),
            hoeName = hoeName,
        )
        if (key == lastHeaderKey) return
        val prev = lastHeaderKey
        lastHeaderKey = key
        if (prev != null && prev.profession != key.profession) {
            title = Component.literal("指挥村民 · ${key.profession}")
        }
        setSlot(INFO_SLOT, GuiElement(statusIcon(key), GuiElementInterface.EMPTY_CALLBACK))
        if (prev == null || prev.following != key.following) {
            setSlot(FOLLOW_SLOT, GuiElement(followIcon(key.following)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                val nowFollowing = !villager.mind.following()
                if (nowFollowing) {
                    BridgeRepair.cancelFor(villager)
                    MineralReactorCapture.cancelFor(villager)
                    villager.mind.finishCall()
                    villager.longTravel.reset()
                }
                villager.mind.applyCommand(viewer, follow = nowFollowing)
                viewer.sendSystemMessage(Component.literal(if (nowFollowing) "该村民开始跟随你" else "该村民已解除跟随"))
                viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
                sync()
            })
        }
        if (prev == null || prev.hoeName != key.hoeName) {
            if (key.hoeName != null) {
                setSlot(HOE_SLOT, GuiElement(takeHoeIcon()) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    if (villager.takeBackHoe(viewer)) {
                        viewer.sendSystemMessage(Component.literal("已从农民手中取回锄头"))
                        sync()
                    }
                })
            } else {
                setSlot(HOE_SLOT, blank)
            }
        }
    }

    private fun syncSites(level: ServerLevel) {
        val bridges = ArenaBridges.broken(level)
        val sites = collectWorkSites(level).take(WORK_SLOTS - bridges.size)
        if (sites.isEmpty() && bridges.isEmpty()) {
            if (!showingEmptyHint || lastSiteKeys.isNotEmpty()) {
                for (i in lastSiteKeys.indices) setSlot(WORK_ORIGIN + i, blank)
                lastSiteKeys = emptyList()
                setSlot(EMPTY_HINT_SLOT, GuiElement(emptyHintIcon(), GuiElementInterface.EMPTY_CALLBACK))
                showingEmptyHint = true
            }
            return
        }
        if (showingEmptyHint) {
            setSlot(EMPTY_HINT_SLOT, blank)
            showingEmptyHint = false
        }
        val keys = sites.map { site -> buildSiteKey(level, site) } + bridges.map { bridge ->
            val near = ArenaBridges.repairHead(bridge, villager.blockPosition())
            SiteKey(near, "bridge", 0, 0, 0, villager.position().distanceTo(Vec3.atCenterOf(near)).toInt(),
                !villager.unemployed(), false, 0, 0, bridge.span.name)
        }
        if (keys == lastSiteKeys) return
        for (index in keys.indices) {
            if (index >= lastSiteKeys.size || keys[index] != lastSiteKeys[index]) {
                val key = keys[index]
                if (index < sites.size) {
                    setSlot(WORK_ORIGIN + index, siteButton(level, sites[index], key))
                    continue
                }
                val bridge = bridges[index - sites.size]
                val icon = ItemStackBuilder.of(Items.ANVIL)
                    .setName(line("${key.extraText} · 距村民 ${key.dist} 格", ChatFormatting.GOLD))
                    .appendLore(if (key.flagA) line("仅无职业唤灵·村民可修复桥梁", ChatFormatting.RED)
                        else line("左键派遣，抵达后消耗村民并修复桥梁", ChatFormatting.YELLOW))
                    .build()
                setSlot(WORK_ORIGIN + index, GuiElement(icon) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    val (ok, message) = BridgeRepair.tryAssign(bridge, viewer, villager)
                    viewer.sendSystemMessage(Component.literal(message))
                    if (ok) close()
                })
            }
        }
        for (index in keys.size until lastSiteKeys.size) {
            setSlot(WORK_ORIGIN + index, blank)
        }
        lastSiteKeys = keys
    }

    private fun buildSiteKey(level: ServerLevel, site: SiteCoreBlockEntity): SiteKey {
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return when (site.buildingId) {
            Buildings.LIBRARY.id -> SiteKey(
                pos = site.blockPos,
                buildingId = site.buildingId,
                level = site.buildingLevel,
                health = site.health,
                maxHealth = site.maxHealth(Buildings.LIBRARY),
                dist = dist,
                flagA = (LibraryWork.existingLibrarian(level, site) ?: LibraryWork.incomingCandidate(level, site.team, site.blockPos))
                    ?.let { it !== villager } == true,
                flagB = villager.mind.callDestination() == site.blockPos,
                metricA = if (site.librarySupplyShelves) 1 else 0,
                metricB = 0,
                extraText = professionLabel(),
            )
            Buildings.FARMLAND.id -> SiteKey(
                pos = site.blockPos,
                buildingId = site.buildingId,
                level = site.buildingLevel,
                health = site.health,
                maxHealth = site.maxHealth(Buildings.FARMLAND),
                dist = dist,
                flagA = villager.isLibrarian(),
                flagB = villager.assignedFarm == site.blockPos || villager.mind.callDestination() == site.blockPos,
                metricA = FarmlandWork.countMatureWheat(level, site),
                metricB = FarmlandWork.farmerCount(level, site),
                extraText = professionLabel(),
            )
            Buildings.MINERAL_REACTOR.id -> SiteKey(
                pos = site.blockPos,
                buildingId = site.buildingId,
                level = site.buildingLevel,
                health = site.health,
                maxHealth = site.maxHealth(Buildings.MINERAL_REACTOR),
                dist = dist,
                flagA = !villager.unemployed(),
                flagB = false,
                metricA = 0,
                metricB = 0,
                extraText = if (site.team.isEmpty()) "中立" else "敌方占领",
            )
            else -> SiteKey(site.blockPos, site.buildingId, site.buildingLevel, site.health, 0, dist, false, false, 0, 0, "")
        }
    }

    private fun professionLabel(): String = when {
        villager.isLibrarian() -> "图书管理员"
        villager.isFarmer() -> "农民"
        else -> "无职业村民"
    }

    private fun statusIcon(key: HeaderKey): ItemStack {
        val icon = when {
            villager.isLibrarian() -> Items.LECTERN
            villager.isFarmer() -> Items.COMPOSTER
            else -> Items.EMERALD
        }
        val builder = ItemStackBuilder.of(icon)
            .setName(line("当前身份：${key.profession}", ChatFormatting.YELLOW))
            .appendLore(line("生命：${key.health}/${key.maxHealth}"))
            .appendLore(line("状态：${key.status}", ChatFormatting.AQUA))
        if (villager.isFarmer()) {
            builder.appendLore(line("携带小麦：${key.wheat} 个（达到 ${MatchRules.FARMER_DEPOSIT_THRESHOLD} 个后交麦）"))
            builder.appendLore(line("手持工具：${key.hoeName ?: "无（持锄右键农民可交付）"}"))
        } else if (villager.isLibrarian()) {
            builder.appendLore(line("记录点：${key.notes}/${MatchRules.LIBRARY_MAX_NOTES}"))
            if (key.shelves > 0) {
                builder.appendLore(line("正携带书架：${key.shelves} 个", ChatFormatting.LIGHT_PURPLE))
            }
        }
        return builder.build()
    }

    private fun cancelIcon(): ItemStack = ItemStackBuilder.of(Items.BARRIER)
        .setName(line("取消指派 / 自由活动", ChatFormatting.RED))
        .appendLore(line("清除当前的召集、指定农田、占领或跟随状态"))
        .build()

    private fun followIcon(following: Boolean): ItemStack = ItemStackBuilder.of(Items.LEAD)
        .setName(line(if (following) "正在跟随你（点击解除）" else "点击跟随我", if (following) ChatFormatting.GREEN else ChatFormatting.GOLD))
        .appendLore(line(if (following) "解除后将恢复自由活动或工作" else "让该村民暂时跟在你身边移动"))
        .build()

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
                site.buildingId == Buildings.MINERAL_REACTOR.id && MineralReactorCapture.canOccupy(site, viewer) -> reactors.add(site)
            }
        }
        libraries.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        farmlands.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        reactors.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        return buildList {
            addAll(libraries)
            addAll(farmlands)
            addAll(reactors)
        }
    }

    private fun siteButton(level: ServerLevel, site: SiteCoreBlockEntity, key: SiteKey): GuiElement {
        val posText = "(${key.pos.x}, ${key.pos.y}, ${key.pos.z})"
        return when (key.buildingId) {
            Buildings.LIBRARY.id -> libraryButton(level, site, key, posText)
            Buildings.FARMLAND.id -> farmlandButton(level, site, key, posText)
            Buildings.MINERAL_REACTOR.id -> reactorButton(site, key, posText)
            else -> blank
        }
    }

    private fun libraryButton(level: ServerLevel, site: SiteCoreBlockEntity, key: SiteKey, posText: String): GuiElement {
        val blocked = key.flagA
        val targeted = key.flagB
        val builder = ItemStackBuilder.of(Items.LECTERN)
            .setName(
                line(
                    "大图书馆 · 距村民 ${key.dist} 格${if (targeted) " [前往中]" else ""}",
                    if (blocked) ChatFormatting.GRAY else ChatFormatting.LIGHT_PURPLE,
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${key.health}/${key.maxHealth}"))
            .appendLore(line("模式：${if (key.metricA == 1) "供给附魔台书架" else "产书入库（默认）"}"))
        if (blocked) {
            builder.appendLore(line("本馆已有其他管理员或村民正在赶来", ChatFormatting.RED))
        } else if (villager.isLibrarian()) {
            builder.appendLore(line("左键指派到本馆，抵达后只记录本馆周围 32 格内的建筑", ChatFormatting.YELLOW))
        } else if (villager.isFarmer()) {
            builder.appendLore(line("左键指派前往大图书馆转职（安全归还锄头）", ChatFormatting.YELLOW))
        } else {
            builder.appendLore(line("左键指派前往大图书馆成为图书管理员", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = LibraryWork.assignVillager(site, level, villager, viewer.uuid)
            viewer.sendSystemMessage(Component.literal(message))
            viewer.playNotifySound(if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
            if (ok) close()
        }
    }

    private fun farmlandButton(level: ServerLevel, site: SiteCoreBlockEntity, key: SiteKey, posText: String): GuiElement {
        val blocked = key.flagA
        val assigned = key.flagB
        val builder = ItemStackBuilder.of(Items.COMPOSTER)
            .setName(
                line(
                    "农田（${levelMark(key.level)}级）· 距村民 ${key.dist} 格${if (assigned) " [已指定]" else ""}",
                    when {
                        blocked -> ChatFormatting.GRAY
                        assigned -> ChatFormatting.GREEN
                        else -> ChatFormatting.GOLD
                    },
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${key.health}/${key.maxHealth}"))
            .appendLore(line("成熟小麦：${key.metricA} 株 · 驻守农民：${key.metricB} 名"))
        if (blocked) {
            builder.appendLore(line("图书管理员无法改派农田（避免损失记录点）", ChatFormatting.RED))
        } else if (villager.isFarmer()) {
            builder.appendLore(line("左键指派该农民转场并优先照看此农田", ChatFormatting.YELLOW))
        } else {
            builder.appendLore(line("左键指派该村民前往此处成为农民", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = FarmlandWork.assignVillager(site, level, villager, viewer.uuid)
            viewer.sendSystemMessage(Component.literal(message))
            viewer.playNotifySound(if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
            if (ok) close()
        }
    }

    private fun reactorButton(site: SiteCoreBlockEntity, key: SiteKey, posText: String): GuiElement {
        val blocked = key.flagA
        val builder = ItemStackBuilder.of(Items.FURNACE)
            .setName(
                line(
                    "矿物反应堆（${key.extraText}）· 距村民 ${key.dist} 格",
                    if (blocked) ChatFormatting.GRAY else ChatFormatting.AQUA,
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${key.health}/${key.maxHealth}"))
        if (blocked) {
            builder.appendLore(line("仅无职业唤灵·村民可占领矿物反应堆", ChatFormatting.RED))
        } else {
            builder.appendLore(line("左键指派该村民前往占领此反应堆", ChatFormatting.YELLOW))
        }
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = MineralReactorCapture.tryAssign(site, viewer, villager)
            viewer.sendSystemMessage(Component.literal(message))
            viewer.playNotifySound(if (ok) SoundEvents.VILLAGER_YES else SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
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
