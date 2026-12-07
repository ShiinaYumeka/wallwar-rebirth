package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.particles.SculkChargeParticleOptions
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.ModMonsters
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.CannonTargeting
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.targeting.TeslaTargeting
import shina.wallwarRebirth.targeting.TowerTargeting
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object BuildingCombat {
    internal fun attackRange(site: SiteCoreBlockEntity): Double = when (site.buildingId) {
        Buildings.TESLA.id -> teslaRange(site)
        Buildings.QUAKE.id -> MatchRules.QUAKE_RANGE
        Buildings.TOWER.id -> MatchRules.TOWER_RANGE[(site.buildingLevel - 1).coerceIn(0, MatchRules.TOWER_RANGE.lastIndex)]
        Buildings.CANNON.id -> MatchRules.CANNON_RANGE
        else -> 0.0
    }

    fun initialActionAge(definition: BuildingDefinition): Int = when (definition.id) {
        Buildings.TOWER.id -> MatchRules.TOWER_INTERVAL.first()
        Buildings.TESLA.id -> MatchRules.TESLA_INTERVAL.first()
        Buildings.CANNON.id -> MatchRules.CANNON_INTERVAL
        Buildings.QUAKE.id -> MatchRules.QUAKE_INTERVAL.first()
        else -> 0
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        val before = site.actionAge
        val beforeEgg = site.eggReleaseAge
        when (site.buildingId) {
            Buildings.BASE.id, Buildings.MINERAL_REACTOR.id -> {
                tickBase(site, if (site.buildingId == Buildings.MINERAL_REACTOR.id) MatchRules.MINERAL_REACTOR_REGEN_TICKS else MatchRules.BASE_REGEN_TICKS)
                if (site.buildingId == Buildings.MINERAL_REACTOR.id) MineralReactorCapture.tickSite(site, level)
            }
            Buildings.WALL.id -> tickWall(site)
            Buildings.TOWER.id -> tickTower(site, level)
            Buildings.TESLA.id -> tickTesla(site, level)
            Buildings.CANNON.id -> tickCannon(site, level)
            Buildings.QUAKE.id -> QuakeWeapon.tick(site, level)
            Buildings.GUIDED_CANNON.id, Buildings.TELEPORT_SPIRE.id -> SuperWeapons.tickCooldown(site)
            Buildings.BARRACKS.id, Buildings.PILLAGER.id -> BarracksWork.tick(site, level)
            Buildings.FARMLAND.id -> FarmlandWork.tick(site, level)
            Buildings.ENCHANTING_TABLE.id -> EnchantingTableWork.tick(site, level)
        }
        if (site.actionAge != before && (site.actionAge % 20 == 0 || site.actionAge == 30)) site.setChanged()
        if (site.eggReleaseAge != beforeEgg && site.eggReleaseAge == 0) site.setChanged()
    }

    private fun tickBase(site: SiteCoreBlockEntity, regenTicks: Int) {
        if (site.reinforceTwo.isEmpty || site.health <= 0) {
            site.healAge = 0
            return
        }
        site.healAge++
        if (site.healAge < regenTicks) return
        site.healAge = 0
        val definition = Buildings.byId(site.buildingId) ?: return
        val maxHealth = site.maxHealth(definition)
        if (site.health >= maxHealth) return
        site.health = minOf(maxHealth, site.health + MatchRules.BASE_REGEN_AMOUNT)
        site.setChanged()
    }

    private fun tickWall(site: SiteCoreBlockEntity) {
        if (!site.moduleActive(ModuleSlot.PRIMARY) || site.health <= 0) return
        if (site.age % MatchRules.WALL_HEAL_TICKS != 0) return
        if (site.lastHurtAge >= site.age - MatchRules.TICKS_PER_SECOND) return
        val definition = Buildings.byId(site.buildingId) ?: return
        val maxHealth = definition.maxHealth(site.buildingLevel)
        if (site.health >= maxHealth) return
        site.health = minOf(maxHealth, site.health + MatchRules.WALL_HEAL_AMOUNT)
        site.setChanged()
    }

    private fun tickTower(site: SiteCoreBlockEntity, level: ServerLevel) {
        val index = (site.buildingLevel - 1).coerceIn(0, MatchRules.TOWER_RANGE.lastIndex)
        val range = attackRange(site)
        val shot = towerShot(site, level, range)
        TowerCrossbows.aim(site, level, shot?.target)
        val baseInterval = MatchRules.TOWER_INTERVAL[index]
        val interval = if (site.reinforceTwo.isEmpty) baseInterval else baseInterval * 3 / 5
        val (nextAge, fire) = IntervalGate.step(site.actionAge, interval, shot != null)
        site.actionAge = nextAge
        if (!fire || shot == null) return
        site.setChanged()
        val plank = shot.plank
        if (plank != null) {
            if (TowerArrow.isBreakablePlank(level, plank)) level.destroyBlock(plank, true)
        } else {
            shoot(site, level, shot.target, MatchRules.TOWER_SPEED[index])
        }
    }

    private fun tickTesla(site: SiteCoreBlockEntity, level: ServerLevel) {
        val index = (site.buildingLevel - 1).coerceIn(0, MatchRules.TESLA_DAMAGE.lastIndex)
        val range = attackRange(site)
        val origin = Vec3.atCenterOf(site.blockPos)
        val target = teslaTarget(site, level, origin, range)
        val interval = MatchRules.TESLA_INTERVAL[index]
        val (nextAge, fire) = IntervalGate.step(site.actionAge, interval, target != null)
        site.actionAge = nextAge
        if (!fire || target == null) return
        site.setChanged()
        val charged = if (site.diffuse.isEmpty) emptyList() else chargedSummons(site, level, origin, range)
        val damage = MatchRules.TESLA_DAMAGE[index].toFloat()
        val source = level.damageSources().lightningBolt()
        target.hurtServer(level, source, damage)
        val wind = MatchRules.TESLA_WIND_TICKS
        val playerLike = target is ServerPlayer || target is shina.wallwarRebirth.tutorial.TutorialRaiderEntity
        target.addEffect(MobEffectInstance(MobEffects.WIND_CHARGED, if (playerLike) wind / 2 else wind, 0, false, true))
        if (playerLike) {
            applyTeslaDebuffs(target)
            applyTeslaSpark(target)
        }
        for (extra in charged) {
            if (extra.id == target.id) continue
            extra.hurtServer(level, source, damage)
        }
        discharge(site, level)
    }

    private fun teslaRange(site: SiteCoreBlockEntity): Double {
        val base = MatchRules.TESLA_RANGE
        return if (site.reinforce.isEmpty) base else base * MatchRules.TESLA_RANGE_SCALE
    }

    private fun chargedSummons(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        origin: Vec3,
        range: Double,
    ): List<LivingEntity> =
        TargetWorlds.world.summons(level).mapNotNull { actor ->
            val mob = actor.entity
            if (!mob.isAlive || !mob.hasEffect(MobEffects.WIND_CHARGED)) return@mapNotNull null
            if (!hostile(site.team, actor.team)) return@mapNotNull null
            if (distanceToBox(origin, mob.boundingBox) > range + MatchRules.TESLA_TIE_DISTANCE) return@mapNotNull null
            mob
        }

    private fun applyTeslaDebuffs(target: LivingEntity) {
        fun hidden(effect: net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, ticks: Int, amplifier: Int) {
            target.addEffect(MobEffectInstance(effect, ticks, amplifier, false, false, true))
        }
        hidden(MobEffects.BLINDNESS, MatchRules.TESLA_HIT_BLINDNESS_TICKS, 0)
        hidden(MobEffects.SLOWNESS, MatchRules.TESLA_HIT_SLOWNESS_TICKS, MatchRules.TESLA_HIT_SLOWNESS_AMPLIFIER)
        hidden(MobEffects.MINING_FATIGUE, MatchRules.TESLA_HIT_FATIGUE_TICKS, MatchRules.TESLA_HIT_FATIGUE_AMPLIFIER)
        hidden(MobEffects.WEAKNESS, MatchRules.TESLA_HIT_WEAKNESS_TICKS, MatchRules.TESLA_HIT_WEAKNESS_AMPLIFIER)
    }

    private fun applyTeslaSpark(target: LivingEntity) {
        val world = target.level() as? ServerLevel ?: return
        world.sendParticles(
            ParticleTypes.SOUL_FIRE_FLAME,
            target.x,
            target.y + 1.0,
            target.z,
            100,
            0.0,
            0.0,
            0.0,
            0.05,
        )
    }

    private fun discharge(site: SiteCoreBlockEntity, level: ServerLevel) {
        val origin = Vec3.atCenterOf(site.blockPos)
        val y = origin.y + MatchRules.TESLA_RING_ABOVE
        val charge = SculkChargeParticleOptions(0f)
        for (step in 0 until 360) {
            val angle = Math.toRadians(step.toDouble())
            level.sendParticles(charge, origin.x, y, origin.z, 0, cos(angle), 0.0, sin(angle), 0.5)
        }
    }

    private fun teslaTarget(site: SiteCoreBlockEntity, level: ServerLevel, origin: Vec3, range: Double): LivingEntity? =
        TeslaTargeting.select(
            TargetWorlds.world,
            level,
            origin,
            site.team,
            range,
            MatchRules.TESLA_TIE_DISTANCE,
        )

    private fun tickCannon(site: SiteCoreBlockEntity, level: ServerLevel) {
        val index = (site.buildingLevel - 1).coerceIn(0, MatchRules.CANNON_CENTER_DAMAGE.lastIndex)
        val interval = if (site.reinforceTwo.isEmpty) MatchRules.CANNON_INTERVAL else MatchRules.CANNON_INTERVAL * 7 / 10
        val wide = !site.reinforce.isEmpty
        if (site.gunner != null && !site.diffuse.isEmpty) {
            val rider = CannonCrew.rider(site, level)
            if (rider == null) {
                if (CannonCrew.holding(site, level)) {
                    if (site.actionAge < interval) site.actionAge++
                    return
                }
            } else {
                if (CannonCrew.tickWaiting(site, level, rider)) return
                val aimed = cannonTarget(site, level)
                val (waitingAge, waitingFire) = IntervalGate.step(site.actionAge, interval, aimed != null)
                site.actionAge = waitingAge
                if (!waitingFire || aimed == null) return
                site.setChanged()
                CannonShell.launchManned(level, site, rider, MatchRules.CANNON_CENTER_DAMAGE[index], wide)
                return
            }
        }
        val target = cannonTarget(site, level)
        val (nextAge, fire) = IntervalGate.step(site.actionAge, interval, target != null)
        site.actionAge = nextAge
        if (!fire || target == null) return
        site.setChanged()
        CannonShell.launch(level, site, target, MatchRules.CANNON_CENTER_DAMAGE[index], wide)
    }

    private fun cannonTarget(site: SiteCoreBlockEntity, level: ServerLevel): Vec3? =
        CannonTargeting.select(
            TargetWorlds.world,
            level,
            Vec3.atCenterOf(site.blockPos),
            site.team,
            site.blockPos,
            MatchRules.CANNON_RANGE,
            MatchRules.CANNON_TIE_DISTANCE,
        )?.point

    private data class TowerShot(val target: LivingEntity, val plank: BlockPos? = null)

    private fun towerShot(site: SiteCoreBlockEntity, level: ServerLevel, range: Double): TowerShot? {
        fun pick(visible: (LivingEntity) -> Boolean) = TowerTargeting.select(
            TargetWorlds.world,
            level,
            Vec3.atCenterOf(site.blockPos),
            site.team,
            range,
            MatchRules.TOWER_TIE_DISTANCE,
            visible,
        )
        val plankByTarget = HashMap<Int, BlockPos>()
        val clear = pick { target ->
            val line = towerLine(site, level, target)
            if (line != null && line.plank != null) plankByTarget[target.id] = line.plank
            line != null && line.plank == null
        }
        if (clear != null) return TowerShot(clear)
        if (plankByTarget.isEmpty()) return null
        val covered = pick { it.id in plankByTarget } ?: return null
        return TowerShot(covered, plankByTarget.getValue(covered.id))
    }

    private fun shoot(site: SiteCoreBlockEntity, level: ServerLevel, target: LivingEntity, speed: Float) {
        val origin = towerOrigin(site)
        val aim = target.eyePosition.subtract(origin)
        if (aim.lengthSqr() < 1.0e-6) return
        val direction = aim.normalize()
        val muzzle = muzzle(site, level, origin, direction, aim.length()) ?: return
        val pierce = !site.reinforce.isEmpty
        val spread = !site.diffuse.isEmpty
        fire(site, level, muzzle, direction, speed, pierce)
        if (!spread) return
        fire(site, level, muzzle, yawTurn(direction, -MatchRules.TOWER_SPREAD_DEGREES), speed, pierce)
        fire(site, level, muzzle, yawTurn(direction, MatchRules.TOWER_SPREAD_DEGREES), speed, pierce)
    }

    private fun fire(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        muzzle: Vec3,
        direction: Vec3,
        speed: Float,
        pierce: Boolean,
    ) {
        val arrow = TowerArrow(ModMonsters.TOWER_ARROW, level)
        arrow.setBaseDamage(MatchRules.TOWER_ARROW_BASE_DAMAGE)
        arrow.towerTeam = site.team
        arrow.sourceCore = site.blockPos.immutable()
        if (pierce) arrow.setPierceHits(MatchRules.TOWER_PIERCE_HITS)
        val yaw = Math.toDegrees(atan2(-direction.x, direction.z)).toFloat()
        arrow.snapTo(muzzle.x, muzzle.y, muzzle.z, yaw, 0f)
        arrow.shoot(direction.x, direction.y, direction.z, speed, 0f)
        level.addFreshEntity(arrow)
    }

    private fun yawTurn(direction: Vec3, degrees: Double): Vec3 {
        val horizontal = sqrt(direction.x * direction.x + direction.z * direction.z)
        val pitch = atan2(direction.y, horizontal)
        val yaw = atan2(-direction.x, direction.z) + Math.toRadians(degrees)
        val cosPitch = cos(pitch)
        return Vec3(-sin(yaw) * cosPitch, sin(pitch), cos(yaw) * cosPitch)
    }

    private fun muzzle(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        origin: Vec3,
        direction: Vec3,
        distance: Double,
    ): Vec3? {
        var traveled = 0.0
        while (traveled < distance) {
            traveled = min(traveled + 0.25, distance)
            val cursor = origin.add(direction.scale(traveled))
            if (!owns(site, level, BlockPos.containing(cursor))) return cursor
        }
        return null
    }

    private data class TowerLine(val plank: BlockPos?)

    private fun towerLine(site: SiteCoreBlockEntity, level: ServerLevel, target: LivingEntity): TowerLine? {
        val origin = towerOrigin(site)
        val end = target.eyePosition
        var firstPlank: BlockPos? = null
        val blocked = BlockGetter.traverseBlocks(origin, end, site, { tower, pos ->
            if (owns(tower, level, pos)) return@traverseBlocks null
            val state = level.getBlockState(pos)
            val hit: BlockHitResult? = state.getCollisionShape(level, pos).clip(origin, end, pos)
            if (hit == null) return@traverseBlocks null
            if (!TowerArrow.isBreakablePlank(level, pos, state)) return@traverseBlocks true
            if (firstPlank == null) firstPlank = pos.immutable()
            null
        }, { false })
        return if (blocked) null else TowerLine(firstPlank)
    }

    private fun towerOrigin(site: SiteCoreBlockEntity): Vec3 =
        Vec3.atBottomCenterOf(site.blockPos).add(0.0, 1.0 + MatchRules.TOWER_MUZZLE_ABOVE, 0.0)

    private fun owns(site: SiteCoreBlockEntity, level: ServerLevel, pos: BlockPos): Boolean {
        if (pos == site.blockPos) return true
        if (site.partPositions.any { it == pos }) return true
        val state = level.getBlockState(pos)
        if (state.block is SiteStructureBlock) {
            val part = level.getBlockEntity(pos) as? SiteStructureBlockEntity
            return part?.corePos == site.blockPos
        }
        return false
    }

    private fun hostile(buildingTeam: String, other: String): Boolean =
        shina.wallwarRebirth.contract.WallwarTeams.hostile(buildingTeam, other)

    private fun distanceToBox(origin: Vec3, box: AABB): Double {
        val dx = (origin.x.coerceIn(box.minX, box.maxX) - origin.x).let { if (origin.x in box.minX..box.maxX) 0.0 else it }
        val dy = if (origin.y in box.minY..box.maxY) 0.0 else origin.y.coerceIn(box.minY, box.maxY) - origin.y
        val dz = if (origin.z in box.minZ..box.maxZ) 0.0 else origin.z.coerceIn(box.minZ, box.maxZ) - origin.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
