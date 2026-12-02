package shina.wallwarRebirth.monster.navigation

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import java.util.UUID

/** Runs explicit summon path searches on the server thread, after the entities choose their actions. */
internal object SummonPathBudget {
    private const val SEARCHES_PER_TICK = 2
    private const val NANOS_BEFORE_SECOND_SEARCH = 2_000_000L

    private data class Request(
        val mob: Mob,
        val owner: Any,
        val tick: Int,
        val urgent: Boolean,
        val search: () -> Unit,
    )

    private class Queue {
        val requests = LinkedHashMap<UUID, Request>()
        val paused = HashSet<UUID>()
        var preferUrgent = true
    }

    private val queues = HashMap<ServerLevel, Queue>()

    fun init() {
        ServerTickEvents.END_WORLD_TICK.register(::run)
        ServerWorldEvents.UNLOAD.register { _, level -> queues.remove(level) }
    }

    fun request(mob: Mob, owner: Any, urgent: Boolean = false, search: () -> Unit) {
        val level = mob.level() as? ServerLevel ?: return
        val queue = queues.getOrPut(level, ::Queue)
        if (mob.uuid in queue.paused) return
        queue.requests[mob.uuid] = Request(mob, owner, level.server.tickCount, urgent, search)
    }

    fun cancel(mob: Mob, owner: Any) {
        val requests = queues[mob.level()]?.requests ?: return
        if (requests[mob.uuid]?.owner === owner) requests.remove(mob.uuid)
    }

    fun pause(mob: Mob) {
        val level = mob.level() as? ServerLevel ?: return
        val queue = queues.getOrPut(level, ::Queue)
        queue.requests.remove(mob.uuid)
        queue.paused.add(mob.uuid)
    }

    private fun run(level: ServerLevel) {
        val queue = queues[level] ?: return
        queue.paused.clear()
        val tick = level.server.tickCount
        queue.requests.values.removeIf { it.tick != tick || !it.mob.isAlive || it.mob.level() !== level }
        val start = System.nanoTime()
        repeat(SEARCHES_PER_TICK) { index ->
            if (index > 0 && System.nanoTime() - start >= NANOS_BEFORE_SECOND_SEARCH) return
            val entry = queue.requests.entries.firstOrNull { it.value.urgent == queue.preferUrgent }
                ?: queue.requests.entries.firstOrNull()
                ?: return
            val request = queue.requests.remove(entry.key) ?: return
            queue.preferUrgent = !request.urgent
            request.search()
        }
    }
}
