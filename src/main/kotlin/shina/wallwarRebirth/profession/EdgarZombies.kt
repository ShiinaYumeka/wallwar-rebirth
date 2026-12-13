package shina.wallwarRebirth.profession

import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.monster.ModMonsters
import shina.wallwarRebirth.monster.SummonedZombie
import shina.wallwarRebirth.monster.Summoning
import shina.wallwarRebirth.rules.MatchRules

internal object EdgarZombies {
    fun summon(player: ServerPlayer, now: Long): Classes.Cast {
        val level = player.level()
        val member = Match.member(player.uuid)
        if (member == null || member.team.isEmpty() || !Match.isArena(level) || !player.isAlive || player.isSpectator) {
            return Classes.Cast("只能在战斗中召唤僵尸援军", null)
        }
        if (member.edgarZombies.size >= MatchRules.EDGAR_ZOMBIE_LIMIT) {
            return Classes.Cast("僵尸援军已达到${MatchRules.EDGAR_ZOMBIE_LIMIT}只上限", null)
        }
        val box = ModMonsters.ZOMBIE.dimensions.makeBoundingBox(player.x, player.y, player.z)
        if (level.getBlockCollisions(player, box).iterator().hasNext()) {
            return Classes.Cast("这里没有足够空间召唤僵尸", null)
        }
        val zombie = Summoning.place(
            level, Monsters.ZOMBIE, member.team, player.x, player.y, player.z, player.yRot,
        ) { spawned ->
            if (spawned is SummonedZombie) {
                spawned.applyEdgarVariant(fill = true)
                spawned.skillOwner = player.uuid
            }
        } as? SummonedZombie ?: return Classes.Cast("未能召唤僵尸", null)
        zombie.mind.applyCommand(player, follow = true)
        member.edgarZombies.add(zombie.uuid)
        return Classes.Cast(null, now + MatchRules.EDGAR_SKILL_COOLDOWN_TICKS)
    }

    fun forget(zombie: SummonedZombie) {
        val owner = zombie.skillOwner ?: return
        val level = zombie.level() as? ServerLevel ?: return
        if (Match.member(owner)?.edgarZombies?.remove(zombie.uuid) == true) {
            MatchPersistence.save(level.server)
        }
    }
}
