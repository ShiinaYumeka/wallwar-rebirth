package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.util.IdentityHashMap

object SiteCores {
    private val byLevel = IdentityHashMap<Level, MutableMap<BlockPos, SiteCoreBlockEntity>>()

    fun add(core: SiteCoreBlockEntity) {
        val level = core.level ?: return
        byLevel.getOrPut(level) { HashMap() }[core.blockPos] = core
    }

    fun remove(core: SiteCoreBlockEntity) {
        val level = core.level ?: return
        val cores = byLevel[level] ?: return
        if (cores[core.blockPos] === core) cores.remove(core.blockPos)
        if (cores.isEmpty()) byLevel.remove(level)
    }

    fun all(): List<SiteCoreBlockEntity> =
        buildList {
            for (cores in byLevel.values) for (core in cores.values) {
                if (!core.isRemoved) add(core)
            }
        }

    fun clear(level: Level) {
        byLevel.remove(level)
    }

    /** Server-thread, read-only iteration. Callers that remove buildings need inLevel(). */
    internal fun loaded(level: Level): Collection<SiteCoreBlockEntity> = byLevel[level]?.values.orEmpty()

    fun inLevel(level: Level): List<SiteCoreBlockEntity> =
        byLevel[level]?.values?.filterNot { it.isRemoved }.orEmpty()

    fun find(level: Level, pos: BlockPos): SiteCoreBlockEntity? =
        byLevel[level]?.get(pos)?.takeUnless { it.isRemoved }

    internal fun partOwner(level: Level, pos: BlockPos, except: SiteCoreBlockEntity? = null): SiteCoreBlockEntity? =
        byLevel[level]?.values?.firstOrNull { it !== except && !it.isRemoved && pos in it.partPositions }

    fun ownsBlock(level: Level, pos: BlockPos): Boolean =
        find(level, pos) != null || partOwner(level, pos) != null

    fun insideBuilding(level: Level, pos: BlockPos): Boolean {
        val cores = byLevel[level] ?: return false
        for (core in cores.values) {
            if (core.isRemoved || core.buildingId.isEmpty()) continue
            if (core.encloses(pos)) return true
        }
        return false
    }

    fun hasLiveWorkshop(level: ServerLevel, team: String): Boolean =
        hasLiveBuilding(level, team, Buildings.WORKSHOP.id)

    fun hasLiveBuilding(level: ServerLevel, team: String, id: String): Boolean {
        if (team.isEmpty()) return false
        return byLevel[level]?.values?.any { core ->
            !core.isRemoved &&
                core.buildingId == id &&
                core.team == team &&
                core.health > 0
        } == true
    }
}
