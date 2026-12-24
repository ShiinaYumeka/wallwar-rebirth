package shina.wallwarRebirth.building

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

    val canLaunch: Boolean get() = launches < 4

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

    companion object {
        private val worlds = WeakHashMap<ServerLevel, HiveBudget>()
        fun forLevel(level: ServerLevel): HiveBudget =
            worlds.getOrPut(level, ::HiveBudget).at(level.gameTime)
    }
}
