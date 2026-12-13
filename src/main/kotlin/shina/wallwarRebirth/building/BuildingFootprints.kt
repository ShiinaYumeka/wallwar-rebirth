package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel

object BuildingFootprints {
    fun cells(definition: BuildingDefinition, origin: BlockPos, facing: Direction): Set<BlockPos> = when (definition.footprint) {
        Footprint.SQUARE_1 -> setOf(origin)
        Footprint.SQUARE_3 -> {
            val cells = HashSet<BlockPos>()
            for (dx in -1..1) {
                for (dz in -1..1) cells.add(origin.offset(dx, 0, dz))
            }
            cells
        }
        Footprint.WALL_9 -> {
            val alongX = facing.axis == Direction.Axis.Z
            val cells = HashSet<BlockPos>()
            for (index in -4..4) {
                cells.add(if (alongX) origin.offset(index, 0, 0) else origin.offset(0, 0, index))
            }
            cells
        }
        Footprint.SQUARE_7 -> square(origin, 3)
        Footprint.SQUARE_9 -> square(origin, 4)
        Footprint.SQUARE_5 -> square(origin, 2)
        Footprint.RECT_11_9 -> {
            val alongX = facing.axis == Direction.Axis.Z
            val rx = if (alongX) 5 else 4
            val rz = if (alongX) 4 else 5
            val cells = HashSet<BlockPos>()
            for (dx in -rx..rx) {
                for (dz in -rz..rz) cells.add(origin.offset(dx, 0, dz))
            }
            cells
        }
    }

    fun rejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        facing: Direction,
    ): String? {
        val cells = cells(definition, origin, facing)
        for (core in SiteCores.all()) {
            if (core.level !== level || core.blockPos == origin || core.buildingId.isEmpty()) continue
            val other = Buildings.byId(core.buildingId) ?: continue
            val theirs = cells(other, core.blockPos, core.facingDirection())
            if (cells.any { it in theirs }) return "占地和另一座建筑重叠"
        }
        return null
    }

    fun inside(definition: BuildingDefinition, x: Int, z: Int): Boolean = when (definition.footprint) {
        Footprint.SQUARE_7 -> x in -3..3 && z in -3..3
        Footprint.SQUARE_9 -> x in -4..4 && z in -4..4
        Footprint.SQUARE_5 -> x in -2..2 && z in -2..2
        Footprint.SQUARE_1 -> x == 0 && z == 0
        Footprint.SQUARE_3 -> x in -1..1 && z in -1..1
        Footprint.WALL_9 -> (z == 0 && x in -4..4) || (x == 0 && z in -4..4)
        Footprint.RECT_11_9 -> (x in -5..5 && z in -4..4) || (x in -4..4 && z in -5..5)
    }

    private fun square(origin: BlockPos, radius: Int): Set<BlockPos> {
        val cells = HashSet<BlockPos>()
        for (dx in -radius..radius) {
            for (dz in -radius..radius) cells.add(origin.offset(dx, 0, dz))
        }
        return cells
    }
}
