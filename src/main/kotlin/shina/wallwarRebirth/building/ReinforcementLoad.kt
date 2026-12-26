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

    internal fun sample(averageNanos: Long, crowded: () -> Boolean): Boolean {
        val threshold = if (paused) 36_000_000L else 45_000_000L
        if (averageNanos < threshold || !crowded()) {
            busySeconds = 0
            paused = false
        } else if (!paused) {
            paused = ++busySeconds >= 3
        }
        return paused
    }

    // Once per second during production. Count only in slow ticks and stop early.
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
                if ((entity is HiveBee || entity is SummonedUnit) && entity.isAlive && ++count >= 200) return@sample true
            }
            false
        }
    }

    companion object {
        private val worlds = WeakHashMap<ServerLevel, ReinforcementLoad>()

        fun paused(level: ServerLevel): Boolean =
            Match.isArena(level) && worlds.getOrPut(level, ::ReinforcementLoad).check(level)
    }
}
