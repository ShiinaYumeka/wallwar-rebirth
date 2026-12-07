package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Mob
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.Relay
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.SurfaceOres

internal class SummonedMining(private val mob: Mob, private val unit: SummonedUnit) {
    private var minerCargo = 0

    private var minerTicks = 0
    private val minerPile = ArrayList<Long>()
    private val deferredOres = HashMap<Long, Int>()
    private var miningOre: Long? = null
    private var depositPos: BlockPos? = null
    private val movement = SummonMovement(mob)
    private val deferredDeposits = HashMap<BlockPos, Int>()

    fun carriedOre(): Int = minerCargo
    fun travelDestination(): Vec3? = movement.destination

    fun redirect() {
        depositPos = null
        movement.stop()
    }

    fun pause() {
        minerTicks = 0
        movement.stop()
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
        deferredOres.values.removeIf { mob.tickCount >= it }
        if (minerPile.isEmpty()) {
            if ((mob.tickCount + mob.id) % MatchRules.TICKS_PER_SECOND != 0) {
                movement.stop()
                return
            }
            minerPile.addAll(SurfaceOres.nearestPile(level, mob.position(), deferredOres.keys).map { it.asLong() })
        }
        val target = miningOre?.takeIf { it in minerPile && it !in deferredOres } ?: closestOre()
        if (miningOre != target) minerTicks = 0
        miningOre = target
        if (target == null) {
            movement.stop()
            return
        }
        val pos = BlockPos.of(target)
        if (distanceToCore(pos) <= MatchRules.MINER_INTERACT_RANGE) {
            movement.stop()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(pos))
            minerTicks++
            if (minerTicks < mineTicksForPickaxe()) return
            if (level.destroyBlock(pos, false)) {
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
            if (movement.failed(target, MAX_ATTEMPTS)) {
                deferredOres[target] = mob.tickCount + TARGET_RETRY_TICKS
                minerPile.remove(target)
                miningOre = null
                movement.stop()
                return
            }
            approach(level, target, pos)
        }
    }

    /** Returns true once the call can be cleared. */
    fun advanceCall(level: ServerLevel, pos: BlockPos): Boolean {
        val site = liveSite(level, pos, Buildings.RELAY.id)
        if (site == null || movement.failed(pos, MAX_ATTEMPTS)) {
            if (site != null) deferDeposit(pos)
            movement.stop()
            if (minerCargo >= MatchRules.MINER_CARGO) deliver(level)
            return true
        }
        if (distanceToCore(site.blockPos) <= MatchRules.MINER_INTERACT_RANGE) {
            movement.stop()
            mob.navigation.stop()
            if (minerCargo > 0 && !handIn(level)) return false
            minerPile.clear()
            return true
        }
        minerTicks = 0
        approach(level, site.blockPos, site.blockPos)
        return false
    }

    private fun deliver(level: ServerLevel) {
        val current = depositPos
        if (current != null && movement.failed(current, MAX_ATTEMPTS)) {
            deferDeposit(current)
            movement.stop()
            depositPos = null
        }
        val locked = depositPos?.let { liveSite(level, it, null) }
        val dest = locked ?: pickDeposit(level).also { depositPos = it?.blockPos?.immutable() }
        if (dest == null) {
            movement.stop()
            return
        }
        if (distanceToCore(dest.blockPos) <= MatchRules.MINER_INTERACT_RANGE) {
            movement.stop()
            mob.navigation.stop()
            handIn(level)
            return
        }
        minerTicks = 0
        approach(level, dest.blockPos, dest.blockPos)
    }

    private fun approach(level: ServerLevel, action: Any, pos: BlockPos) {
        movement.move(
            action, Vec3.atCenterOf(pos), 1.0,
            accept = movement::useful,
            arrived = { distanceToCore(pos) <= MatchRules.MINER_INTERACT_RANGE },
        ) {
            StandingTargets.approach(level, mob, pos, MatchRules.MINER_INTERACT_RANGE, movement.rejectedTarget)
        }
    }

    private fun deferDeposit(pos: BlockPos) {
        deferredDeposits[pos.immutable()] = mob.tickCount + TARGET_RETRY_TICKS
    }

    private fun pickDeposit(level: ServerLevel): SiteCoreBlockEntity? {
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return null
        deferredDeposits.values.removeIf { mob.tickCount >= it }
        val baseDist = mob.position().distanceTo(Vec3.atCenterOf(base.blockPos))
        val closer = SiteCores.all().filter {
            it.level === level &&
                !it.isRemoved &&
                it.health > 0 &&
                it.buildingId == Buildings.RELAY.id &&
                it.team == unit.summonedTeam &&
                it.blockPos !in deferredDeposits &&
                (base.blockPos in deferredDeposits ||
                    baseDist - mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)) > MatchRules.CANNON_TIE_DISTANCE)
        }
        return closer.minWithOrNull(
            compareBy<SiteCoreBlockEntity> {
                Relay.bucket(mob.position().distanceTo(Vec3.atCenterOf(it.blockPos)))
            }
                .thenBy { it.blockPos.x }
                .thenBy { it.blockPos.z }
                .thenBy { it.blockPos.y },
        ) ?: base.takeIf { it.blockPos !in deferredDeposits }
    }

    private fun handIn(level: ServerLevel): Boolean {
        val base = Relay.teamBase(level, unit.summonedTeam) ?: return false
        val delivered = minerCargo
        repeat(minerCargo / MatchRules.MINER_ORES_PER_CYCLE) { base.produceCycle() }
        minerCargo = 0
        minerTicks = 0
        minerPile.clear()
        deferredOres.clear()
        miningOre = null
        depositPos = null
        if (delivered > 0) {
            shina.wallwarRebirth.tutorial.TutorialManager.onMinerDelivered(level, unit.summonedTeam, delivered)
        }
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
        const val MAX_ATTEMPTS = 3
        const val TARGET_RETRY_TICKS = 5 * MatchRules.TICKS_PER_SECOND
    }
}
