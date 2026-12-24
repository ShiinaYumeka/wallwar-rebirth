package shina.wallwarRebirth.profession

import net.minecraft.core.UUIDUtil
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import java.util.UUID

internal object Observer {
    private val unloaded = HashMap<UUID, String>()

    fun canAim(player: ServerPlayer, team: String): Boolean =
        Match.isFight() && Match.isGamePlayer(player) && !player.isSpectator && !player.isCreative && player.isAlive &&
            team.isNotEmpty() && team == player.team?.name && Classes.hasProfession(player, Classes.MECHANIC)

    fun summonCounts(level: ServerLevel, team: String): Pair<Int, Int> {
        if (team.isEmpty()) return 0 to 0
        val roster = roster(level)
        var allies = 0
        var enemies = 0
        for (summonTeam in roster.values) {
            if (summonTeam == team) allies++
            else if (Targeting.hostile(team, summonTeam)) enemies++
        }
        return allies to enemies
    }

    fun onLoad(unit: SummonedUnit) {
        if (unit.living().level().dimension() == MatchRules.DIMENSION) unloaded.remove(unit.living().uuid)
    }

    fun onUnload(unit: SummonedUnit) {
        val entity = unit.living()
        if (entity.level().dimension() != MatchRules.DIMENSION) return
        val team = unit.summonedTeam
        if (Match.isFight() && entity.health > 0f && entity.removalReason?.shouldSave() != false && isMatchTeam(team)) {
            unloaded[entity.uuid] = team
        } else {
            unloaded.remove(entity.uuid)
        }
    }

    fun clear() = unloaded.clear()

    fun write(tag: CompoundTag, level: ServerLevel) {
        val list = ListTag()
        for ((id, team) in roster(level)) {
            list.add(CompoundTag().apply {
                store("Id", UUIDUtil.CODEC, id)
                putString("Team", team)
            })
        }
        tag.put("ObserverSummons", list)
    }

    fun restore(tag: CompoundTag) {
        clear()
        val list = tag.getListOrEmpty("ObserverSummons")
        for (index in list.indices) {
            val entry = list.getCompoundOrEmpty(index)
            val team = entry.getStringOr("Team", "")
            if (isMatchTeam(team)) entry.read("Id", UUIDUtil.CODEC).ifPresent { unloaded[it] = team }
        }
    }

    private fun roster(level: ServerLevel): Map<UUID, String> {
        val roster = HashMap(unloaded)
        for (unit in SummonedUnits.all()) {
            val entity = unit.living()
            if (entity.level() === level && isMatchTeam(unit.summonedTeam)) roster[entity.uuid] = unit.summonedTeam
        }
        return roster
    }

    private fun isMatchTeam(team: String): Boolean = team == WallwarTeams.RED || team == WallwarTeams.BLUE
}
