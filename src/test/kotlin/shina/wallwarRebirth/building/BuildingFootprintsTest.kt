package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import org.junit.jupiter.api.Test

class BuildingFootprintsTest {
    @Test
    fun rotatedDistanceMatchesEnumeratingEveryCell() {
        val core = BlockPos(-8, 72, 4)
        val counts = listOf(49, 81, 25, 9, 1, 9, 99)
        for (shape in Footprint.entries) for (facing in Direction.Plane.HORIZONTAL) {
            val cells = BuildingFootprints.cells(shape, core, facing)
            check(cells.size == counts[shape.ordinal])
            for (dx in -21..21 step 3) for (dz in -21..21 step 3) for (dy in listOf(-6, 0, 1)) {
                val target = core.offset(dx, dy, dz)
                check(BuildingFootprints.distanceSq(shape, core, facing, target) == cells.minOf { it.distSqr(target) })
            }
        }
    }
}
