package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos

/** Topology for one match. Closed decks are absent, permanent causeways stay connected. */
internal class ArenaNavigation(val layout: ArenaLayout) {
    private val routes = HashMap<Pair<Int, Int>, Pair<BlockPos, BlockPos>>()
    private val decks = HashMap<BlockPos, BridgeSpan>()

    fun update(open: List<BridgeSpan>) {
        layout.terrainRoutes?.updateBridges(open)
        routes.clear()
        decks.clear()
        if (!layout.ocean) return
        val spans = open + layout.fixedBridges
        for (span in spans) for (p in span.deck) decks[p.atY(0)] = span
        val links = spans.flatMap { listOf(it.from to it.to, it.to to it.from) }
        fun id(p: BlockPos) = layout.island(p.x, p.z)
        for (goal in links.map { id(it.first) }.distinct()) {
            val queue = ArrayDeque(listOf(goal))
            val seen = mutableSetOf(goal)
            while (queue.isNotEmpty()) {
                val at = queue.removeFirst()
                for ((a, b) in links) if (id(b) == at && seen.add(id(a))) {
                    routes[id(a) to goal] = a to b
                    queue.add(id(a))
                }
            }
        }
    }

    // Bridge tiles have island ID zero. Resolve them through a bank instead of treating
    // every unit or building standing on a deck as reachable from all islands.
    private fun deck(p: BlockPos) = decks[p.atY(0)]
    private fun island(p: BlockPos): Int {
        val bank = deck(p)?.from ?: p
        return layout.island(bank.x, bank.z)
    }

    fun reachable(source: BlockPos, goal: BlockPos): Boolean {
        layout.terrainRoutes?.let { return it.reachable(source, goal) }
        if (!layout.ocean) return true
        val start = island(source)
        val dest = island(goal)
        return start != 0 && dest != 0 && (start == dest || routes.containsKey(start to dest))
    }

    fun repairHead(span: BridgeSpan, source: BlockPos): BlockPos =
        span.heads.filter { reachable(source, it) }.ifEmpty { span.heads }.minBy { it.distSqr(source) }

    fun waypoint(source: BlockPos, goal: BlockPos): BlockPos? {
        layout.terrainRoutes?.let { return it.waypoint(source, goal) }
        if (!layout.ocean || !reachable(source, goal)) return null
        val sourceBridge = deck(source)
        val targetBridge = deck(goal)
        if (sourceBridge != null && sourceBridge == targetBridge) return null
        var start = island(source)
        val dest = targetBridge?.heads?.minBy { it.distSqr(source) }?.let(::island) ?: island(goal)
        if (sourceBridge != null) {
            val forward = routes[start to dest]?.first == sourceBridge.from
            val exit = if (forward) sourceBridge.to else sourceBridge.from
            // A path with reach 1 can finish on the last deck tile. Hand off to
            // the next island before then, including on the outer lanes.
            val remaining = if (sourceBridge.dx != 0) kotlin.math.abs(source.x - exit.x)
                else kotlin.math.abs(source.z - exit.z)
            if (remaining > 3) return exit.above()
            start = island(exit)
        }
        val (near, far) = routes[start to dest] ?: return null
        return (if (source.distSqr(near) > 16.0) near else far).above()
    }
}
