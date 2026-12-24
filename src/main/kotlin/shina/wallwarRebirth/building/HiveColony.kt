package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.ModMonsters
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.ActorTarget
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.tutorial.TutorialRaiderEntity

/** Indoor bees cost no entity ticks. Each slot holds the remaining rest time.
 * Outdoors the entity owns that slot until landing or death. */
internal class HiveColony(rest: List<Int> = listOf(0)) {
    private val indoor = rest.mapTo(mutableListOf()) { it.coerceIn(0, MatchRules.HIVE_RECOVERY_TICKS) }
    private val flying = mutableListOf<HiveBee>()
    private var retryLaunch = false
    private var stalledActor = -1
    private var stalledCore: BlockPos? = null
    private var retryAt = 0
    private var route: Path? = null
    private var routeStart: BlockPos? = null
    private var routeExpires = 0
    private var lastContact = 0

    var intruder: LivingEntity? = null
        private set
    var structure: SiteCoreBlockEntity? = null
        private set

    fun status(site: SiteCoreBlockEntity): String {
        val rank = site.buildingLevel - 1
        val resting = indoor.count { it > 0 }
        val next = if (indoor.size + flying.size < MatchRules.HIVE_CAPACITY[rank])
            "  孵化 ${(MatchRules.HIVE_BROOD_SECONDS[rank] - site.actionAge / MatchRules.TICKS_PER_SECOND).coerceAtLeast(0)} 秒" else ""
        return "待命 ${indoor.size - resting}  出巢 ${flying.size}  休养 $resting$next"
    }

    // Flight entities are transient. A save includes every living bee exactly once.
    fun snapshot() = (indoor + flying.filter { it.isAlive }.map { it.restTicks() }).toIntArray()

    fun recall() {
        for (bee in flying) {
            if (bee.isAlive) indoor.add(bee.restTicks())
            bee.discard()
        }
        route = null
        retryLaunch = false
        flying.clear()
        intruder = null
        structure = null
    }

    // Only reuse a complete path from the same doorway to the same block. Each
    // navigator gets its own cursor. The route expires after one deployment wave.
    fun navigate(bee: HiveBee, level: ServerLevel, site: SiteCoreBlockEntity, goal: BlockPos): Boolean {
        val start = bee.blockPosition()
        val cached = route
        if (cached != null && site.age < routeExpires && start == routeStart && cached.target == goal) {
            bee.navigation.moveTo(cached.copy(), 1.1)
            return true
        }
        if (!HiveBudget.forLevel(level).search()) return false
        val path = bee.navigation.createPath(goal, 1) ?: return true
        if (path.canReach() && start.distSqr(site.blockPos) <= 5.0) {
            route = path.copy()
            routeStart = start
            routeExpires = site.age + 40
        }
        bee.navigation.moveTo(path, 1.1)
        return true
    }

    fun contact(site: SiteCoreBlockEntity) {
        lastContact = site.age
        if (intruder?.id == stalledActor || (stalledCore != null && structure?.blockPos == stalledCore)) {
            retryAt = 0
        }
    }

    // One stranded bee must not divert a swarm that is already landing hits.
    fun stalled(site: SiteCoreBlockEntity) {
        if (site.age - lastContact < 60) return
        stalledActor = intruder?.id ?: -1
        stalledCore = structure?.blockPos
        retryAt = site.age + 80
    }

    fun land(bee: HiveBee, site: SiteCoreBlockEntity) {
        if (flying.remove(bee)) {
            indoor.add(bee.restTicks())
            site.setChanged()
        }
        bee.discard()
    }

