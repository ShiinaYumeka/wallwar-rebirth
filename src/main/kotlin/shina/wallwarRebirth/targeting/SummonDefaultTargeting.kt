package shina.wallwarRebirth.targeting

import net.minecraft.core.BlockPos
import shina.wallwarRebirth.building.Buildings
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3

/**
 * Current chase radius core, then a summon in that radius, then a player, then the nearest core on the map.
 * Feet-to-feet for creatures, feet-to-core-center for buildings. Ties keep the previous ordering.
 */
object SummonDefaultTargeting {
    fun chooseCore(
        world: TargetWorld,
        level: ServerLevel,
        origin: Vec3,
        team: String,
        radius: Double?,
        skipDefensive: Boolean,
        ignore: Collection<BlockPos> = emptyList(),
        preferCombatDefense: Boolean = false,
        accept: (CoreTarget) -> Boolean = { true },
    ): CoreTarget? {
        val choices = world.cores(level).filterTo(ArrayList()) { core ->
            core.health > 0 &&
                core.summonTargetable &&
                core.buildingId.isNotEmpty() &&
                core.pos !in ignore &&
                !Buildings.neutral(core.buildingId) &&
                !(skipDefensive && core.buildingId == Buildings.WALL.id) &&
                Targeting.hostile(team, core.team) &&
                (radius == null || core.pos.distToCenterSqr(origin) <= radius * radius)
        }
        val order = compareBy<CoreTarget> { if (preferCombatDefense && Buildings.isCombatDefense(it.buildingId)) 0 else 1 }
            .thenBy { (kotlin.math.sqrt(it.pos.distToCenterSqr(origin)) * 1000.0).toLong() }
            .thenBy { it.health }
            .thenBy { if (it.base) 0 else 1 }
            .thenBy { it.pos.x }
            .thenBy { it.pos.z }
            .thenBy { it.pos.y }
        val first = choices.minWithOrNull(order) ?: return null
        if (accept(first)) return first
        // Disconnected islands can reject every enemy core. Rank the remaining
        // candidates once instead of rebuilding a full scan on each rejection.
        choices.sortWith(order)
        return choices.firstOrNull { it !== first && accept(it) }
    }

    fun nearestSummon(
        world: TargetWorld,
        level: ServerLevel,
        origin: Vec3,
        team: String,
        radius: Double,
        self: LivingEntity,
        redirect: (LivingEntity) -> LivingEntity = { it },
        allow: (LivingEntity) -> Boolean = { true },
    ): LivingEntity? {
        val rangeSq = radius * radius
        var bestDistance = rangeSq
        var bestId = Int.MAX_VALUE
        var best: LivingEntity? = null
        for ((candidate, candidateTeam) in world.nearbySummons(level, origin, radius)) {
            if (candidate === self || !Targeting.hostile(team, candidateTeam) || !Targeting.canSeek(candidate)) continue
            val distance = origin.distanceToSqr(candidate.position())
            if (distance > bestDistance || (distance == bestDistance && candidate.id >= bestId)) continue
            val target = redirect(candidate)
            if (target !== candidate &&
                (target === self || !Targeting.canSeek(target) || origin.distanceToSqr(target.position()) > rangeSq)
            ) continue
            if (!allow(target)) continue
            bestDistance = distance
            bestId = candidate.id
            best = target
        }
        return best
    }

    fun nearestPlayer(
        world: TargetWorld,
        level: ServerLevel,
        origin: Vec3,
        team: String,
        radius: Double,
        allow: (LivingEntity) -> Boolean = { true },
    ): LivingEntity? {
        val found = world.players(level).filter { actor ->
            Targeting.canSeek(actor.entity) &&
                Targeting.hostile(team, actor.team) &&
                origin.distanceTo(actor.entity.position()) <= radius &&
                allow(actor.entity)
        }
        return found.minWithOrNull(
            compareBy<ActorTarget> { origin.distanceTo(it.entity.position()) }.thenBy { it.entity.id },
        )?.entity
    }
}
