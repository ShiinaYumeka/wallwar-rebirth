package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil
import shina.wallwarRebirth.building.BuildingCombat
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.Relay
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.monster.navigation.LongRangeTravel
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.world.ArenaRuntime
import shina.wallwarRebirth.world.SurfaceOres

internal class SummonedMining(private val mob: Mob, private val unit: SummonedUnit) {
    private data class DangerZone(val pos: Vec3, val untilTick: Int)

    private var minerCargo = 0
    private var minerTicks = 0
    private val minerPile = ArrayList<Long>()
    private val deferredOres = HashMap<Long, Int>()
    private var miningOre: Long? = null
    private var depositPos: BlockPos? = null
    private var assignedAnchor: BlockPos? = null
    private var forceDeliver: Boolean = false
    private val movement = SummonMovement(mob)
    private val longTravel = LongRangeTravel(mob, movement)
    private val deferredDeposits = HashMap<BlockPos, Int>()
    private val dangerZones = ArrayList<DangerZone>()

    fun carriedOre(): Int = minerCargo
    fun travelDestination(): Vec3? = movement.destination
    fun assignedAnchor(): BlockPos? = assignedAnchor

    fun assignAnchor(pos: BlockPos?) {
        assignedAnchor = pos?.immutable()
        depositPos = null
        forceDeliver = false
        minerPile.clear()
        miningOre = null
        minerTicks = 0
        longTravel.reset()
    }

    fun requestDeliverNow(): Boolean {
        if (minerCargo < MatchRules.MINER_ORES_PER_CYCLE) return false
        forceDeliver = true
        minerPile.clear()
        miningOre = null
        minerTicks = 0
        longTravel.reset()
        return true
    }

    fun statusText(level: ServerLevel): String {
        val anchor = assignedAnchor?.let { liveSite(level, it, null) }
        val anchorLabel = when (anchor?.buildingId) {
            Buildings.BASE.id -> "己方基地附近"
            Buildings.RELAY.id -> "指定传输装置附近"
            else -> null
        }
        return when {
            forceDeliver || minerCargo >= MatchRules.MINER_CARGO -> "返程交矿中"
            miningOre != null && anchorLabel != null -> "在${anchorLabel}采矿中"
            miningOre != null -> "自由采矿中"
            anchorLabel != null -> "在${anchorLabel}巡矿待命中"
            else -> "寻找安全矿脉中"
        }
    }

    fun markDanger(pos: Vec3, durationTicks: Int = DANGER_MEMORY_TICKS) {
        val until = mob.tickCount + durationTicks
        dangerZones.removeIf { mob.tickCount >= it.untilTick }
        val existing = dangerZones.indexOfFirst { it.pos.distanceToSqr(pos) <= 64.0 }
        if (existing >= 0) {
            dangerZones[existing] = DangerZone(pos, maxOf(dangerZones[existing].untilTick, until))
        } else {
            dangerZones.add(DangerZone(pos, until))
        }
        minerPile.clear()
        miningOre = null
        minerTicks = 0
    }

    fun redirect() {
        depositPos = null
        forceDeliver = false
        minerTicks = 0
        longTravel.reset()
    }

    fun pause() {
        minerTicks = 0
        longTravel.reset()
    }

    fun save(output: ValueOutput) {
        output.putInt("MinerCargo", minerCargo)
        output.putInt("MinerTicks", minerTicks)
        writeBrainPos(output, "Deposit", depositPos)
        writeBrainPos(output, "AssignedAnchor", assignedAnchor)
    }

    fun load(input: ValueInput) {
        minerCargo = input.getIntOr("MinerCargo", 0)
        miningOre = null
        minerTicks = input.getIntOr("MinerTicks", 0)
        depositPos = readBrainPos(input, "Deposit")
        assignedAnchor = readBrainPos(input, "AssignedAnchor")
        forceDeliver = false
        minerPile.clear()
    }