    // The common building clock persists elapsed ticks, including across upgrades.
    fun advance(rank: Int, elapsed: Int): Int {
        for (i in indoor.indices) if (indoor[i] > 0) indoor[i]--
        if (indoor.size + flying.size >= MatchRules.HIVE_CAPACITY[rank]) return 0
        if (elapsed + 1 < MatchRules.HIVE_BROOD_SECONDS[rank] * MatchRules.TICKS_PER_SECOND) return elapsed + 1
        indoor.add(0)
        return 0
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.team.isEmpty() || site.health <= 0) return
        if (flying.removeAll { !it.isAlive }) site.setChanged()
        site.actionAge = advance(site.buildingLevel - 1, site.actionAge)
        // Stagger scans across hives. All defenders share one order.
        if (flying.isEmpty() && 0 !in indoor) return
        // Regular rows spaced 10 blocks apart used to all scan and spawn in the same tick.
        val scan = (site.age + Mth.murmurHash3Mixer(site.blockPos.hashCode())) % 10 == 0
        if (!scan && !retryLaunch) return
        retryLaunch = false
        if (scan) select(site, level)
        val index = indoor.indexOf(0)
        if (index < 0) return
        val actor = intruder
        val building = structure
        val aim = when {
            actor != null && enemy(site, actor) -> actor.position()
            building != null && !building.isRemoved && building.health > 0 && building.team.isNotEmpty() &&
                Targeting.hostile(site.team, building.team) && building.canBeTargetedBySummons(level.gameTime) ->
                Vec3.atCenterOf(building.blockPos)
            else -> return
        }
        val radius = BuildingCombat.attackRange(site)
        if (aim.distanceToSqr(Vec3.atCenterOf(site.blockPos)) > radius * radius) return
        val budget = HiveBudget.forLevel(level)
        if (!budget.canLaunch) {
            retryLaunch = true
            return
        }
        val type = ModMonsters.HIVE_BEE
        var nearest = Double.POSITIVE_INFINITY
        var exit: Vec3? = null
        for (dir in Direction.Plane.HORIZONTAL) {
            val door = site.blockPos.relative(dir, 2)
            val pos = Vec3.atBottomCenterOf(door)
            val distance = pos.distanceToSqr(aim)
            if (distance >= nearest || !level.worldBorder.isWithinBounds(door) ||
                !level.getBlockState(door).fluidState.isEmpty ||
                !level.noCollision(type.dimensions.makeBoundingBox(pos))) continue
            nearest = distance
            exit = pos
        }
        if (exit == null) return
        if (!budget.launch()) return
        val bee = HiveBee(type, level)
        bee.bind(site)
        bee.setPos(exit)
        if (level.addFreshEntity(bee)) {
            flying.add(bee)
            indoor.removeAt(index)
            site.setChanged()
        }
    }

    private fun select(site: SiteCoreBlockEntity, level: ServerLevel) {
        val targets = TargetWorlds.world
        val origin = Vec3.atCenterOf(site.blockPos)
        val range = BuildingCombat.attackRange(site)
        var nearest = range * range
        intruder = null
        structure = null
        fun consider(group: List<ActorTarget>) {
            for ((actor, team) in group) {
                if (actor.id == stalledActor && site.age < retryAt) continue
                val distance = origin.distanceToSqr(actor.position())
                if (distance > nearest || team.isEmpty() || !Targeting.hostile(site.team, team) ||
                    !Targeting.canSeek(actor)) continue
                nearest = distance
                intruder = actor
            }
        }
        consider(targets.players(level))
        consider(targets.summons(level))
        if (intruder != null) return
        for (core in targets.cores(level)) {
            if (core.pos == stalledCore && site.age < retryAt) continue
            val distance = core.pos.distSqr(site.blockPos)
            if (distance > nearest || core.health <= 0 || !core.summonTargetable ||
                core.team.isEmpty() || !Targeting.hostile(site.team, core.team)) continue
            val building = SiteCores.find(level, core.pos) ?: continue
            nearest = distance
            structure = building
        }
    }

    fun enemy(site: SiteCoreBlockEntity, actor: LivingEntity): Boolean {
        val team = when (actor) {
            is Player -> actor.team?.name
            is SummonedUnit -> actor.summonedTeam
            is TutorialRaiderEntity -> actor.raiderTeam
            else -> null
        }
        return !team.isNullOrEmpty() && actor.level() === site.level &&
            Targeting.hostile(site.team, team) && Targeting.canSeek(actor)
    }
}
