package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.Relay
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.SurfaceOres
import kotlin.math.hypot

internal class SummonedMining(private val mob: Mob, private val unit: SummonedUnit) {
    private var minerCargo = 0

    private var minerTicks = 0
    private val minerPile = ArrayList<Long>()
    private val minerIgnored = HashSet<Long>()
    private var minerIdleTicks = 0
    private var minerIdleX = 0.0
    private var minerIdleZ = 0.0
    private var minerIdleReady = false
    private var minerIdleOre: Long? = null
    private var depositPos: BlockPos? = null
    private var depositNudge = 0
    private var depositWatchTicks = 0
    private var depositWatchX = 0.0
    private var depositWatchZ = 0.0
    private var depositWatchReady = false

    fun carriedOre(): Int = minerCargo

    fun redirect() {
        depositPos = null
    }

    fun pause() {
        minerTicks = 0
        resetMinerIdle()
        resetDepositNudge()
    }

    fun save(output: ValueOutput) {
        output.putInt("MinerCargo", minerCargo)
        output.putInt("MinerTicks", minerTicks)
        writeBrainPos(output, "Deposit", depositPos)
    }

    fun load(input: ValueInput) {
        minerCargo = input.getIntOr("MinerCargo", 0)
        minerTicks = input.getIntOr("MinerTicks", 0)
        depositPos = readBrainPos(input, "Deposit")
        minerPile.clear()
    }

