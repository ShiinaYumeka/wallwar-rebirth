package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules

internal enum class BarrierStyle(val hp: Int) {
    ICE(MatchRules.BARRIER_ICE_HEALTH),
    ROCK(MatchRules.BARRIER_ROCK_HEALTH),
    FENCE(MatchRules.BARRIER_FENCE_HEALTH);

    fun material(y: Int): Block = when (this) {
        ICE -> if (y % 3 == 0) Blocks.BLUE_ICE else Blocks.PACKED_ICE
        ROCK -> if (y % 2 == 0) Blocks.RED_SANDSTONE else Blocks.TERRACOTTA
        FENCE -> if (y % 3 == 0) Blocks.OAK_FENCE else Blocks.JUNGLE_FENCE
    }
}

internal class BarrierSpan(val id: String, val name: String, val blocks: List<BlockPos>,
                           val maxHealth: Int, val labelPos: BlockPos, val style: BarrierStyle) {
    var health = maxHealth
    var label: Display.TextDisplay? = null
}

internal object ArenaBarriers {
    private var plan: ArenaLayout? = null
    private val cells = hashMapOf<BlockPos, BarrierSpan>()

    fun install(layout: ArenaLayout, level: ServerLevel, saved: CompoundTag?) {
        check(level.dimension() == MatchRules.DIMENSION)
        plan = layout
        val state = saved?.getCompoundOrEmpty("Barriers")
        check(layout.barriers.distinctBy { it.id }.size == layout.barriers.size)
        for (span in layout.barriers) {
            span.health = state?.getIntOr(span.id, span.maxHealth)?.coerceIn(0, span.maxHealth) ?: span.maxHealth
            if (span.health == 0) layout.open(span)
            for (p in span.blocks) {
                if (span.health > 0) check(cells.put(p, span) == null)
                val material = span.style.material(p.y)
                if (span.health > 0) {
                    level.setBlock(p, material.defaultBlockState(), Block.UPDATE_ALL)
                } else if (level.getBlockState(p).`is`(material) && !SiteCores.ownsBlock(level, p)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
                }
                if (layout.gated) level.pathTypeCache.invalidate(p)
            }
        }
    }

    fun save(tag: CompoundTag) {
        val state = CompoundTag()
        for (span in plan?.barriers.orEmpty()) state.putInt(span.id, span.health)
        tag.put("Barriers", state)
    }

    fun holds(level: Level, p: BlockPos) = ArenaRuntime.active(level) && p in cells
    fun ownsLabel(entity: Entity) = plan?.barriers?.any { it.label === entity } == true

    fun finish() {
        for (span in plan?.barriers.orEmpty()) {
            span.label?.discard()
            span.label = null
        }
    }

    fun clear() {
        cells.clear()
        plan = null
    }

    fun display(level: ServerLevel) {
        if (level.dimension() != MatchRules.DIMENSION) return
        for (span in plan?.barriers.orEmpty()) {
            val p = span.labelPos
            if (span.health == 0 || !level.chunkSource.hasChunk(p.x shr 4, p.z shr 4)) continue
            val text = Component.literal("${span.name} · 生命 ${span.health}/${span.maxHealth}")
            val old = span.label
            if (old != null && !old.isRemoved) {
                if (old.text != text) old.text = text
                continue
            }
            val label = Display.TextDisplay(EntityType.TEXT_DISPLAY, level).apply {
                setPos(p.x + 0.5, p.y + 0.35, p.z + 0.5)
                billboardConstraints = Display.BillboardConstraints.CENTER
                this.text = text
                addTag("wallwar_barrier_label")
            }
            span.label = label
            level.addFreshEntity(label)
        }
    }

    fun mine(player: ServerPlayer, p: BlockPos): Boolean {
        if (!holds(player.level(), p) || !Match.isFight() || !player.isAlive || player.isSpectator ||
            Match.member(player.uuid)?.team.isNullOrEmpty()) return false
        damage(player.level(), cells.getValue(p), 1)
        return true
    }

    fun blast(level: ServerLevel, center: Vec3, radius: Double, amount: Int) {
        if (!ArenaRuntime.active(level) || !Match.isFight() || amount <= 0) return
        // Unique IDs are checked at install. Never apply damage in the per-block loop.
        for (span in plan?.barriers.orEmpty()) {
            if (span.health > 0 && span.blocks.any { AABB(it).distanceToSqr(center) <= radius * radius }) {
                damage(level, span, amount)
            }
        }
    }

    private fun damage(level: ServerLevel, span: BarrierSpan, amount: Int) {
        span.health = (span.health - amount).coerceAtLeast(0)
        if (span.health == 0) {
            span.label?.discard()
            span.label = null
            plan?.open(span)
            for (p in span.blocks) {
                cells.remove(p)
                level.levelEvent(2001, p, Block.getId(level.getBlockState(p)))
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
                // The vanilla cache can retain FENCE until the chunk is ticking.
                if (plan?.gated == true) level.pathTypeCache.invalidate(p)
            }
            level.players().forEach { it.sendSystemMessage(Component.literal("【${span.name}】已被凿穿！")) }
        } else display(level)
        ArenaRuntime.changed(level)
    }
}
