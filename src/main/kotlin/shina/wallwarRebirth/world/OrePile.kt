package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/** Keep the original x/z/y scan order for ties, independent of cache insertion order.
 * Safety checks can query mobs and towers, so skip candidates that cannot win and
 * only flood the selected pile. Rejected cells cannot join or connect two piles. */
internal object OrePile {
    private val order = compareBy<BlockPos>({ it.x }, { it.z }, { it.y })

    fun nearest(
        ores: Set<BlockPos>,
        from: Vec3,
        radiusSquared: Double = Double.POSITIVE_INFINITY,
        accept: (BlockPos) -> Boolean,
    ): List<BlockPos> {
        var best: BlockPos? = null
        var distance = radiusSquared
        for (p in ores) {
            val d = p.distToCenterSqr(from)
            if (d > distance || (d == distance && best != null && order.compare(p, best) >= 0)) continue
            if (accept(p)) {
                best = p
                distance = d
            }
        }
        val start = best ?: return emptyList()
        val pile = arrayListOf(start)
        val visited = hashSetOf(start)
        val cursor = BlockPos.MutableBlockPos()
        var head = 0
        while (head < pile.size) {
            val p = pile[head++]
            for (dx in -1..1) for (dz in -1..1) for (dy in -1..1) {
                cursor.set(p.x + dx, p.y + dy, p.z + dz)
                if (cursor !in ores || cursor in visited) continue
                val next = cursor.immutable()
                visited.add(next)
                if (next.distToCenterSqr(from) <= radiusSquared && accept(next)) pile.add(next)
            }
        }
        return pile
    }
}
