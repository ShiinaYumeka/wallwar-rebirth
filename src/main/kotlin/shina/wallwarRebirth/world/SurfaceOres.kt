package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.stats.Stats
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.Classes
import java.util.WeakHashMap

object SurfaceOres {
    private const val CACHE_COLUMNS_PER_TICK = 512
    private const val CACHE_REFRESH_TICKS = 200L

    private data class Bounds(val minX: Int, val maxX: Int, val minZ: Int, val maxZ: Int) {
        operator fun contains(pos: BlockPos) = pos.x in minX..maxX && pos.z in minZ..maxZ
    }

    private class RegionOreCache(val bounds: Bounds) {
        val snapshot: MutableSet<BlockPos> = LinkedHashSet()
        val scanning: MutableSet<BlockPos> = LinkedHashSet()
        var cursorX: Int = bounds.minX
        var cursorZ: Int = bounds.minZ
        var hasSnapshot: Boolean = false
        var sweepFinishedAt: Long = -CACHE_REFRESH_TICKS
        var lastSteppedTick: Long = -1L
        var version: Int = 0
    }

    private val caches = WeakHashMap<ServerLevel, HashMap<Bounds, RegionOreCache>>()
    fun harvest(world: Level, player: ServerPlayer, pos: BlockPos, state: BlockState): Boolean {
        if (world !is ServerLevel || !Match.isArena(world)) return true
        if (!handles(state.block)) return true
        if (!player.hasCorrectToolForDrops(state)) return true
        val tool = player.mainHandItem
        val drops = Block.getDrops(state, world, pos, null, player, tool)
        player.awardStat(Stats.BLOCK_MINED.get(state.block))
        player.causeFoodExhaustion(0.005f)
        world.destroyBlock(pos, false, player)
        noteOreRemoved(world, pos)
        val member = Match.member(player.uuid)
        val extra = member != null && Classes.isMiner(member.classLocked, member.classId)
        for (stack in drops) {
            val smelted = smelt(stack)
            Block.popResource(world, pos, smelted)
            if (extra) Block.popResource(world, pos, smelted.copy())
        }
        state.spawnAfterBreak(world, pos, tool, true)
        if (!tool.isEmpty) tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND)
        Ports.gameplayEvents.onOreMined(player)
        return false
    }

    fun isMineableOre(level: ServerLevel, pos: BlockPos): Boolean =
        isOre(level.getBlockState(pos).block) && !ArenaRuntime.protectedBlock(level, pos) && !SiteCores.ownsBlock(level, pos)

    fun nearestPile(
        level: ServerLevel,
        from: Vec3,
        ignore: Set<Long> = emptySet(),
        accept: (BlockPos) -> Boolean = { true },
    ): List<BlockPos> = nearestPileWithin(level, from, ignore, Double.POSITIVE_INFINITY, accept)

    internal fun nearestPileWithin(
        level: ServerLevel,
        from: Vec3,
        ignore: Set<Long>,
        radiusSquared: Double,
        accept: (BlockPos) -> Boolean,
    ): List<BlockPos> {
        val cache = cacheFor(level, BlockPos.containing(from)) ?: return emptyList()
        return OrePile.nearest(cache.snapshot, from, radiusSquared) { pos ->
            if (pos.asLong() in ignore || !level.chunkSource.hasChunk(pos.x shr 4, pos.z shr 4) ||
                !isMineableOre(level, pos)) return@nearest false
            // An explosion, new roof or building may have changed this column since the last sweep.
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.x, pos.z)
            pos.y in top - 2..top + 1 && accept(pos)
        }
    }

    /** Seed from the generated columns, including both layers. Restored worlds may
     * already be partly mined, so the first incremental sweep reconciles them. */
    internal fun install(level: ServerLevel, plan: ArenaLayout, restored: Boolean) {
        clearCache(level)
        val cache = register(level, Bounds(plan.min + 1, plan.max - 1, plan.min + 1, plan.max - 1))
        for (p in plan.ores.keys) {
            if (p !in cache.bounds) continue
            cache.snapshot.add(p)
            cache.snapshot.add(p.above())
        }
        plan.scatter.keys.filterTo(cache.snapshot) { it in cache.bounds }
        cache.hasSnapshot = !restored
        if (!restored) {
            cache.cursorX = cache.bounds.maxX + 1
            cache.sweepFinishedAt = level.gameTime
        }
    }

    internal fun noteOrePlaced(level: ServerLevel, pos: BlockPos) {
        val cache = cacheFor(level, pos) ?: return
        val placed = pos.immutable()
        if (cache.snapshot.add(placed)) cache.version++
        if (cache.cursorX <= cache.bounds.maxX) cache.scanning.add(placed)
    }

    fun stepSharedOreCache(level: ServerLevel, origin: BlockPos) {
        val cache = cacheFor(level, origin) ?: return
        val now = level.gameTime
        if (cache.lastSteppedTick == now) return
        if (cache.cursorX > cache.bounds.maxX) {
            if (cache.hasSnapshot && now - cache.sweepFinishedAt < CACHE_REFRESH_TICKS) return
            cache.cursorX = cache.bounds.minX
            cache.cursorZ = cache.bounds.minZ
            cache.scanning.clear()
        }
        cache.lastSteppedTick = now
        val cursor = BlockPos.MutableBlockPos()
        var processed = 0
        while (cache.cursorX <= cache.bounds.maxX && processed < CACHE_COLUMNS_PER_TICK) {
            val x = cache.cursorX
            val z = cache.cursorZ
            if (level.chunkSource.hasChunk(x shr 4, z shr 4)) {
                val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                for (y in top - 2..top + 1) {
                    if (!isMineableOre(level, cursor.set(x, y, z))) continue
                    val pos = cursor.immutable()
                    cache.scanning.add(pos)
                    if (!cache.hasSnapshot) cache.snapshot.add(pos)
                }
            }
            processed++
            cache.cursorZ++
            if (cache.cursorZ > cache.bounds.maxZ) {
                cache.cursorZ = cache.bounds.minZ
                cache.cursorX++
            }
        }
        if (cache.cursorX > cache.bounds.maxX) {
            cache.snapshot.clear()
            cache.snapshot.addAll(cache.scanning)
            cache.scanning.clear()
            cache.hasSnapshot = true
            cache.sweepFinishedAt = now
            cache.version++
        } else if (!cache.hasSnapshot) {
            cache.version++
        }
    }

    fun clearCache(level: ServerLevel? = null) {
        if (level == null) caches.clear() else caches.remove(level)
    }

    fun noteOreRemoved(level: ServerLevel, pos: BlockPos) {
        val levelCaches = caches[level] ?: return
        for (cache in levelCaches.values) {
            val removedSnap = cache.snapshot.remove(pos)
            val removedScan = cache.scanning.remove(pos)
            if (removedSnap || removedScan) cache.version++
        }
    }

    fun cacheVersion(level: ServerLevel, origin: BlockPos): Int =
        cacheFor(level, origin)?.version ?: 0

    fun cachedOresNear(level: ServerLevel, center: BlockPos, radius: Int): Pair<Int, Boolean> {
        val cache = cacheFor(level, center) ?: return 0 to false
        val radiusSq = radius * radius
        var count = 0
        for (pos in cache.snapshot) {
            val dx = pos.x - center.x
            val dz = pos.z - center.z
            if (dx * dx + dz * dz <= radiusSq) count++
        }
        return count to cache.hasSnapshot
    }

    // Regions belong to their generator. Never fall back to the match bounds
    // for a tutorial slot that is being created, recycled or unloaded.
    private fun register(level: ServerLevel, bounds: Bounds): RegionOreCache {
        val cache = RegionOreCache(bounds)
        caches.getOrPut(level) { HashMap() }[bounds] = cache
        return cache
    }

    internal fun registerRegion(level: ServerLevel, xs: IntRange, zs: IntRange) {
        register(level, Bounds(xs.first, xs.last, zs.first, zs.last))
    }

    internal fun removeRegion(level: ServerLevel, center: BlockPos) {
        caches[level]?.keys?.removeIf { center in it }
    }

    private fun cacheFor(level: ServerLevel, origin: BlockPos): RegionOreCache? =
        caches[level]?.values?.firstOrNull { origin in it.bounds }

    fun isOre(block: Block): Boolean = handles(block)

    private fun handles(block: Block): Boolean = when (block) {
        Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
        Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
        Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
        Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
        Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
        -> true
        else -> false
    }

    private fun smelt(stack: ItemStack): ItemStack {
        val ingot = when (stack.item) {
            Items.RAW_IRON -> Items.IRON_INGOT
            Items.RAW_COPPER -> Items.COPPER_INGOT
            Items.RAW_GOLD -> Items.GOLD_INGOT
            else -> return stack
        }
        return ItemStack(ingot, stack.count)
    }
}
