package shina.wallwarRebirth.targeting

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3

/** Nearest visible enemy summon in range, otherwise the nearest visible enemy player. No buildings. */
object TowerTargeting {
    fun select(
        world: TargetWorld,
        level: ServerLevel,
        origin: Vec3,
        team: String,
        range: Double,
        tie: Double,
        visible: (LivingEntity) -> Boolean,
    ): LivingEntity? {
        fun pick(candidates: List<ActorTarget>): LivingEntity? {
            var best: LivingEntity? = null
            var bestBucket = Long.MAX_VALUE
            for ((entity, other) in candidates) {
                if (!Targeting.hostile(team, other) || !Targeting.canSeek(entity)) continue
                val distance = Targeting.distanceToBox(origin, entity.boundingBox)
                if (distance > range + tie) continue
                // Only raycast candidates that could beat the best visible target.
                val bucket = (distance / tie).toLong()
                val kept = best
                if (bucket > bestBucket) continue
                if (kept != null && bucket == bestBucket && (entity.health > kept.health ||
                        (entity.health == kept.health && entity.id >= kept.id))) continue
                if (!visible(entity)) continue
                best = entity
                bestBucket = bucket
            }
            return best
        }
        return pick(world.nearbyDefenseTargets(level, origin, range + tie)) ?: pick(world.players(level))
    }
}
