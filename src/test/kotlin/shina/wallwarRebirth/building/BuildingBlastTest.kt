package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Test
import shina.wallwarRebirth.rules.MatchRules

class BuildingBlastTest {
    @Test
    fun blastTouchesFacesAndCornersWithoutFillingEmptySpace() {
        val center = Vec3(0.0, 64.0, 0.0)
        check(BuildingBlast.hit(center, 9.0, BlockPos(-4, 64, 0)))
        check(BuildingBlast.hit(center, 9.0, BlockPos(0, 67, 0)))
        check(BuildingBlast.hit(center, 9.0, BlockPos(1, 66, 2)))
        check(!BuildingBlast.hit(center, 9.0, BlockPos(2, 66, 2)))
        check(!BuildingBlast.hit(center, 9.0, BlockPos(0, 59, 0)))
    }

    @Test
    fun blastBoundsFollowChangesToPartsIncludingFoundations() {
        val core = BlockPos(5, 64, -7)
        val parts = SiteParts(core)
        val roof = core.above(4)
        val base = core.below(2)
        check(parts.encloses(core) && !parts.encloses(roof))
        parts.addAll(listOf(roof, base))
        check(parts.encloses(roof) && parts.encloses(base))
        check(core.above() !in parts)
        check(parts.bounds.distanceToSqr(Vec3(5.5, 72.0, -6.5)) == 9.0)
        parts[0] = core.east(2)
        check(!parts.encloses(roof) && parts.encloses(core.east(2)))
        parts.remove(base)
        check(!parts.encloses(base))
        parts.clear()
        check(!parts.encloses(core.east()) && parts.encloses(core))
    }

    @Test
    fun cannonRebalanceKeepsGuidedAndHandThrownDamage() {
        val shots = MatchRules.CANNON_CENTER_DAMAGE
        check(shots == listOf(10.0, 20.0, 30.0))
        check(MatchRules.CANNON_INTERVAL == 9 * MatchRules.TICKS_PER_SECOND)
        check(MatchRules.CANNON_BUILDING_FRACTION == 0.25)
        check(shots.map(MatchRules::blastDamage) == listOf(3, 5, 8))
        check(shots.map { MatchRules.blastDamage(it * MatchRules.CANNON_MANNED_DAMAGE_SCALE) } == listOf(3, 6, 9))
        check(MatchRules.GUIDED_CANNON_CENTER_DAMAGE == 120.0)
        check(MatchRules.blastDamage(MatchRules.GUIDED_CANNON_CENTER_DAMAGE) == 30)
        check(MatchRules.SHOP_TNT_CENTER_DAMAGE == 30.0)
        check(MatchRules.blastDamage(MatchRules.SHOP_TNT_CENTER_DAMAGE) == 8)
    }
}
