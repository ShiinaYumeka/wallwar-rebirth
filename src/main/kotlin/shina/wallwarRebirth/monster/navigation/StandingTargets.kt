package shina.wallwarRebirth.monster.navigation

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.pathfinder.Path
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.world.ArenaRuntime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

internal object StandingTargets {
    private const val MAX_STANDS = 12
    private val heightOffsets = intArrayOf(0, 1, -1, 2, -2, 3, -3)

    fun at(level: ServerLevel, mob: Mob, column: BlockPos): BlockPos? {
        for (offset in heightOffsets) {
            val feet = column.offset(0, offset, 0)
            if (canStand(level, mob, feet)) return feet
        }
        return null
    }

    fun canStand(level: ServerLevel, mob: Mob, feet: BlockPos): Boolean =
        standingPosition(level, mob, feet, partialFloor = false) != null

    private fun standingPosition(level: ServerLevel, mob: Mob, feet: BlockPos, partialFloor: Boolean): Vec3? {
        if (level.isOutsideBuildHeight(feet) || !loaded(level, feet)) return null
        val floor = feet.below()
        if (mob is SummonedUnit && ArenaRuntime.playerPlank(level, floor.x, floor.y, floor.z)) return null
        val stand = if (partialFloor) {
            val shape = level.getBlockState(floor).getCollisionShape(level, floor, CollisionContext.of(mob))
            val surface = shape.max(Direction.Axis.Y, 0.5, 0.5)
            if (!surface.isFinite() || surface <= 0.0) return null
            Vec3(feet.x + 0.5, floor.y + surface, feet.z + 0.5)
        } else {
            if (!level.loadedAndEntityCanStandOn(floor, mob)) return null
            Vec3.atBottomCenterOf(feet)
        }
        val actualFeet = BlockPos.containing(stand)
        if (level.isOutsideBuildHeight(actualFeet) || !level.getFluidState(actualFeet).isEmpty) return null
        val box = mob.boundingBox.move(stand.subtract(mob.position()))
        return stand.takeUnless { level.getBlockCollisions(mob, box).iterator().hasNext() }
    }

    fun loaded(level: ServerLevel, pos: BlockPos): Boolean =
        level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(pos.x), SectionPos.blockToSectionCoord(pos.z))

    fun interaction(
        level: ServerLevel,
        mob: Mob,
        parts: Collection<BlockPos>,
        reach: Double,
        excluded: BlockPos? = null,
        partialFloor: Boolean = false,
    ): Set<BlockPos> {
        val out = LinkedHashSet<BlockPos>()
        val radius = ceil(reach).toInt()
        val vertical = min(radius, 4)
        for (part in parts) {
            val center = Vec3.atCenterOf(part)
            for (offset in heightOffsets) {
                if (abs(offset) > vertical) continue
                for (step in 1..radius) {
                    for (direction in directions) {
                        val feet = part.offset(direction.first * step, offset, direction.second * step)
                        if (feet == excluded || feet in out) continue
                        if (!partialFloor && Vec3.atBottomCenterOf(feet).distanceToSqr(center) > reach * reach) continue
                        val stand = standingPosition(level, mob, feet, partialFloor) ?: continue
                        if (stand.distanceToSqr(center) <= reach * reach) out.add(feet)
                        if (out.size == MAX_STANDS) return out
                    }
                }
            }
        }
        return out
    }

    fun path(mob: Mob, stands: Set<BlockPos>): Path? =
        if (stands.isEmpty()) null else mob.navigation.createPath(stands, 0)

    fun approach(
        level: ServerLevel,
        mob: Mob,
        pos: BlockPos,
        reach: Double,
        excluded: BlockPos? = null,
        partialFloor: Boolean = false,
    ): Path? {
        val stands = interaction(level, mob, listOf(pos), reach, excluded, partialFloor)
        if (stands.isEmpty() && !partialFloor) return mob.navigation.createPath(pos, 1)
        return path(mob, stands)
    }

    fun nextStep(mob: Mob): Vec3? {
        val path = mob.navigation.path ?: return null
        if (path.isDone) return null
        return path.getNextEntityPos(mob)
    }

    private val directions = listOf(
        1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, -1 to 1, 1 to -1, -1 to -1,
    )
}