    fun tick(level: ServerLevel) {
        if (minerCargo >= MatchRules.MINER_CARGO) {
            deliver(level)
            return
        }
        minerPile.removeAll { !SurfaceOres.isMineableOre(level, BlockPos.of(it)) }
        minerIgnored.removeAll { !SurfaceOres.isOre(level.getBlockState(BlockPos.of(it)).block) }
        if (minerPile.isEmpty()) {
            if (mob.tickCount % MatchRules.TICKS_PER_SECOND != 0) {
                mob.navigation.stop()
                return
            }
            minerPile.addAll(SurfaceOres.nearestPile(level, mob.position(), minerIgnored).map { it.asLong() })
        }
        val target = closestOre()
        if (target == null) {
            mob.navigation.stop()
            return
        }
        val pos = BlockPos.of(target)
        if (distanceToCore(pos) <= MatchRules.MINER_INTERACT_RANGE) {
            resetMinerIdle()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(pos))
            minerTicks++
            if (minerTicks < MatchRules.MINER_MINE_TICKS) return
            if (level.destroyBlock(pos, false)) minerCargo++
            minerPile.remove(target)
            minerIgnored.remove(target)
            minerTicks = 0
            mob.swing(InteractionHand.MAIN_HAND)
        } else {
            minerTicks = 0
            if (giveUpIdleOre(target)) {
                minerIgnored.add(target)
                minerPile.remove(target)
                resetMinerIdle()
                mob.navigation.stop()
                return
            }
            if (mob.tickCount % MonsterRules.REPATH_TICKS == 0) {
                val center = Vec3.atCenterOf(pos)
                mob.navigation.moveTo(center.x, center.y, center.z, 1.0)
            }
        }
    }

    /** Returns true once the call can be cleared. */
    fun advanceCall(level: ServerLevel, pos: BlockPos): Boolean {
        val site = liveSite(level, pos, Buildings.RELAY.id)
        if (site == null) {
            if (minerCargo >= MatchRules.MINER_CARGO) deliver(level)
            return true
        }
        if (distanceToCore(site.blockPos) <= MatchRules.MINER_INTERACT_RANGE) {
            mob.navigation.stop()
            resetDepositNudge()
            if (minerCargo > 0 && !handIn(level)) return false
            minerPile.clear()
            return true
        }
        minerTicks = 0
        approachDeposit(site.blockPos)
        return false
    }

    private fun deliver(level: ServerLevel) {
        val locked = depositPos?.let { liveSite(level, it, null) }
        val dest = locked ?: pickDeposit(level).also { depositPos = it?.blockPos?.immutable() }
        if (dest == null) {
            mob.navigation.stop()
            resetDepositNudge()
            return
        }
        if (distanceToCore(dest.blockPos) <= MatchRules.MINER_INTERACT_RANGE) {
            mob.navigation.stop()
            resetDepositNudge()
            handIn(level)
            return
        }
        minerTicks = 0
        approachDeposit(dest.blockPos)
    }

    private fun approachDeposit(dest: BlockPos) {
        if (!depositWatchReady) {
            depositWatchX = mob.x
            depositWatchZ = mob.z
            depositWatchReady = true
            depositWatchTicks = 0
        }
        depositWatchTicks++
        if (depositWatchTicks >= MatchRules.ESCAPE_STUCK_TICKS) {
            val moved = hypot(mob.x - depositWatchX, mob.z - depositWatchZ)
            depositWatchX = mob.x
            depositWatchZ = mob.z
            depositWatchTicks = 0
            depositNudge = if (moved < MatchRules.ESCAPE_STUCK_DISTANCE) depositNudge + 1 else 0
        }
        if (mob.tickCount % MonsterRules.REPATH_TICKS != 0 && mob.navigation.isInProgress) return
        val center = Vec3.atCenterOf(dest)
        val goal = when {
            depositNudge == 0 -> center
            depositNudge % 2 == 1 -> closerDepositStep(center)
            else -> sideDepositStep(center)
        }
        mob.navigation.moveTo(goal.x, goal.y, goal.z, 1.0)
    }

    private fun closerDepositStep(center: Vec3): Vec3 {
        val dx = center.x - mob.x
        val dz = center.z - mob.z
        val len = hypot(dx, dz).coerceAtLeast(0.01)
        val step = 1.5.coerceAtMost(len)
        return Vec3(mob.x + dx / len * step, mob.y, mob.z + dz / len * step)
    }

    private fun sideDepositStep(center: Vec3): Vec3 {
        val dx = center.x - mob.x
        val dz = center.z - mob.z
        val len = hypot(dx, dz).coerceAtLeast(0.01)
        val side = if (depositNudge % 4 == 2) 2.5 else -2.5
        return Vec3(
            mob.x + dx / len + -dz / len * side,
            mob.y,
            mob.z + dz / len + dx / len * side,
        )
    }

    private fun resetDepositNudge() {
        depositNudge = 0
        depositWatchTicks = 0
        depositWatchReady = false
    }

    private fun pickDeposit(level: ServerLevel): SiteCoreBlockEntity? {
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return null
        val baseDist = mob.position().distanceTo(Vec3.atCenterOf(base.blockPos))
        val closer = SiteCores.all().filter {
            it.level === level &&
                !it.isRemoved &&
                it.health > 0 &&
                it.buildingId == Buildings.RELAY.id &&
                it.team == unit.summonedTeam &&
                baseDist - mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)) > MatchRules.CANNON_TIE_DISTANCE
        }
        return closer.minWithOrNull(
            compareBy<SiteCoreBlockEntity> {
                Relay.bucket(mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)))
            }
                .thenBy { it.blockPos.x }
                .thenBy { it.blockPos.z }
                .thenBy { it.blockPos.y },
        ) ?: base
    }

    private fun handIn(level: ServerLevel): Boolean {
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return false
        repeat(minerCargo / MatchRules.MINER_ORES_PER_CYCLE) { base.produceCycle() }
        minerCargo = 0
        minerTicks = 0
        minerPile.clear()
        minerIgnored.clear()
        resetMinerIdle()
        depositPos = null
        return true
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
            if (key in minerIgnored) continue
            val dist = distanceToCore(BlockPos.of(key))
            if (dist < bestDist) {
                bestDist = dist
                best = key
            }
        }
        return best
    }

    private fun resetMinerIdle() {
        minerIdleTicks = 0
        minerIdleReady = false
        minerIdleOre = null
    }

    private fun giveUpIdleOre(target: Long): Boolean {
        if (minerIdleOre != target) {
            minerIdleOre = target
            minerIdleReady = false
            minerIdleTicks = 0
        }
        if (!minerIdleReady) {
            minerIdleX = mob.x
            minerIdleZ = mob.z
            minerIdleReady = true
            minerIdleTicks = 0
            return false
        }
        minerIdleTicks++
        if (minerIdleTicks < MonsterRules.SIEGE_GIVE_UP_TICKS) return false
        val moved = hypot(mob.x - minerIdleX, mob.z - minerIdleZ)
        minerIdleX = mob.x
        minerIdleZ = mob.z
        minerIdleTicks = 0
        return moved < MonsterRules.STUCK_HORIZONTAL
    }


    private fun distanceToCore(pos: BlockPos): Double = mob.position().distanceTo(Vec3.atCenterOf(pos))
}
