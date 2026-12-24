package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Test

class OrePileTest {
    @Test
    fun nearestUsesScanOrderAndCannotCrossRejectedCells() {
        val start = BlockPos(-2, 64, 0)
        val other = BlockPos(2, 64, 0)
        val upper = start.above()
        val diagonal = upper.offset(-1, 1, 1)
        val blocked = start.east()
        val hidden = blocked.east()
        val from = Vec3.atCenterOf(hidden)
        val ores = linkedSetOf(other, hidden, blocked, diagonal, upper, start)
        val pile = OrePile.nearest(ores, from) { it != blocked && it != hidden }
        check(pile == listOf(start, upper, diagonal))
        check(OrePile.nearest(ores, from) { false }.isEmpty())
        check(OrePile.nearest(emptySet(), from) { error("no candidates") }.isEmpty())
    }

    @Test
    fun distantDepositsDoNotTriggerWorldQueries() {
        val start = BlockPos(0, 64, 0)
        val ores = linkedSetOf(start, start.above())
        for (x in 4..100) for (z in 4..100) ores.add(BlockPos(x, 64, z))
        var checks = 0
        val pile = OrePile.nearest(ores, Vec3.atCenterOf(start)) { checks++; true }
        check(pile == listOf(start, start.above()))
        check(checks == 2)
    }

    @Test
    fun anchorRadiusLimitsBothSeedAndConnectedNeighbors() {
        val edge = BlockPos(40, 0, 0)
        val outside = edge.east()
        val ores = setOf(outside, edge)
        val from = Vec3.atCenterOf(BlockPos.ZERO)
        val pile = OrePile.nearest(ores, from, 1600.0) { check(it == edge); true }
        check(pile == listOf(edge))
        check(OrePile.nearest(ores, from, 1599.0) { error("outside anchor") }.isEmpty())
    }

    @Test
    fun rejectedOreCannotConnectSeparatePiles() {
        val start = BlockPos(0, 0, 0)
        val bridge = start.east()
        val other = bridge.east()
        val ores = setOf(other, start, bridge)
        check(OrePile.nearest(ores, Vec3.atCenterOf(start)) { it != bridge } == listOf(start))
        check(OrePile.nearest(ores, Vec3.atCenterOf(other)) { true } == listOf(other, bridge, start))
    }
}
