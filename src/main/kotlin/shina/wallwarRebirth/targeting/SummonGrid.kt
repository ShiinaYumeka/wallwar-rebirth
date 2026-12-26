package shina.wallwarRebirth.targeting

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.world.phys.Vec3
import kotlin.math.floor

/** One index per level snapshot, shared by ground units, bees and defenses. */
internal class SummonGrid(private val all: List<ActorTarget>) {
    private val cells = Long2ObjectOpenHashMap<MutableList<ActorTarget>>()
    private var margin = 2.0

    init {
        for (actor in all) {
            val entity = actor.entity
            val box = entity.boundingBox
            // Include hitboxes crossing a cell edge and ordinary within-tick movement.
            margin = maxOf(margin, 1.0 + maxOf(box.xsize, box.zsize) * 0.5)
            val key = key(cell(entity.x), cell(entity.z))
            val bucket = cells.get(key) ?: ArrayList<ActorTarget>().also { cells.put(key, it) }
            bucket.add(actor)
        }
    }

    fun nearby(origin: Vec3, radius: Double): List<ActorTarget> {
        val reach = radius + margin
        val result = ArrayList<ActorTarget>()
        for (x in cell(origin.x - reach)..cell(origin.x + reach)) {
            for (z in cell(origin.z - reach)..cell(origin.z + reach)) {
                val bucket = cells.get(key(x, z)) ?: continue
                if (bucket.size == all.size) return all
                for (i in bucket.indices) result.add(bucket[i])
            }
        }
        return result
    }

    private fun cell(v: Double) = floor(v / 16.0).toInt()
    private fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
}
