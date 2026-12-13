package shina.wallwarRebirth.building

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.monster.SummonedMiner
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.hideTooltip
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.world.SurfaceOres
import kotlin.math.ceil

class MinerCommandGui(
    private val viewer: ServerPlayer,
    private val miner: SummonedMiner,
) : SimpleGui(MenuType.GENERIC_9x4, viewer, false) {
    private data class HeaderKey(
        val health: Int,
        val maxHealth: Int,
        val cargo: Int,
        val status: String,
        val anchorPos: BlockPos?,
        val anchorId: String?,
        val following: Boolean,
        val enchants: String,
    )

    private data class AnchorKey(
        val pos: BlockPos,
        val buildingId: String,
        val health: Int,
        val maxHealth: Int,
        val dist: Int,
        val assigned: Boolean,
        val ores: Int,
        val oresComplete: Boolean,
        val workers: Int,
    )

    private val blank = GuiElement(ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip(), GuiElementInterface.EMPTY_CALLBACK)
    private var lastHeaderKey: HeaderKey? = null
    private var lastAnchorKeys: List<AnchorKey> = emptyList()
    private var showingEmptyHint = false
    private var lastOreVersion = -1

    init {
        title = Component.literal("指挥矿工僵尸")
        for (slot in 0 until size) setSlot(slot, blank)
        setSlot(CANCEL_SLOT, GuiElement(cancelIcon()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            miner.mind.assignMinerAnchor(null)
            if (miner.mind.following()) miner.mind.applyCommand(viewer, follow = false)
            viewer.sendSystemMessage(Component.literal("已取消该矿工的工作区指派，恢复自由采矿"))
            viewer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.8f, 1f)
            sync()
        })
        setSlot(CLOSE_SLOT, GuiElement(closeIcon()) { _, click, _, _ ->
            if (click.isLeft && !click.shift) close()
        })
        (miner.level() as? ServerLevel)?.let { SurfaceOres.stepSharedOreCache(it, miner.blockPosition()) }
        sync()
    }

    override fun onTick() {
        super.onTick()
        val level = miner.level() as? ServerLevel
        if (level == null || !miner.isAlive || miner.isRemoved ||
            viewer.level() !== level || (viewer.team?.name ?: "") != miner.summonedTeam ||
            !AgricultureWork.active(level, miner.blockPosition())
        ) {
            close()
            return
        }
        SurfaceOres.stepSharedOreCache(level, miner.blockPosition())
        sync()
    }

    private fun sync() {
        val level = miner.level() as? ServerLevel ?: return
        syncHeader(level)
        syncAnchors(level)
    }

    private fun syncHeader(level: ServerLevel) {
        val anchor = miner.mind.assignedMinerAnchor()?.let { pos ->
            SiteCores.find(level, pos)?.takeIf { !it.isRemoved && it.health > 0 && it.team == miner.summonedTeam }
        }
        val key = HeaderKey(
            health = ceil(miner.health).toInt(),
            maxHealth = ceil(miner.maxHealth).toInt(),
            cargo = miner.mind.carriedOre(),
            status = miner.mind.minerStatusSummary(level),
            anchorPos = anchor?.blockPos,
            anchorId = anchor?.buildingId,
            following = miner.mind.following(),
            enchants = pickaxeEnchantSummary(),
        )
        if (key == lastHeaderKey) return
        val prev = lastHeaderKey
        lastHeaderKey = key
        setSlot(INFO_SLOT, GuiElement(statusIcon(key), GuiElementInterface.EMPTY_CALLBACK))
        if (prev == null || prev.following != key.following) {
            setSlot(FOLLOW_SLOT, GuiElement(followIcon(key.following)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                val nowFollowing = !miner.mind.following()
                miner.mind.applyCommand(viewer, follow = nowFollowing)
                viewer.sendSystemMessage(Component.literal(if (nowFollowing) "该矿工开始跟随你" else "该矿工已解除跟随"))
                viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
                sync()
            })
        }
        if (prev == null || prev.cargo != key.cargo) {
            setSlot(DELIVER_SLOT, GuiElement(deliverIcon(key.cargo)) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                if (miner.mind.requestMinerDeliverNow()) {
                    if (miner.mind.following()) miner.mind.applyCommand(viewer, follow = false)
                    miner.mind.finishCall()
                    viewer.sendSystemMessage(Component.literal("已令该矿工立刻返程交矿（当前携带 ${miner.mind.carriedOre()} 块矿）"))
                    viewer.playNotifySound(SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f)
                    close()
                } else {
                    viewer.sendSystemMessage(Component.literal("矿工携带矿石不足 ${MatchRules.MINER_ORES_PER_CYCLE} 块，暂无法结算"))
                    viewer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
                }
            })
        }
    }

    private fun syncAnchors(level: ServerLevel) {
        val anchors = collectAnchors(level).take(WORK_SLOTS)
        if (anchors.isEmpty()) {
            if (!showingEmptyHint || lastAnchorKeys.isNotEmpty()) {
                for (i in lastAnchorKeys.indices) setSlot(WORK_ORIGIN + i, blank)
                lastAnchorKeys = emptyList()
                setSlot(EMPTY_HINT_SLOT, GuiElement(emptyHintIcon(), GuiElementInterface.EMPTY_CALLBACK))
                showingEmptyHint = true
            }
            return
        }
        if (showingEmptyHint) {
            setSlot(EMPTY_HINT_SLOT, blank)
            showingEmptyHint = false
        }
        val oreVersion = SurfaceOres.cacheVersion(level, miner.blockPosition())
        val oreChanged = oreVersion != lastOreVersion
        lastOreVersion = oreVersion

        val keys = anchors.map { site ->
            val def = if (site.buildingId == Buildings.BASE.id) Buildings.BASE else Buildings.RELAY
            val (ores, complete) = SurfaceOres.cachedOresNear(level, site.blockPos, ORE_SCAN_RADIUS)
            AnchorKey(
                pos = site.blockPos,
                buildingId = site.buildingId,
                health = site.health,
                maxHealth = site.maxHealth(def),
                dist = miner.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt(),
                assigned = miner.mind.assignedMinerAnchor() == site.blockPos || miner.mind.callDestination() == site.blockPos,
                ores = ores,
                oresComplete = complete,
                workers = assignedCount(level, site.blockPos),
            )
        }
        if (!oreChanged && keys == lastAnchorKeys) return
        for (index in keys.indices) {
            if (index >= lastAnchorKeys.size || keys[index] != lastAnchorKeys[index]) {
                setSlot(WORK_ORIGIN + index, anchorButton(level, anchors[index], keys[index]))
            }
        }
        for (index in keys.size until lastAnchorKeys.size) {
            setSlot(WORK_ORIGIN + index, blank)
        }
        lastAnchorKeys = keys
    }

    private fun pickaxeEnchantSummary(): String {
        val enchants = miner.mainHandItem.get(DataComponents.ENCHANTMENTS) ?: return ""
        if (enchants.isEmpty) return ""
        val registry = miner.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        val eff = registry.get(Enchantments.EFFICIENCY).orElse(null)?.let { enchants.getLevel(it) } ?: 0
        val fort = registry.get(Enchantments.FORTUNE).orElse(null)?.let { enchants.getLevel(it) } ?: 0
        return buildList {
            if (eff > 0) add("效率 $eff")
            if (fort > 0) add("时运 $fort")
        }.joinToString("、")
    }

    private fun statusIcon(key: HeaderKey): ItemStack {
        val builder = ItemStackBuilder.of(Items.IRON_PICKAXE)
            .setName(line("矿工僵尸状态", ChatFormatting.YELLOW))
            .appendLore(line("生命：${key.health}/${key.maxHealth}"))
            .appendLore(line("携带矿石：${key.cargo}/${MatchRules.MINER_CARGO}", ChatFormatting.GOLD))
            .appendLore(line("状态：${key.status}", ChatFormatting.AQUA))
        val pos = key.anchorPos
        val anchorText = when {
            pos != null && key.anchorId == Buildings.BASE.id -> "己方基地 (${pos.x}, ${pos.y}, ${pos.z})"
            pos != null && key.anchorId == Buildings.RELAY.id -> "传输装置 (${pos.x}, ${pos.y}, ${pos.z})"
            else -> "自由采矿（未绑定工作区）"
        }
        builder.appendLore(line("工作区：$anchorText"))
        if (key.enchants.isNotEmpty()) {
            builder.appendLore(line("铁镐附魔：${key.enchants}", ChatFormatting.LIGHT_PURPLE))
        }
        return builder.build()
    }

    private fun cancelIcon(): ItemStack = ItemStackBuilder.of(Items.BARRIER)
        .setName(line("取消指派 / 自由采矿", ChatFormatting.RED))
        .appendLore(line("解除绑定的基地或传输装置工作区"))
        .appendLore(line("恢复全图自动寻找最近的安全矿脉"))
        .build()

    private fun followIcon(following: Boolean): ItemStack = ItemStackBuilder.of(Items.LEAD)
        .setName(line(if (following) "正在跟随你（点击解除）" else "点击跟随我", if (following) ChatFormatting.GREEN else ChatFormatting.GOLD))
        .appendLore(line(if (following) "解除后将恢复挖矿作业" else "让该矿工暂时跟在你身边移动"))
        .build()

    private fun deliverIcon(cargo: Int): ItemStack {
        val ready = cargo >= MatchRules.MINER_ORES_PER_CYCLE
        return ItemStackBuilder.of(Items.CHEST)
            .setName(line("立刻返程交矿", if (ready) ChatFormatting.GREEN else ChatFormatting.GRAY))
            .appendLore(line("当前携带矿石：$cargo/${MatchRules.MINER_CARGO}"))
            .appendLore(
                line(
                    if (ready) "左键令矿工立刻前往交矿点结算" else "至少需要 ${MatchRules.MINER_ORES_PER_CYCLE} 块矿才可结算",
                    if (ready) ChatFormatting.YELLOW else ChatFormatting.RED,
                ),
            )
            .build()
    }

    private fun closeIcon(): ItemStack = ItemStackBuilder.of(Items.OAK_DOOR)
        .setName(line("关闭", ChatFormatting.WHITE))
        .build()

    private fun emptyHintIcon(): ItemStack = ItemStackBuilder.of(Items.PAPER)
        .setName(line("暂无可用的基地或传输装置", ChatFormatting.GRAY))
        .build()

    private fun collectAnchors(level: ServerLevel): List<SiteCoreBlockEntity> {
        val team = miner.summonedTeam
        val origin = miner.position()
        val bases = ArrayList<SiteCoreBlockEntity>()
        val relays = ArrayList<SiteCoreBlockEntity>()
        for (site in SiteCores.inLevel(level)) {
            if (site.isRemoved || site.health <= 0 || site.team != team) continue
            when (site.buildingId) {
                Buildings.BASE.id -> bases.add(site)
                Buildings.RELAY.id -> relays.add(site)
            }
        }
        relays.sortBy { origin.distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        return buildList {
            addAll(bases)
            addAll(relays)
        }
    }

    private fun assignedCount(level: ServerLevel, pos: BlockPos): Int =
        SummonedUnits.all().count { unit ->
            unit is SummonedMiner &&
                unit.isAlive &&
                unit.level() === level &&
                unit.summonedTeam == miner.summonedTeam &&
                (unit.mind.assignedMinerAnchor() == pos || unit.mind.callDestination() == pos)
        }

    private fun anchorButton(level: ServerLevel, site: SiteCoreBlockEntity, key: AnchorKey): GuiElement {
        val isBase = key.buildingId == Buildings.BASE.id
        val icon = if (isBase) Items.BEACON else Items.HOPPER
        val label = if (isBase) "己方基地" else "传输装置"
        val posText = "(${key.pos.x}, ${key.pos.y}, ${key.pos.z})"
        val oreColor = when {
            !key.oresComplete -> ChatFormatting.GRAY
            key.ores >= 24 -> ChatFormatting.GREEN
            key.ores > 0 -> ChatFormatting.YELLOW
            else -> ChatFormatting.RED
        }
        val oreText = if (key.oresComplete) {
            "周围 ${ORE_SCAN_RADIUS} 格内表面矿石：${key.ores} 块"
        } else {
            "周围 ${ORE_SCAN_RADIUS} 格内表面矿石：统计中（已发现 ${key.ores} 块）"
        }
        val builder = ItemStackBuilder.of(icon)
            .setName(
                line(
                    "$label · 距矿工 ${key.dist} 格${if (key.assigned) " [当前作业区]" else ""}",
                    when {
                        key.assigned -> ChatFormatting.GREEN
                        isBase -> ChatFormatting.AQUA
                        else -> ChatFormatting.GOLD
                    },
                ),
            )
            .appendLore(line("位置：$posText · 生命 ${key.health}/${key.maxHealth}"))
            .appendLore(line(oreText, oreColor))
            .appendLore(line("已指派到此处的矿工：${key.workers} 只"))
            .appendLore(line("左键指派该矿工前往此处交矿并在附近挖矿", ChatFormatting.YELLOW))
        return GuiElement(builder.build()) { _, click, _, _ ->
            if (!click.isLeft || click.shift) return@GuiElement
            val (ok, message) = Relay.assignMiner(site, level, miner, viewer.uuid)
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
        const val DELIVER_SLOT = 6
        const val CLOSE_SLOT = 8
        const val WORK_ORIGIN = 9
        const val WORK_SLOTS = 27
        const val EMPTY_HINT_SLOT = 22
        const val ORE_SCAN_RADIUS = 40
    }
}
