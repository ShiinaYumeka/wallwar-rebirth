package shina.wallwarRebirth.building

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.ModMonsters
import net.minecraft.server.level.ServerLevel
import java.util.WeakHashMap

/** Server-thread limits. A busy swarm cannot spend the ground units' path budget. */
internal class HiveBudget {
    private var tick = Long.MIN_VALUE
    private var launches = 0
    private var searches = 0

    fun at(time: Long): HiveBudget {
        if (tick != time) {
            tick = time
            launches = 0
            searches = 0
        }
        return this
    }

    val canLaunch: Boolean get() = pending.isEmpty() && launches < MAX_LAUNCHES

    fun launch(): Boolean {
        if (!canLaunch) return false
        launches++
        return true
    }

    fun search(): Boolean {
        if (searches >= 2) return false
        searches++
        return true
    }

    // Large simultaneous losses share the same per-world spawn budget as normal
    // launches. Store only positions and team names, never removed core entities.
    private class Burst(val pos: BlockPos, val team: String, val hiveLevel: Int, var count: Int)
    private val pending = ArrayDeque<Burst>()

    fun release(level: ServerLevel, pos: BlockPos, team: String, hiveLevel: Int, count: Int) {
        pending.addLast(Burst(pos, team, hiveLevel, count))
        flush(level)
    }

    private fun flush(level: ServerLevel) {
        while (pending.isNotEmpty() && launches < MAX_LAUNCHES) {
            val burst = pending.first()
            if (Match.frozen(level) || Ports.buildingRules.isFrozen(level, burst.pos)) {
                pending.removeFirst()
                continue
            }
            val bee = HiveBee(ModMonsters.HIVE_BEE, level)
            bee.depart(burst.team, burst.hiveLevel)
            val start = Vec3.atBottomCenterOf(burst.pos)
            bee.setPos(if (level.noCollision(bee.type.dimensions.makeBoundingBox(start))) start else start.add(0.0, 1.0, 0.0))
            val angle = burst.count * 2.399963
            bee.setDeltaMovement(kotlin.math.cos(angle) * 0.32, 0.23, kotlin.math.sin(angle) * 0.32)
            launches++
            // An unloaded arena must not block launches in other arenas.
            if (!level.addFreshEntity(bee) || --burst.count == 0) pending.removeFirst()
        }
    }

    companion object {
        private const val MAX_LAUNCHES = 4

        fun init() {
            ServerTickEvents.END_WORLD_TICK.register { level ->
                worlds[level]?.at(level.gameTime)?.flush(level)
            }
        }

        private val worlds = WeakHashMap<ServerLevel, HiveBudget>()
        fun forLevel(level: ServerLevel): HiveBudget =
            worlds.getOrPut(level, ::HiveBudget).at(level.gameTime)
    }
}
