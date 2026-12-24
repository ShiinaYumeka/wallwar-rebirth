package shina.wallwarRebirth.building

import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import org.junit.jupiter.api.Test
import shina.wallwarRebirth.rules.MatchRules

class HiveColonyTest {
    @Test
    fun trafficCapsAreIndependentAndResetOnTickBoundaries() {
        val budget = HiveBudget()
        repeat(3) { tick ->
            val time = tick.toLong()
            repeat(2) { check(budget.at(time).search()) }
            check(!budget.at(time).search())
            repeat(4) { check(budget.at(time).launch()) }
            check(!budget.at(time).launch())
            check(!budget.at(time).search())
        }
    }

    @Test
    fun hatchAtEachTierAndStopAtCapacity() {
        val hive = HiveColony()
        check(hive.snapshot().contentEquals(intArrayOf(0)))
        for ((rank, seconds) in listOf(18, 15, 12).withIndex()) {
            var elapsed = 0
            repeat(seconds * MatchRules.TICKS_PER_SECOND - 1) { elapsed = hive.advance(rank, elapsed) }
            check(hive.snapshot().size == rank + 1)
            check(hive.advance(rank, elapsed) == 0)
            repeat(400) { check(hive.advance(rank, 0) == 0) }
            check(hive.snapshot().size == rank + 2)
        }
    }

    @Test
    fun restingBeesHoldSlotsAndResumeAfterReload() {
        val hive = HiveColony(listOf(0, MatchRules.HIVE_RECOVERY_TICKS))
        repeat(100) { check(hive.advance(0, 0) == 0) }
        val restored = HiveColony(hive.snapshot().toList())
        repeat(59) { check(restored.advance(0, 0) == 0) }
        check(restored.snapshot().contentEquals(intArrayOf(0, 1)))
        restored.advance(0, 0)
        check(restored.snapshot().contentEquals(intArrayOf(0, 0)))
    }

    @Test
    fun depletedHiveHasNoFreeBeeOnReloadOrUpgrade() {
        val hive = HiveColony(emptyList())
        var elapsed = 0
        repeat(280) { elapsed = hive.advance(0, elapsed) }
        val restored = HiveColony(hive.snapshot().toList())
        repeat(19) { elapsed = restored.advance(1, elapsed) }
        check(restored.snapshot().isEmpty())
        check(restored.advance(1, elapsed) == 0)
        check(restored.snapshot().contentEquals(intArrayOf(0)))
    }

    @Test
    fun allTemplatesFitAndKeepFourExitsClear() {
        for (tier in 1..3) {
            val path = "/data/wallwar-rebirth/structure/building/hive/level_$tier.nbt"
            val nbt = requireNotNull(javaClass.getResourceAsStream(path)).use {
                NbtIo.readCompressed(it, NbtAccounter.unlimitedHeap())
            }
            val blocks = nbt.getListOrEmpty("blocks")
            check(blocks.isNotEmpty())
            for (i in blocks.indices) {
                val pos = blocks.getCompoundOrEmpty(i).getListOrEmpty("pos")
                val (x, y, z) = (0..2).map { pos.getIntOr(it, -1) }
                check(x in 0..4 && z in 0..4 && y >= 0)
                if (y == 1) check(x to z !in setOf(2 to 0, 0 to 2, 2 to 4, 4 to 2))
            }
        }
    }
}
