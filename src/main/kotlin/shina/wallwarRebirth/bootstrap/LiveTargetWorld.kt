package shina.wallwarRebirth.bootstrap

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.AABB
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.targeting.ActorTarget
import shina.wallwarRebirth.targeting.CoreTarget
import shina.wallwarRebirth.targeting.TargetWorld
import shina.wallwarRebirth.targeting.Targeting

object LiveTargetWorld : TargetWorld {
    private var stamp = Long.MIN_VALUE
    private var stamped: ServerLevel? = null
    private var playerCache: List<ActorTarget> = emptyList()
    private var summonCache: List<ActorTarget> = emptyList()
    private var coreCache: List<CoreTarget> = emptyList()

    override fun players(level: ServerLevel): List<ActorTarget> {
        snapshot(level)
        return playerCache
    }

    override fun summons(level: ServerLevel): List<ActorTarget> {
        snapshot(level)
        return summonCache
    }

    override fun cores(level: ServerLevel): List<CoreTarget> {
        snapshot(level)
        return coreCache
    }

    private fun snapshot(level: ServerLevel) {
        val time = level.gameTime
        if (stamp == time && stamped === level) return
        stamp = time
        stamped = level
        val livePlayers = level.players().mapNotNull { player ->
            if (!Targeting.canTargetPlayer(player)) return@mapNotNull null
            ActorTarget(player, player.team?.name ?: "")
        }
        val raiders = if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(level)) {
            level.allEntities.mapNotNull { entity ->
                val raider = entity as? shina.wallwarRebirth.tutorial.TutorialRaiderEntity ?: return@mapNotNull null
                if (!raider.isAlive || raider.isRemoved) return@mapNotNull null
                ActorTarget(raider, raider.raiderTeam)
            }
        } else {
            emptyList()
        }
        playerCache = if (raiders.isEmpty()) livePlayers else livePlayers + raiders
        summonCache = SummonedUnits.all().mapNotNull { unit ->
            val living = unit.living()
            if (living.level() !== level) return@mapNotNull null
            ActorTarget(living, unit.summonedTeam)
        }
        coreCache = SiteCores.inLevel(level).map { core ->
            val definition = Buildings.byId(core.buildingId)
            CoreTarget(
                entityId = core.blockPos.hashCode(),
                pos = core.blockPos,
                team = core.team,
                health = core.health,
                buildingId = core.buildingId,
                defensive = definition?.defensive == true,
                base = core.buildingId == Buildings.BASE.id,
                box = box(level, core.blockPos),
                summonTargetable = core.canBeTargetedBySummons(time),
            )
        }
    }

    private fun box(level: ServerLevel, pos: BlockPos): AABB {
        val shape = level.getBlockState(pos).getCollisionShape(level, pos)
        if (shape.isEmpty) return AABB(pos)
        return shape.bounds().move(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())
    }
}

