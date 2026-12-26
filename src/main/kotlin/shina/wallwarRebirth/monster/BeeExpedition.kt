package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.ActorTarget
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.targeting.Targeting

/** Flying expedition orders use local combat and global building targets.
 * Neither players nor the former hive are destinations. */
internal class BeeExpedition(val team: String) {
    var actor: LivingEntity? = null
        private set
    var building: SiteCoreBlockEntity? = null
        private set
    private var nextScan = 0
    private var blockedActor = -1
    private var blockedCore: BlockPos? = null
    private var retryAt = 0

    fun stalled(now: Int) {
        blockedActor = actor?.id ?: -1
        blockedCore = building?.blockPos
        retryAt = now + 80
        nextScan = now
    }

    fun update(bee: HiveBee, level: ServerLevel) {
        val now = bee.tickCount
        if (now < nextScan) return
        // Spread bees released in the same tick across subsequent scans.
        nextScan = now + 10 - Math.floorMod(now + bee.id, 10)
        val world = TargetWorlds.world
        actor = null
        building = null
        val origin = bee.position()
        val radius = MatchRules.CHASE_RADIUS_MAX
        fun pickSummon(candidates: List<ActorTarget>, limit: Double) {
            var nearest = limit
            for ((entity, other) in candidates) {
                if (now < retryAt && entity.id == blockedActor) continue
                if (other.isEmpty() || !Targeting.hostile(team, other)) continue
                val distance = bee.distanceToSqr(entity)
                if (distance > nearest || !Targeting.canSeek(entity)) continue
                if (distance == nearest && entity.id >= (actor?.id ?: Int.MAX_VALUE)) continue
                actor = entity
                nearest = distance
            }
        }
        val nearby = world.nearbySummons(level, origin, radius)
        pickSummon(nearby, radius * radius)
        if (actor != null) return
        var nearest = Double.POSITIVE_INFINITY
        for (core in world.cores(level)) {
            if (now < retryAt && core.pos == blockedCore) continue
            val distance = core.pos.distToCenterSqr(origin)
            if (distance >= nearest || core.health <= 0 || !core.summonTargetable || core.team.isEmpty() ||
                !Targeting.hostile(team, core.team) || Buildings.neutral(core.buildingId)) continue
            val site = SiteCores.find(level, core.pos) ?: continue
            nearest = distance
            building = site
        }
        // Only destinations without a building require a global summon scan.
        if (building == null) {
            pickSummon(world.summons(level), Double.POSITIVE_INFINITY)
            if (actor == null) nextScan += 10
        }
    }
}
