package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import kotlin.math.abs

object BuildingFootprints {
    private fun Footprint.rx(facing: Direction) = if (facing.axis == Direction.Axis.Z) halfWidth else halfDepth
    private fun Footprint.rz(facing: Direction) = if (facing.axis == Direction.Axis.Z) halfDepth else halfWidth

    fun cells(definition: BuildingDefinition, origin: BlockPos, facing: Direction): Set<BlockPos> =
        cells(definition.footprint, origin, facing)

    internal fun cells(shape: Footprint, origin: BlockPos, facing: Direction): Set<BlockPos> {
        if (shape == Footprint.SQUARE_1) return setOf(origin)
        val rx = shape.rx(facing)
        val rz = shape.rz(facing)
        val cells = HashSet<BlockPos>()
        for (dx in -rx..rx) for (dz in -rz..rz) cells.add(origin.offset(dx, 0, dz))
        return cells
    }

    // Distance between block centers, including elevation. Do not allocate a
    // set of up to 99 blocks for every existing building on a placement check.
    internal fun distanceSq(shape: Footprint, core: BlockPos, facing: Direction, target: BlockPos): Double {
        val dx = (abs(core.x - target.x) - shape.rx(facing)).coerceAtLeast(0).toDouble()
        val dz = (abs(core.z - target.z) - shape.rz(facing)).coerceAtLeast(0).toDouble()
        val dy = (core.y - target.y).toDouble()
        return dx * dx + dy * dy + dz * dz
    }

    fun rejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        facing: Direction,
    ): String? {
        for (core in SiteCores.inLevel(level)) {
            val pos = core.blockPos
            if (pos == origin || core.buildingId.isEmpty()) continue
            val other = Buildings.byId(core.buildingId)?.footprint ?: continue
            if (overlaps(definition.footprint, origin, facing, other, pos, core.facingDirection())) {
                return "占地和另一座建筑重叠"
            }
        }
        return null
    }

    // Core height varies by template. The reserved footprint is horizontal.
    internal fun overlaps(
        a: Footprint, origin: BlockPos, facing: Direction,
        b: Footprint, pos: BlockPos, direction: Direction,
    ): Boolean =
        abs(pos.x - origin.x) <= a.rx(facing) + b.rx(direction) &&
            abs(pos.z - origin.z) <= a.rz(facing) + b.rz(direction)

    fun inside(definition: BuildingDefinition, x: Int, z: Int): Boolean = with(definition.footprint) {
        (abs(x) <= halfWidth && abs(z) <= halfDepth) || (abs(x) <= halfDepth && abs(z) <= halfWidth)
    }
}
