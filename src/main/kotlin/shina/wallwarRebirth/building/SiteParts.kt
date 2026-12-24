package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB

/** Includes the core in the bounds, but only real template parts in the list.
 * Rebuild lazily after placement, upgrades, crop changes or loading a save. */
internal class SiteParts(private val core: BlockPos) : AbstractMutableList<BlockPos>() {
    private val positions = ArrayList<BlockPos>()
    private var cached: AABB? = null
    internal val bounds: AABB get() = cached ?: boundsOf(core, positions).also { cached = it }

    override val size get() = positions.size
    override fun get(index: Int) = positions[index]
    override fun add(index: Int, element: BlockPos) {
        positions.add(index, element.immutable())
        cached = null
        modCount++
    }

    override fun set(index: Int, element: BlockPos): BlockPos {
        cached = null
        return positions.set(index, element.immutable())
    }

    override fun removeAt(index: Int): BlockPos {
        cached = null
        modCount++
        return positions.removeAt(index)
    }

    override fun clear() {
        positions.clear()
        cached = null
        modCount++
    }

    internal fun encloses(pos: BlockPos) =
        bounds.contains(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())

    override fun contains(element: BlockPos) = encloses(element) && positions.contains(element)

    internal companion object {
        fun boundsOf(origin: BlockPos, blocks: List<BlockPos>): AABB {
            var minX = origin.x
            var minY = origin.y
            var minZ = origin.z
            var maxX = minX
            var maxY = minY
            var maxZ = minZ
            for (part in blocks) {
                minX = minOf(minX, part.x)
                minY = minOf(minY, part.y)
                minZ = minOf(minZ, part.z)
                maxX = maxOf(maxX, part.x)
                maxY = maxOf(maxY, part.y)
                maxZ = maxOf(maxZ, part.z)
            }
            return AABB(minX.toDouble(), minY.toDouble(), minZ.toDouble(), maxX + 1.0, maxY + 1.0, maxZ + 1.0)
        }
    }
}
