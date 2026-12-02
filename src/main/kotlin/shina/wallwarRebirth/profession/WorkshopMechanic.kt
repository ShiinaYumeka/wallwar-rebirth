package shina.wallwarRebirth.profession

import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingDefinition
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting

internal object WorkshopMechanic {
    fun canAim(player: ServerPlayer, team: String): Boolean =
        Match.isFight() && Match.isGamePlayer(player) && !player.isSpectator && !player.isCreative && player.isAlive &&
            team.isNotEmpty() && team == player.team?.name && Classes.hasProfession(player, Classes.MECHANIC)

    fun owns(level: ServerLevel, team: String, definition: BuildingDefinition): Boolean =
        SiteCores.inLevel(level).any { it.team == team && it.buildingId == definition.id && it.health > 0 }

    fun markEnemies(level: ServerLevel, team: String, center: Vec3) {
        val radius = MatchRules.MECHANIC_MARK_RADIUS
        val box = AABB.ofSize(center, radius * 2, radius * 2, radius * 2)
        for (enemy in level.getEntitiesOfClass(LivingEntity::class.java, box)) {
            if (!enemy.isAlive || Targeting.distanceToBox(center, enemy.boundingBox) > radius) continue
            val otherTeam = when (enemy) {
                is ServerPlayer -> enemy.team?.name.orEmpty().takeIf { Targeting.canTargetPlayer(enemy) }
                is SummonedUnit -> enemy.summonedTeam
                else -> null
            } ?: continue
            if (Targeting.hostile(team, otherTeam)) {
                enemy.addEffect(MobEffectInstance(MobEffects.GLOWING, MatchRules.MECHANIC_GLOW_SECONDS * MatchRules.TICKS_PER_SECOND, 0))
            }
        }
    }

    fun tick(server: MinecraftServer) {
        if (!Match.isFight() || server.tickCount % 10 != 0) return
        for (player in server.playerList.players) {
            val team = player.team?.name.orEmpty()
            if (!canAim(player, team)) continue
            val level = player.level()
            if (!owns(level, team, Buildings.CRYSTAL_FURNACE)) continue
            val radius = MatchRules.MECHANIC_SPEED_RADIUS
            if (SiteCores.inLevel(level).any {
                    it.buildingId == Buildings.QUAKE.id && it.health > 0 &&
                        player.distanceToSqr(Vec3.atCenterOf(it.blockPos)) <= radius * radius
                }) {
                player.addEffect(MobEffectInstance(MobEffects.SPEED, 15, 0, false, false, true))
            }
        }
    }
}
