package shina.wallwarRebirth.bootstrap

import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.targeting.SummonGrid
import java.util.IdentityHashMap
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.AABB
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.targeting.ActorTarget
import shina.wallwarRebirth.targeting.CoreTarget
import shina.wallwarRebirth.targeting.TargetWorld
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.tutorial.TutorialRaiderEntity

object LiveTargetWorld : TargetWorld {
    private class Snapshot(val time: Long) {
        var players: List<ActorTarget>? = null
        var summons: List<ActorTarget>? = null
        var grid: SummonGrid? = null
        var bees: List<ActorTarget>? = null
        var beeGrid: SummonGrid? = null
        var cores: List<CoreTarget>? = null
    }

    private val snapshots = IdentityHashMap<ServerLevel, Snapshot>()
    private val bees = IdentityHashMap<ServerLevel, MutableSet<HiveBee>>()
    private val raiders = IdentityHashMap<ServerLevel, MutableSet<TutorialRaiderEntity>>()

    internal fun init() {
        ServerEntityEvents.ENTITY_LOAD.register { entity, level ->
            if (entity is HiveBee) bees.getOrPut(level) { linkedSetOf() }.add(entity)
            if (entity is TutorialRaiderEntity) raiders.getOrPut(level) { linkedSetOf() }.add(entity)
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, level ->
            if (entity is HiveBee) bees[level]?.remove(entity)
            if (entity is TutorialRaiderEntity) raiders[level]?.remove(entity)
        }
    }

    internal fun clear(level: ServerLevel) {
        snapshots.remove(level)
        bees.remove(level)
        raiders.remove(level)
    }

    private fun snapshot(level: ServerLevel): Snapshot {
        val current = snapshots[level]
        if (current != null && current.time == level.gameTime) return current
        return Snapshot(level.gameTime).also { snapshots[level] = it }
    }

    override fun players(level: ServerLevel): List<ActorTarget> {
        val cache = snapshot(level)
        return cache.players ?: buildList {
            for (player in level.players()) {
                if (Targeting.canTargetPlayer(player)) add(ActorTarget(player, player.team?.name.orEmpty()))
            }
            for (raider in raiders[level].orEmpty()) {
                if (raider.isAlive && !raider.isRemoved) add(ActorTarget(raider, raider.raiderTeam))
            }
        }.also { cache.players = it }
    }

    override fun summons(level: ServerLevel): List<ActorTarget> {
        val cache = snapshot(level)
        return cache.summons ?: SummonedUnits.inLevel(level).map { unit ->
            ActorTarget(unit.living(), unit.summonedTeam)
        }.toList().also { cache.summons = it }
    }

    override fun nearbySummons(level: ServerLevel, origin: Vec3, radius: Double): List<ActorTarget> {
        val all = summons(level)
        if (all.size < 64 || radius > 64.0) return all
        val cache = snapshot(level)
        val grid = cache.grid ?: SummonGrid(all).also { cache.grid = it }
        return grid.nearby(origin, radius)
    }

    override fun nearbyDefenseTargets(level: ServerLevel, origin: Vec3, radius: Double): List<ActorTarget> {
        val units = nearbySummons(level, origin, radius)
        val airborne = bees[level]
        if (airborne.isNullOrEmpty()) return units
        val cache = snapshot(level)
        val all = cache.bees ?: airborne.map { ActorTarget(it, it.defenderTeam) }.also { cache.bees = it }
        val nearby = if (all.size < 64 || radius > 64.0) all else {
            val grid = cache.beeGrid ?: SummonGrid(all).also { cache.beeGrid = it }
            grid.nearby(origin, radius)
        }
        return when {
            nearby.isEmpty() -> units
            units.isEmpty() -> nearby
            else -> units + nearby
        }
    }

    override fun cores(level: ServerLevel): List<CoreTarget> {
        val cache = snapshot(level)
        return cache.cores ?: SiteCores.inLevel(level).map { core ->
            val definition = Buildings.byId(core.buildingId)
            CoreTarget(
                entityId = core.blockPos.hashCode(),
                pos = core.blockPos,
                team = core.team,
                health = core.health,
                buildingId = core.buildingId,
                defensive = definition?.defensive == true,
                base = core.buildingId == Buildings.BASE.id,
                box = box(level, core.blockPos),
                summonTargetable = core.canBeTargetedBySummons(cache.time),
            )
        }.also { cache.cores = it }
    }

    private fun box(level: ServerLevel, pos: BlockPos): AABB {
        val shape = level.getBlockState(pos).getCollisionShape(level, pos)
        if (shape.isEmpty) return AABB(pos)
        return shape.bounds().move(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())
    }
}

