package shina.wallwarRebirth.building

import net.minecraft.server.level.ServerLevel
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.SummonedUnit
import java.util.WeakHashMap

/** Back pressure for automatic reinforcements only. Never despawn existing troops. */
internal class ReinforcementLoad {
    private var lastSample: Int? = null
    private var busySeconds = 0
    private var paused = false

    // An isolated army costs much less than the same army in melee. At 500
    // units reserve half the tick for contact, increasing to 2/3 at 750+.
    internal fun sample(averageNanos: Long, population: () -> Int): Boolean {
        val threshold = if (paused) RESUME_NS else PAUSE_NS
        val count = if (averageNanos < threshold / 3) 0 else population()
        val pressure = averageNanos * count.coerceIn(250, 750) / 250
        if (count < 200 || pressure < threshold) {
            busySeconds = 0
            paused = false
        } else if (!paused) {
            paused = ++busySeconds >= 3
        }
        return paused
    }

    // Once per 20 game ticks, even if all producers have stopped. Count only in slow ticks and stop early.
    private fun check(level: ServerLevel): Boolean {
        val now = level.server.tickCount
        lastSample?.let {
            if (now - it in 0..19) return paused
            if (now - it > 40) busySeconds = 0
        }
        lastSample = now
        return sample(level.server.averageTickTimeNanos) {
            var count = 0
            for (entity in level.allEntities) {
                if ((entity is HiveBee || entity is SummonedUnit) && entity.isAlive && ++count >= 750) break
            }
            count
        }
    }

    companion object {
        private const val PAUSE_NS = 45_000_000L
        private const val RESUME_NS = 36_000_000L
        private val worlds = WeakHashMap<ServerLevel, ReinforcementLoad>()

        // Keep sampling after the last producer is disabled, so a pause can clear.
        fun tick(level: ServerLevel) {
            val load = worlds[level] ?: return
            if (Match.isFighting(level)) load.check(level) else worlds.remove(level)
        }

        fun paused(level: ServerLevel): Boolean =
            Match.isArena(level) && worlds.getOrPut(level, ::ReinforcementLoad).check(level)
    }
}
