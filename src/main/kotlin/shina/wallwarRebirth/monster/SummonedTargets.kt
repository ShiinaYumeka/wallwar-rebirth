package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.SiteStructureBlockEntity
import shina.wallwarRebirth.building.supportCells
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.targeting.CoreTarget
import shina.wallwarRebirth.targeting.SpiderTargeting
import shina.wallwarRebirth.targeting.SummonDefaultTargeting
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.world.ArenaRuntime

internal class SummonedTargets(
    private val mob: Mob,
    private val unit: SummonedUnit,
    private val unreachableCores: Set<BlockPos>,
) {
    var ignoresWalls = false

    private val stats: MonsterDefinition get() = Monsters.byId(unit.kindId) ?: Monsters.ZOMBIE
    private val isGroundMob: Boolean get() = unit.kindId != SummonedVex.VEX_ID
    private val isMeleeGround: Boolean
        get() = isGroundMob && stats.bowRange == null && !stats.fangs && !stats.usesCrossbow && mob !is SummonedWitch

    private fun usesDefaultTargeting(): Boolean {
        val definition = stats
        return !ignoresWalls && !definition.ignoresDefensive && !definition.buildingsOnly && !definition.explodes &&
            !definition.fangs && !definition.miner && !definition.civilian && unit.kindId != SummonedVex.VEX_ID
    }

    fun chooseCore(level: ServerLevel, radius: Double?): SiteCoreBlockEntity? =
        scanCore(level, radius, unreachableCores, requireReachable = true)
            ?: if (radius == null) scanCore(level, null, unreachableCores, requireReachable = false) else null

    private fun scanCore(
        level: ServerLevel,
        radius: Double?,
        excluded: Set<BlockPos>,
        requireReachable: Boolean,
    ): SiteCoreBlockEntity? {
        val world = TargetWorlds.world
        val origin = mob.position()
        val team = unit.summonedTeam
        var selected: SiteCoreBlockEntity? = null
        var rejected: MutableSet<BlockPos>? = null
        fun accept(picked: CoreTarget): Boolean {
            if (rejected?.contains(picked.pos) == true) return false
            val core = SiteCores.find(level, picked.pos) ?: return false
            val target = redirectCore(level, core)
            if (target.blockPos in excluded || rejected?.contains(target.blockPos) == true) return false
            if (isHostileCore(target) && (!requireReachable || canRouteCore(level, target.blockPos, radius))) {
                selected = target
                return true
            }
            val failed = rejected ?: HashSet<BlockPos>().also { rejected = it }
            failed.add(core.blockPos)
            failed.add(target.blockPos)
            return false
        }
        if (ignoresWalls) {
            SpiderTargeting.chooseCore(world, level, origin, team, radius, ignore = excluded, accept = ::accept)
        } else {
            SummonDefaultTargeting.chooseCore(
                world, level, origin, team, radius,
                skipDefensive = false,
                ignore = excluded,
                preferCombatDefense = stats.fangs || unit.kindId == SummonedVex.VEX_ID,
                accept = ::accept,
            )
        }
        return selected
    }

    fun canRouteCore(level: ServerLevel, corePos: BlockPos, radius: Double?): Boolean {
        if (!isGroundMob) return true
        val source = mob.blockPosition()
        val routes = ArenaRuntime.terrainRoutes(level)
        if (radius == null || routes == null) return ArenaRuntime.reachable(level, source, corePos)
        return routes.within(source, corePos, (radius * 1.6).toInt())
    }

    fun canRouteLiving(level: ServerLevel, entity: LivingEntity, radius: Double): Boolean {
        if (!isGroundMob) return true
        val routes = ArenaRuntime.terrainRoutes(level)
        if (routes == null) {
            return !isMeleeGround || ArenaRuntime.reachable(level, mob.blockPosition(), entity.blockPosition())
        }
        if (routes.within(mob.blockPosition(), entity.blockPosition(), (radius * 1.6).toInt())) return true
        if (isMeleeGround) return false
        val shootReach = stats.bowRange ?: stats.attackRange
        return distance(entity) <= shootReach && mob.hasLineOfSight(entity)
    }

    fun redirectCore(level: ServerLevel, core: SiteCoreBlockEntity): SiteCoreBlockEntity {
        if (core.buildingId == Buildings.WALL.id || !usesDefaultTargeting()) return core
        return core.supportCells(level).asSequence()
            .filter { level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(it.x), SectionPos.blockToSectionCoord(it.z)) }
            .mapNotNull { pos ->
                when (val blockEntity = level.getBlockEntity(pos)) {
                    is SiteCoreBlockEntity -> blockEntity
                    is SiteStructureBlockEntity -> SiteCores.find(level, blockEntity.corePos)
                    else -> null
                }
            }
            .filter { it.buildingId == Buildings.WALL.id && !it.isRemoved && it.health > 0 && it.team != unit.summonedTeam }
            .minByOrNull { mob.distanceToSqr(it.blockPos.x + 0.5, it.blockPos.y + 0.5, it.blockPos.z + 0.5) }
            ?: core
    }

    fun redirectActor(target: LivingEntity): LivingEntity {
        if (target !is SummonedVex || !usesDefaultTargeting()) return target
        val owner = target.owner as? SummonedEvoker ?: return target
        return if (owner.isAlive && !owner.isRemoved && owner.level() === target.level() &&
            owner.summonedTeam == target.summonedTeam
        ) owner else target
    }

    fun isHostileCore(core: SiteCoreBlockEntity): Boolean {
        if (core.isRemoved || core.health <= 0 || core.buildingId.isEmpty() || skipsBuilding(core)) return false
        if (Buildings.neutral(core.buildingId) || core.blockPos in unreachableCores) return false
        return unit.summonedTeam != core.team
    }

    fun skipsBuilding(core: SiteCoreBlockEntity): Boolean =
        !core.canBeTargetedBySummons(mob.level().gameTime) || (ignoresWalls && core.buildingId == Buildings.WALL.id)

    fun enemiesInRadius(
        level: ServerLevel,
        radius: Double,
        canKeepFocus: (LivingEntity) -> Boolean,
    ): List<LivingEntity> {
        val found = ArrayList<LivingEntity>()
        val world = TargetWorlds.world
        for ((entity) in world.players(level)) {
            val player = entity as? ServerPlayer ?: continue
            if (canKeepFocus(player) && isHostilePlayer(player) && distance(player) <= radius) found.add(player)
        }
        for ((candidate, team) in world.nearbySummons(level, mob.position(), radius)) {
            val living = redirectActor(candidate)
            if (living === mob || !living.isAlive || !canKeepFocus(living)) continue
            if (unit.summonedTeam != team && distance(living) <= radius) found.add(living)
        }
        return found
    }

    fun nearestEnemy(enemies: List<LivingEntity>): LivingEntity? = enemies.minWithOrNull(
        compareBy<LivingEntity> { if (it is ServerPlayer) 1 else 0 }
            .thenBy { distance(it) }
            .thenBy { it.id },
    )

    fun preferredMonster(level: ServerLevel, current: SummonedUnit?, radius: Double): SummonedUnit? {
        val previous = current?.living()?.let(::redirectActor)
        if (previous is SummonedUnit && Targeting.canSeek(previous) && inReach(previous, radius) &&
            canRouteLiving(level, previous, radius)
        ) {
            return previous
        }
        return SummonDefaultTargeting.nearestSummon(
            TargetWorlds.world, level, mob.position(), unit.summonedTeam, radius, mob, ::redirectActor,
        ) { canRouteLiving(level, it, radius) } as? SummonedUnit
    }

    fun preferredPlayer(level: ServerLevel, current: ServerPlayer?, radius: Double): ServerPlayer? {
        if (current != null && Targeting.canSeek(current) && inReach(current, radius) &&
            canRouteLiving(level, current, radius)
        ) return current
        return SummonDefaultTargeting.nearestPlayer(
            TargetWorlds.world, level, mob.position(), unit.summonedTeam, radius,
        ) { canRouteLiving(level, it, radius) } as? ServerPlayer
    }

    fun inReach(entity: LivingEntity, radius: Double): Boolean = isHostileActor(entity) && distance(entity) <= radius

    fun isHostileActor(entity: LivingEntity): Boolean = when (entity) {
        is HiveBee -> entity.hostileTo(unit.summonedTeam)
        is ServerPlayer -> isHostilePlayer(entity)
        is SummonedUnit -> unit !== entity && unit.summonedTeam != entity.summonedTeam
        else -> false
    }

    fun isHostilePlayer(player: ServerPlayer): Boolean =
        player.isAlive && !player.isRemoved && Targeting.canTargetPlayer(player) &&
            WallwarTeams.hostile(unit.summonedTeam, player.team?.name ?: "")

    private fun distance(entity: LivingEntity): Double = mob.position().distanceTo(entity.position())
}
