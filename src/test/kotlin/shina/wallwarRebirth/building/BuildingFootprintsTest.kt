package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import org.junit.jupiter.api.Test

class BuildingFootprintsTest {
    @Test
    fun scarecrowAndTowerReserveColumnsAtDifferentCoreHeights() {
        val core = BlockPos(0, 72, 0)
        fun overlaps(dx: Int) = BuildingFootprints.overlaps(
            Footprint.SQUARE_5, core, Direction.NORTH,
            Footprint.SQUARE_1, core.offset(dx, -1, 0), Direction.SOUTH,
        )
        check(overlaps(2))
        check(!overlaps(3))
    }

    @Test
    fun wallRotationChangesReservedAxisButNotElevation() {
        val origin = BlockPos.ZERO
        for (facing in Direction.Plane.HORIZONTAL) {
            val cells = BuildingFootprints.cells(Footprint.WALL_9, origin, facing)
            for (x in -5..5) for (z in -5..5) {
                val tower = BlockPos(x, 3, z)
                val overlap = BuildingFootprints.overlaps(
                    Footprint.WALL_9, origin, facing, Footprint.SQUARE_1, tower, Direction.NORTH,
                )
                check(overlap == (tower.below(3) in cells))
            }
        }
    }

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
