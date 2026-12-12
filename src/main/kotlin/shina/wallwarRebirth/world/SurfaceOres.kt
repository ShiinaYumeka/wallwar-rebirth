package shina.wallwarRebirth.world
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.Classes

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
import java.util.WeakHashMap

object SurfaceOres {
    private const val CACHE_COLUMNS_PER_TICK = 512
    private const val CACHE_REFRESH_TICKS = 200L

    private data class Bounds(val minX: Int, val maxX: Int, val minZ: Int, val maxZ: Int)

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
        isOre(level.getBlockState(pos).block) && !shina.wallwarRebirth.building.SiteCores.ownsBlock(level, pos)

    fun nearestPile(
        level: ServerLevel,
        from: Vec3,
        ignore: Set<Long> = emptySet(),
        accept: (BlockPos) -> Boolean = { true },
    ): List<BlockPos> {
        val ores = ArrayList<BlockPos>()
        val tutorialBounds = if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            shina.wallwarRebirth.tutorial.TutorialManager.slotBoundsFor(from)
        } else {
            null
        }
        val minX: Int
        val maxX: Int
        val minZ: Int
        val maxZ: Int
        if (tutorialBounds != null) {
            minX = tutorialBounds.minX + 1
            maxX = tutorialBounds.maxX
            minZ = tutorialBounds.minZ + 1
            maxZ = tutorialBounds.maxZ
        } else {
            val size = Match.mapSize
            val min = -size / 2
            val max = min + size - 1
            minX = min + 1
            maxX = max
            minZ = min + 1
            maxZ = max
        }
        for (x in minX until maxX) {
            for (z in minZ until maxZ) {
                val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                for (y in top - 2..top + 1) {
                    val pos = BlockPos(x, y, z)
                    if (pos.asLong() !in ignore && isMineableOre(level, pos) && accept(pos)) ores.add(pos)
                }
            }
        }
        if (ores.isEmpty()) return emptyList()
        val start = ores.minBy { from.distanceToSqr(Vec3.atCenterOf(it)) }
        val left = ores.map { it.asLong() }.toMutableSet()
        val pile = ArrayList<BlockPos>()
        val queue = ArrayDeque<BlockPos>()
        queue.add(start)
        left.remove(start.asLong())
        while (queue.isNotEmpty()) {
            val pos = queue.removeFirst()
            pile.add(pos)
            for (dx in -1..1) {
                for (dz in -1..1) {
                    for (dy in -1..1) {
                        if (dx == 0 && dy == 0 && dz == 0) continue
                        val near = pos.offset(dx, dy, dz)
                        if (left.remove(near.asLong())) queue.add(near)
                    }
                }
            }
        }
        return pile
    }

    fun stepSharedOreCache(level: ServerLevel, origin: BlockPos) {
        val cache = cacheFor(level, origin)
        val now = level.gameTime
        if (cache.lastSteppedTick == now) return
        if (cache.cursorX > cache.bounds.maxX) {
            if (cache.hasSnapshot && now - cache.sweepFinishedAt < CACHE_REFRESH_TICKS) return
            cache.cursorX = cache.bounds.minX
            cache.cursorZ = cache.bounds.minZ
            cache.scanning.clear()
        }
        cache.lastSteppedTick = now
        var processed = 0
        while (cache.cursorX <= cache.bounds.maxX && processed < CACHE_COLUMNS_PER_TICK) {
            val x = cache.cursorX
            val z = cache.cursorZ
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            for (y in top - 2..top + 1) {
                val pos = BlockPos(x, y, z)
                if (isMineableOre(level, pos)) {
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
        cacheFor(level, origin).version

    fun cachedOresNear(level: ServerLevel, center: BlockPos, radius: Int): Pair<Int, Boolean> {
        val cache = cacheFor(level, center)
        val radiusSq = radius * radius
        var count = 0
        for (pos in cache.snapshot) {
            val dx = pos.x - center.x
            val dz = pos.z - center.z
            if (dx * dx + dz * dz <= radiusSq) count++
        }
        return count to cache.hasSnapshot
    }

    private fun cacheFor(level: ServerLevel, origin: BlockPos): RegionOreCache {
        val bounds = boundsFor(level, Vec3.atCenterOf(origin))
        val levelCaches = caches.getOrPut(level) { HashMap() }
        return levelCaches.getOrPut(bounds) { RegionOreCache(bounds) }
    }

    private fun boundsFor(level: ServerLevel, from: Vec3): Bounds {
        val tutorialBounds = if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            shina.wallwarRebirth.tutorial.TutorialManager.slotBoundsFor(from)
        } else {
            null
        }
        return if (tutorialBounds != null) {
            Bounds(tutorialBounds.minX + 1, tutorialBounds.maxX - 1, tutorialBounds.minZ + 1, tutorialBounds.maxZ - 1)
        } else {
            val size = Match.mapSize
            val min = -size / 2 + 1
            val max = -size / 2 + size - 2
            Bounds(min, max, min, max)
        }
    }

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
