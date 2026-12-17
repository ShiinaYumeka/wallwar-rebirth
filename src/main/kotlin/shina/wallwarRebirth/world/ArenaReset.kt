package shina.wallwarRebirth.world

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.TicketStorage
import net.minecraft.world.level.chunk.storage.EntityStorage
import net.minecraft.world.level.chunk.storage.IOWorker
import net.minecraft.world.level.chunk.storage.SectionStorage
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.level.storage.LevelResource
import org.slf4j.LoggerFactory
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.rules.MatchRules
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import java.util.function.BooleanSupplier

object ArenaReset {
    private val logger = LoggerFactory.getLogger("wallwar-rebirth")
    private var resetting: ServerLevel? = null

    @JvmStatic
    fun suppressChunkSave(level: ServerLevel): Boolean = resetting === level

    fun wipe(level: ServerLevel): Boolean {
        if (resetting != null) return false
        resetting = level
        return try {
            check(level.dimension() == MatchRules.DIMENSION && level.players().isEmpty()) {
                "只能重置已疏散玩家的竞技场"
            }
            ArenaBridges.clear()
            for (core in SiteCores.inLevel(level)) core.destroy()
            discardCreatures(level)
            val chunkMap = level.chunkSource.chunkMap
            val positions = unload(level)
            level.entityManager.saveAll()
            level.poiManager.flushAll()
            chunkMap.synchronize(true).join()
            val entities = entityRegions(level)
            val poi = poiRegions(level)
            entities.synchronize(true).join()
            poi.synchronize(true).join()
            val folder = DimensionType.getStorageFolder(level.dimension(), level.server.getWorldPath(LevelResource.ROOT))
            positions.addAll(chunkPositions(folder.resolve("region")))
            positions.addAll(chunkPositions(folder.resolve("entities")))
            positions.addAll(chunkPositions(folder.resolve("poi")))
            erase(chunkMap, positions)
            erase(entities, positions)
            erase(poi, positions)
            clearPoi(level)
            chunkMap.chunkTypeCache.clear()
            level.chunkSource.clearCache()
            logger.info("竞技场已清空 {} 个区块", positions.size)
            true
        } catch (error: Exception) {
            logger.error("重置竞技场失败", error)
            false
        } finally {
            resetting = null
        }
    }

    private fun discardCreatures(level: ServerLevel) {
        val present = ArrayList<Entity>()
        level.allEntities.forEach { present.add(it) }
        for (entity in present) {
            if (entity is Player || entity.isRemoved) continue
            entity.discard()
        }
    }

    private fun unload(level: ServerLevel): MutableSet<ChunkPos> {
        val source = level.chunkSource
        val map = source.chunkMap
        val tickets = level.dataStorage.computeIfAbsent(TicketStorage.TYPE)
        val positions = LinkedHashSet<ChunkPos>()
        val budget = BooleanSupplier { true }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        do {
            // 由票据管理器降级区块，区块的卸载队列和票据状态才会一起更新。
            tickets.removeTicketIf({ _, _ -> true }, null)
            source.runDistanceManagerUpdates()
            for (holder in map.updatingChunkMap.values) positions.add(holder.pos)
            for (holder in map.pendingUnloads.values) positions.add(holder.pos)
            map.processUnloads(budget)
            source.runDistanceManagerUpdates()
            if (map.updatingChunkMap.isEmpty() && map.pendingUnloads.isEmpty() && !source.hasActiveTickets()) {
                return positions
            }
            if (!source.pollTask()) LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
        } while (System.nanoTime() - deadline < 0)
        error("竞技场区块卸载超时，仍有 ${map.updatingChunkMap.size} 个已加载区块和 ${map.pendingUnloads.size} 个待卸载区块")
    }

    private fun entityRegions(level: ServerLevel): SimpleRegionStorage {
        return (level.entityManager.permanentStorage as EntityStorage).simpleRegionStorage
    }

    private fun poiRegions(level: ServerLevel): SimpleRegionStorage {
        return (level.poiManager as SectionStorage<*, *>).simpleRegionStorage
    }

    private fun clearPoi(level: ServerLevel) {
        val poi = level.poiManager
        val sections = poi as SectionStorage<*, *>
        sections.storage.clear()
        sections.dirtyChunks.clear()
        sections.pendingLoads.clear()
        sections.loadedChunks.clear()
        poi.loadedChunks.clear()
    }

    private fun erase(storage: SimpleRegionStorage, positions: Collection<ChunkPos>) {
        if (positions.isEmpty()) return
        val futures = positions.map { pos ->
            storage.write(pos, IOWorker.STORE_EMPTY).whenComplete { _, error ->
                if (error != null) logger.warn("删除区块 {} 失败", pos, error)
            }
        }
        CompletableFuture.allOf(*futures.toTypedArray()).join()
        storage.synchronize(true).join()
    }

    private fun chunkPositions(directory: Path): Set<ChunkPos> {
        if (!Files.isDirectory(directory)) return emptySet()
        val found = HashSet<ChunkPos>()
        Files.newDirectoryStream(directory).use { stream ->
            for (file in stream) {
                val name = file.fileName.toString()
                if (!name.startsWith("r.") || !name.endsWith(".mca")) continue
                val parts = name.removeSuffix(".mca").split('.')
                if (parts.size != 3) continue
                val regionX = parts[1].toIntOrNull() ?: continue
                val regionZ = parts[2].toIntOrNull() ?: continue
                val header = readHeader(file)
                if (header == null) {
                    for (localX in 0..31) {
                        for (localZ in 0..31) found.add(ChunkPos(regionX * 32 + localX, regionZ * 32 + localZ))
                    }
                    continue
                }
                for (index in 0 until 1024) {
                    val offset = index * 4
                    val sector = ((header[offset].toInt() and 0xFF) shl 16) or
                        ((header[offset + 1].toInt() and 0xFF) shl 8) or
                        (header[offset + 2].toInt() and 0xFF)
                    if (sector == 0) continue
                    found.add(ChunkPos(regionX * 32 + (index and 31), regionZ * 32 + (index shr 5)))
                }
            }
        }
        return found
    }

    private fun readHeader(file: Path): ByteArray? {
        return try {
            Files.newInputStream(file).use { input ->
                val header = ByteArray(4096)
                var read = 0
                while (read < header.size) {
                    val count = input.read(header, read, header.size - read)
                    if (count < 0) return null
                    read += count
                }
                header
            }
        } catch (_: Exception) {
            null
        }
    }
}
