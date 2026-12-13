package shina.wallwarRebirth.building

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import java.util.UUID

object Relay {
    private const val ALREADY_HERE_RANGE = 5.0

    fun teamBase(level: ServerLevel, team: String): SiteCoreBlockEntity? {
        if (team.isEmpty()) return null
        return SiteCores.all().firstOrNull {
            it.level === level &&
                !it.isRemoved &&
                it.health > 0 &&
                it.buildingId == Buildings.BASE.id &&
                it.team == team
        }
    }

    fun summon(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        requester: UUID? = null,
        all: Boolean = false,
    ): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段召集"
        if (site.level !== level || site.isRemoved || site.health <= 0 || site.buildingId != Buildings.RELAY.id) {
            return false to "目标传输装置已失效"
        }
        val origin = Vec3.atCenterOf(site.blockPos)
        val miners = SummonedUnits.all().filter { unit ->
            val mob = unit.living()
            mob.isAlive &&
                mob.level() === level &&
                unit.summonedTeam.isNotEmpty() &&
                unit.summonedTeam == site.team &&
                Monsters.byId(unit.kindId)?.miner == true &&
                !unit.mind.called()
        }
        if (miners.isEmpty()) return false to "没有可召集的空闲矿工僵尸"
        if (all) {
            var farthest = 0.0
            for (unit in miners) {
                farthest = maxOf(farthest, origin.distanceTo(unit.living().position()))
                unit.mind.assignMinerAnchor(site.blockPos, requester)
            }
            return true to "已召集 ${miners.size} 只矿工僵尸前往此传输装置（最远约 ${farthest.toInt()} 格）"
        }
        val pool = miners.filter { origin.distanceTo(it.living().position()) > ALREADY_HERE_RANGE }.ifEmpty { miners }
        val chosen = pool.minWithOrNull(
            compareBy<SummonedUnit> { bucket(origin.distanceTo(it.living().position())) }
                .thenBy { it.living().health }
                .thenBy { it.living().id },
        ) ?: return false to "没有可召集的空闲矿工僵尸"
        chosen.mind.assignMinerAnchor(site.blockPos, requester)
        val dist = origin.distanceTo(chosen.living().position()).toInt()
        return true to "已召集 1 只矿工僵尸前往此传输装置（距此约 $dist 格）"
    }

    fun assignMiner(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        miner: shina.wallwarRebirth.monster.SummonedMiner,
        requester: UUID? = null,
    ): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段指派"
        if (!miner.isAlive || miner.level() !== level) return false to "该矿工当前不可用"
        if (site.level !== level || site.isRemoved || site.health <= 0 || site.team != miner.summonedTeam ||
            (site.buildingId != Buildings.BASE.id && site.buildingId != Buildings.RELAY.id)
        ) {
            return false to "目标建筑已失效"
        }
        val label = if (site.buildingId == Buildings.BASE.id) "己方基地" else "传输装置"
        miner.mind.assignMinerAnchor(site.blockPos, requester)
        val dist = miner.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return true to "已指派该矿工前往$label（距此约 $dist 格）附近采矿"
    }

    fun bucket(distance: Double): Long = (distance / MatchRules.CANNON_TIE_DISTANCE).toLong()
}
