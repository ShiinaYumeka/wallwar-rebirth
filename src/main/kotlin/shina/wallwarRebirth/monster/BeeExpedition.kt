package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.rules.MatchRules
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
        nextScan = now + 10
        val world = TargetWorlds.world
        actor = null
        building = null
        var nearest = Double.POSITIVE_INFINITY
        for ((entity, other) in world.summons(level)) {
            if (now < retryAt && entity.id == blockedActor) continue
            val distance = bee.distanceToSqr(entity)
            if (distance >= nearest || other.isEmpty() || !Targeting.hostile(team, other) || !Targeting.canSeek(entity)) continue
            actor = entity
            nearest = distance
        }
        if (nearest <= MatchRules.CHASE_RADIUS_MAX * MatchRules.CHASE_RADIUS_MAX) return
        // If the enemy has lost all structures, pursue even distant summons.
        nearest = Double.POSITIVE_INFINITY
        val origin = bee.position()
        for (core in world.cores(level)) {
            if (now < retryAt && core.pos == blockedCore) continue
            val distance = core.pos.distToCenterSqr(origin)
            if (distance >= nearest || core.health <= 0 || !core.summonTargetable || core.team.isEmpty() ||
                !Targeting.hostile(team, core.team) || Buildings.neutral(core.buildingId)) continue
            val site = SiteCores.find(level, core.pos) ?: continue
            nearest = distance
            building = site
            actor = null
        }
    }
}