    fun tick(level: ServerLevel) {
        dangerZones.removeIf { mob.tickCount >= it.untilTick }
        val anchorSite = assignedAnchor?.let { pos ->
            liveSite(level, pos, null).also { live ->
                if (live == null) assignedAnchor = null
            }
        }
        if (minerCargo >= MatchRules.MINER_CARGO || (forceDeliver && minerCargo >= MatchRules.MINER_ORES_PER_CYCLE)) {
            deliver(level)
            return
        }
        forceDeliver = false
        SurfaceOres.stepSharedOreCache(level, mob.blockPosition())
        // Other miners can remove this target. Only revalidate the rest when choosing again.
        val previous = miningOre
        if (previous != null && !SurfaceOres.isMineableOre(level, BlockPos.of(previous))) {
            minerPile.remove(previous)
            miningOre = null
            minerTicks = 0
        }
        if (miningOre == null) minerPile.removeAll { !SurfaceOres.isMineableOre(level, BlockPos.of(it)) }
        deferredOres.values.removeIf { mob.tickCount >= it }
        if ((mob.tickCount + mob.id) % MatchRules.TICKS_PER_SECOND == 0) {
            val safe = safeOreFilter(level)
            val current = miningOre?.let(BlockPos::of)
            if (current != null && !safe(current)) {
                minerPile.clear()
                miningOre = null
                minerTicks = 0
                longTravel.reset()
            }
            if (minerPile.isEmpty()) {
                val from = anchorSite?.let { Vec3.atCenterOf(it.blockPos) } ?: mob.position()
                if (anchorSite != null) {
                    SurfaceOres.nearestPileWithin(level, from, deferredOres.keys, ANCHOR_WORK_RADIUS_SQR, safe)
                        .mapTo(minerPile) { it.asLong() }
                    if (minerPile.isEmpty() && minerCargo >= MatchRules.MINER_ORES_PER_CYCLE) {
                        forceDeliver = true
                        deliver(level)
                        return
                    }
                }
                if (minerPile.isEmpty()) {
                    SurfaceOres.nearestPile(level, from, deferredOres.keys, safe).mapTo(minerPile) { it.asLong() }
                }
            }
        }
        val target = miningOre ?: closestOre()
        if (miningOre != target) minerTicks = 0
        miningOre = target
        if (target == null) {
            // No safe ore available right now: keep advancing delivery or safe-anchor return every tick.
            if (minerCargo >= MatchRules.MINER_ORES_PER_CYCLE) {
                deliver(level)
            } else {
                waitNearSafeAnchor(level)
            }
            return
        }
        val pos = BlockPos.of(target)
        if (distanceToCore(pos) <= MatchRules.MINER_INTERACT_RANGE) {
            longTravel.reset()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(pos))
            minerTicks++
            if (minerTicks < mineTicksForPickaxe()) return
            if (level.destroyBlock(pos, false)) {
                SurfaceOres.noteOreRemoved(level, pos)
                val fortune = pickaxeEnchantmentLevel(Enchantments.FORTUNE)
                val bonus = if (fortune > 0 && mob.random.nextDouble() < fortune * 0.25) 1 else 0
                minerCargo = (minerCargo + 1 + bonus).coerceAtMost(MatchRules.MINER_CARGO)
            }
            minerPile.remove(target)
            deferredOres.remove(target)
            miningOre = null
            minerTicks = 0
            mob.swing(InteractionHand.MAIN_HAND)
        } else {
            minerTicks = 0
            if (longTravel.isStalled(target, WORK_MAX_STALLS)) {
                deferredOres[target] = mob.tickCount + TARGET_RETRY_TICKS
                minerPile.remove(target)
                miningOre = null
                longTravel.reset()
                return
            }
            approach(level, target, pos, urgent = false, reach = MatchRules.MINER_INTERACT_RANGE)
        }
    }

    /** Returns true once the call can be cleared. */
    fun advanceCall(level: ServerLevel, pos: BlockPos): Boolean {
        val site = liveSite(level, pos, null)
        if (site != null && distanceToCore(pos) <= DEPOSIT_INTERACT_RANGE) {
            arriveAtDeposit(level)
            return true
        }
        if (site == null) {
            longTravel.reset()
            return true
        }
        if (longTravel.isStalled(pos, CALL_MAX_STALLS)) {
            val label = if (site.buildingId == Buildings.BASE.id) "己方基地" else "传输装置"
            unit.mind.failCall(level, "道路受阻，矿工僵尸未能抵达$label")
            deferDeposit(pos)
            longTravel.reset()
            return true
        }
        approach(level, pos, pos, urgent = true, reach = DEPOSIT_INTERACT_RANGE)
        return false
    }

    private fun waitNearSafeAnchor(level: ServerLevel) {
        val anchor = pickDeposit(level)
        if (anchor == null || distanceToCore(anchor.blockPos) <= SAFE_WAIT_RADIUS) {
            longTravel.reset()
            return
        }
        approach(level, "wait" to anchor.blockPos, anchor.blockPos, urgent = false, reach = SAFE_WAIT_RADIUS)
    }

    private fun deliver(level: ServerLevel) {
        val current = depositPos
        if (current != null && longTravel.isStalled(current, DEPOSIT_MAX_STALLS)) {
            deferDeposit(current)
            longTravel.reset()
            depositPos = null
        }
        val locked = depositPos?.let { liveSite(level, it, null) }
        val dest = locked ?: pickDeposit(level).also { depositPos = it?.blockPos?.immutable() }
        if (dest == null) {
            longTravel.reset()
            return
        }
        if (distanceToCore(dest.blockPos) <= DEPOSIT_INTERACT_RANGE) {
            arriveAtDeposit(level)
            return
        }
        minerTicks = 0
        approach(level, dest.blockPos, dest.blockPos, urgent = true, reach = DEPOSIT_INTERACT_RANGE)
    }

    private fun approach(level: ServerLevel, action: Any, pos: BlockPos, urgent: Boolean, reach: Double) {
        longTravel.travelTo(
            action = action,
            level = level,
            goal = pos,
            reach = reach,
            speed = 1.0,
            urgent = urgent,
            partialFloor = false,
        ) { distanceToCore(pos) <= reach }
    }

    private data class TowerRange(val pos: BlockPos, val radiusSquared: Double)

    // Tower ownership and upgrades are stable during a single search, not across ticks.
    private fun safeOreFilter(level: ServerLevel): (BlockPos) -> Boolean {
        val myTeam = unit.summonedTeam
        val towers = if (myTeam.isEmpty()) emptyList() else SiteCores.inLevel(level).mapNotNull { site ->
            if (site.health <= 0 || !Buildings.isCombatDefense(site.buildingId) ||
                !Targeting.hostile(myTeam, site.team)) return@mapNotNull null
            val range = BuildingCombat.attackRange(site) + TOWER_SAFE_MARGIN
            TowerRange(site.blockPos, range * range)
        }
        val source = mob.blockPosition()
        return { pos ->
            dangerZones.none { pos.distToCenterSqr(it.pos) <= DANGER_RADIUS_SQR } &&
                towers.none { it.pos.distSqr(pos) <= it.radiusSquared } &&
                ArenaRuntime.reachable(level, source, pos) &&
                (myTeam.isEmpty() || !hasThreat(level, Vec3.atCenterOf(pos), myTeam))
        }
    }

    private fun hasThreat(level: ServerLevel, center: Vec3, myTeam: String): Boolean {
        val threatBox = AABB.ofSize(center, ENEMY_SAFE_RADIUS * 2.0, ENEMY_SAFE_RADIUS * 2.0, ENEMY_SAFE_RADIUS * 2.0)
        return level.getEntitiesOfClass(LivingEntity::class.java, threatBox) { entity ->
            if (entity === mob || !entity.isAlive || entity.isRemoved) return@getEntitiesOfClass false
            when (entity) {
                is ServerPlayer -> Targeting.canTargetPlayer(entity) && Targeting.hostile(myTeam, entity.team?.name.orEmpty())
                is HiveBee -> entity.hostileTo(myTeam)
                is SummonedUnit -> {
                    if (!Targeting.canSeek(entity) || !Targeting.hostile(myTeam, entity.summonedTeam)) return@getEntitiesOfClass false
                    val def = Monsters.byId(entity.kindId)
                    def != null && !def.civilian && !def.miner
                }
                else -> false
            }
        }.isNotEmpty()
    }

    private fun deferDeposit(pos: BlockPos) {
        deferredDeposits[pos.immutable()] = mob.tickCount + TARGET_RETRY_TICKS
    }

    private fun pickDeposit(level: ServerLevel): SiteCoreBlockEntity? {
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return null
        deferredDeposits.values.removeIf { mob.tickCount >= it }
        val preferred = assignedAnchor?.takeIf { it !in deferredDeposits }?.let { liveSite(level, it, null) }
        if (preferred != null && ArenaRuntime.reachable(level, mob.blockPosition(), preferred.blockPos)) return preferred
        val baseReachable = ArenaRuntime.reachable(level, mob.blockPosition(), base.blockPos)
        val baseDist = mob.position().distanceTo(Vec3.atCenterOf(base.blockPos))
        val closer = SiteCores.all().filter {
            it.level === level &&
                !it.isRemoved &&
                it.health > 0 &&
                it.buildingId == Buildings.RELAY.id &&
                it.team == unit.summonedTeam &&
                it.blockPos !in deferredDeposits &&
                ArenaRuntime.reachable(level, mob.blockPosition(), it.blockPos) &&
                (!baseReachable || base.blockPos in deferredDeposits ||
                    baseDist - mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)) > MatchRules.CANNON_TIE_DISTANCE)
        }
        return closer.minWithOrNull(
            compareBy<SiteCoreBlockEntity> {
                Relay.bucket(mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)))
            }
                .thenBy { it.blockPos.x }
                .thenBy { it.blockPos.z }
                .thenBy { it.blockPos.y },
        ) ?: base.takeIf { it.blockPos !in deferredDeposits && baseReachable }
            ?: preferred
            ?: base.takeIf { it.blockPos !in deferredDeposits }
    }

    private fun arriveAtDeposit(level: ServerLevel) {
        longTravel.reset()
        mob.navigation.stop()
        minerTicks = 0
        forceDeliver = false
        minerPile.clear()
        miningOre = null

        val cycles = minerCargo / MatchRules.MINER_ORES_PER_CYCLE
        if (cycles == 0) return
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return
        repeat(cycles) {
            base.produceCycle()
            minerCargo -= MatchRules.MINER_ORES_PER_CYCLE
        }
        deferredOres.clear()
        depositPos = null
        Ports.gameplayEvents.onMinerDelivered(
            level, unit.summonedTeam, cycles * MatchRules.MINER_ORES_PER_CYCLE,
        )
    }

    private fun liveSite(level: ServerLevel, pos: BlockPos, requiredId: String?): SiteCoreBlockEntity? {
        val site = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        if (site.isRemoved || site.health <= 0 || site.team != unit.summonedTeam) return null
        if (requiredId != null && site.buildingId != requiredId) return null
        if (requiredId == null && site.buildingId != Buildings.BASE.id && site.buildingId != Buildings.RELAY.id) return null
        return site
    }

    private fun closestOre(): Long? {
        var best: Long? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (key in minerPile) {
            if (key in deferredOres) continue
            val dist = distanceToCore(BlockPos.of(key))
            if (dist < bestDist) {
                bestDist = dist
                best = key
            }
        }
        return best
    }

    private fun distanceToCore(pos: BlockPos): Double = mob.position().distanceTo(Vec3.atCenterOf(pos))

    private fun mineTicksForPickaxe(): Int {
        val efficiency = pickaxeEnchantmentLevel(Enchantments.EFFICIENCY)
        if (efficiency <= 0) return MatchRules.MINER_MINE_TICKS
        val factor = (1.0 - efficiency * 0.20).coerceAtLeast(0.2)
        return ceil(MatchRules.MINER_MINE_TICKS * factor).toInt().coerceAtLeast(4)
    }

    private fun pickaxeEnchantmentLevel(
        enchantment: net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment>,
    ): Int {
        val stack = mob.mainHandItem
        if (stack.isEmpty) return 0
        val enchants = stack.get(DataComponents.ENCHANTMENTS) ?: return 0
        val key = mob.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(enchantment).orElse(null) ?: return 0
        return enchants.getLevel(key)
    }

    private companion object {
        const val WORK_MAX_STALLS = 4
        const val DEPOSIT_MAX_STALLS = 6
        const val CALL_MAX_STALLS = 8
        const val TARGET_RETRY_TICKS = 5 * MatchRules.TICKS_PER_SECOND
        const val DANGER_MEMORY_TICKS = 30 * MatchRules.TICKS_PER_SECOND
        const val DANGER_RADIUS_SQR = 16.0 * 16.0
        const val TOWER_SAFE_MARGIN = 4.0
        const val ENEMY_SAFE_RADIUS = 14.0
        const val SAFE_WAIT_RADIUS = 6.0
        const val DEPOSIT_INTERACT_RANGE = MatchRules.MINER_INTERACT_RANGE + 0.5
        const val ANCHOR_WORK_RADIUS_SQR = 40.0 * 40.0
    }
}
