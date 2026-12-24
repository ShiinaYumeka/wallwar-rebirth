package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.Level
import net.minecraft.world.level.pathfinder.PathType
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.world.ArenaRuntime
import java.util.UUID

object SummonedUnits {
    private val units = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<SummonedUnit, Boolean>())

    fun add(unit: SummonedUnit) {
        if (!units.add(unit) || unit !is Mob || unit is SummonedVex) return
        if (ArenaRuntime.ocean(unit.level())) unit.setPathfindingMalus(PathType.WATER, -1f)
    }

    internal fun prepareMovement(unit: SummonedUnit) {
        add(unit)
        if (unit !is Mob || unit is SummonedVex || !unit.isInWater || !ArenaRuntime.ocean(unit.level())) return
        unit.deltaMovement = unit.deltaMovement.multiply(0.35, 1.0, 0.35)
    }

    fun remove(unit: SummonedUnit) {
        units.remove(unit)
    }

    fun activeVexCount(level: Level, summonerId: UUID): Int =
        units.count {
            it is SummonedVex && it.summonerId == summonerId && it.level() === level && !it.isRemoved && it.isAlive
        }

    fun registerVex(vex: SummonedVex) {
        if (vex in units) return
        val summoner = vex.summonerId
        if (summoner != null && activeVexCount(vex.level(), summoner) >= MatchRules.EVOKER_VEX_LIMIT) {
            vex.discard()
        } else {
            add(vex)
        }
    }

    // Read-only scans on the server thread. Keep all() for actions that may
    // mutate the registry (discarding units, commands, callbacks).
    internal fun inLevel(level: ServerLevel): Sequence<SummonedUnit> = units.asSequence().filter {
        val living = it.living()
        living.level() === level && !living.isRemoved && living.isAlive
    }

    internal fun villagers(level: ServerLevel) = inLevel(level).filterIsInstance<SummonedVillager>()

    internal fun clear(level: ServerLevel) {
        units.removeIf { it.living().level() === level }
    }

    fun all(): List<SummonedUnit> {
        units.removeIf { unit ->
            val entity = unit as Entity
            entity.isRemoved || !entity.isAlive
        }
        return ArrayList(units)
    }

    fun rebindBuilding(level: ServerLevel, from: BlockPos, site: SiteCoreBlockEntity) {
        for (unit in all()) {
            if (unit.living().level() !== level) continue
            unit.mind.rebindBuilding(from, site)
        }
    }

    fun reassertHome(site: shina.wallwarRebirth.building.SiteCoreBlockEntity) {
        val world = site.level as? ServerLevel ?: return
        for (unit in all()) {
            if (unit.living().level() !== world) continue
            unit.mind.reassertIfHome(site.blockPos)
        }
    }

    fun recallHold(site: shina.wallwarRebirth.building.SiteCoreBlockEntity) {
        val world = site.level as? ServerLevel ?: return
        for (unit in all()) {
            if (unit.living().level() !== world) continue
            unit.mind.recallHold(site)
        }
    }

    fun commandNearby(player: ServerPlayer, follow: Boolean): Int {
        val team = Match.member(player.uuid)?.team ?: return 0
        if (team.isEmpty()) return 0
        val origin = player.position()
        var count = 0
        for (unit in all()) {
            val living = unit.living()
            if (living.level() !== player.level()) continue
            if (unit.summonedTeam != team) continue
            if (origin.distanceTo(living.position()) > MatchRules.COMMAND_RANGE) continue
            unit.mind.applyCommand(player, follow)
            count++
        }
        return count
    }

    fun hasNearbyHostile(player: ServerPlayer, range: Double): Boolean {
        val team = Match.member(player.uuid)?.team ?: return false
        if (team.isEmpty()) return false
        val origin = player.position()
        for (unit in all()) {
            val living = unit.living()
            if (living.level() !== player.level()) continue
            if (!Targeting.hostile(team, unit.summonedTeam)) continue
            if (origin.distanceTo(living.position()) > range) continue
            return true
        }
        return false
    }

    fun commandFacing(player: ServerPlayer, follow: Boolean): Int {
        val team = Match.member(player.uuid)?.team ?: return 0
        if (team.isEmpty()) return 0
        val unit = facing(player, team) ?: return 0
        unit.mind.applyCommand(player, follow)
        return 1
    }

    private fun facing(player: ServerPlayer, team: String): SummonedUnit? {
        val eye = player.eyePosition
        val end = eye.add(player.lookAngle.scale(MatchRules.COMMAND_RANGE))
        var best: SummonedUnit? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (unit in all()) {
            val living = unit.living()
            if (!living.isAlive || living.level() !== player.level() || unit.summonedTeam != team) continue
            val hit = living.boundingBox.inflate(0.3).clip(eye, end)
            if (hit.isEmpty) continue
            val dist = eye.distanceToSqr(hit.get())
            if (dist < bestDist) {
                bestDist = dist
                best = unit
            }
        }
        return best
    }
}
