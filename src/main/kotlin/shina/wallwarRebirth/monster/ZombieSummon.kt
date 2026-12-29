package shina.wallwarRebirth.monster

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.contract.WallwarTeams

abstract class ZombieSummon(type: EntityType<out Zombie>, level: Level) : Zombie(type, level), SummonedUnit {
    final override fun killedEntity(level: ServerLevel, entity: LivingEntity, source: DamageSource): Boolean {
        if (entity !is SummonedVillager) return super.killedEntity(level, entity, source)
        // Replace vanilla difficulty-based conversion, leaving normal villager death drops intact.
        if (summonedTeam.isNotEmpty() && entity.summonedTeam.isNotEmpty() &&
            WallwarTeams.hostile(summonedTeam, entity.summonedTeam) &&
            AgricultureWork.active(level, entity.blockPosition())
        ) {
            Summoning.place(level, Monsters.ZOMBIE, summonedTeam, entity.x, entity.y, entity.z, entity.yRot) {
                (it as SummonedZombie).applyEdgarVariant(fill = true)
            }
        }
        return true
    }
}
