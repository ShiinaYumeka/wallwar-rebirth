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
        for ((rank, cap) in listOf(2, 4, 6).withIndex()) {
            while (hive.snapshot().size < cap) {
                val count = hive.snapshot().size
                var elapsed = 0
                repeat(399) { elapsed = hive.advance(rank, elapsed) }
                check(hive.snapshot().size == count)
                check(hive.advance(rank, elapsed) == 0)
                check(hive.snapshot().size == count + 1)
            }
            repeat(400) { check(hive.advance(rank, 0) == 0) }
            check(hive.snapshot().size == cap)
        }
    }

    @Test
    fun modulesChangeRangeAndTimeWithoutReservingExtraSlots() {
        check(MatchRules.hiveRadius(false) == 16 && MatchRules.hiveRadius(true) == 24)
        val fast = MatchRules.hiveBroodTicks(true)
        check(fast == 240)
        val hive = HiveColony()
        var age = 0
        repeat(fast - 1) { age = hive.advance(0, age, fast, true) }
        check(hive.snapshot().size == 1)
        age = hive.advance(0, age, fast, true)
        check(age == 0 && hive.snapshot().size == 2)
        repeat(fast + 10) { age = hive.advance(0, age, fast, true) }
        check(age == fast && hive.snapshot().size == 2)
        check(hive.advance(0, age, fast, false) == 0)
        val loss = HiveColony(listOf(0))
        check(loss.advance(0, age, fast, true) == 0 && loss.snapshot().size == 2)
    }

    @Test
    fun highLoadKeepsStaggeredOverflowTimersButDoesNotBlockDefense() {
        val interval = MatchRules.hiveBroodTicks(true)
        for (start in listOf(0, 37, interval - 1, interval)) {
            val hive = HiveColony(listOf(0, MatchRules.HIVE_RECOVERY_TICKS))
            var age = start
            repeat(1200) { age = hive.advance(0, age, interval, diffuse = true, pauseOverflow = true) }
            check(age == start)
            check(hive.snapshot().contentEquals(intArrayOf(0, 0)))
            check(hive.advance(0, age, interval, diffuse = true) == minOf(interval, start + 1))
        }
        val depleted = HiveColony(listOf(0))
        check(depleted.advance(0, interval - 1, interval, diffuse = true, pauseOverflow = true) == 0)
        check(depleted.snapshot().size == 2)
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
        repeat(119) { elapsed = restored.advance(1, elapsed) }
        check(restored.snapshot().isEmpty())
        check(restored.advance(1, elapsed) == 0)
        check(restored.snapshot().contentEquals(intArrayOf(0)))
    }

    @Test
    fun compactHivesUseOneColumnWithTeamFoundation() {
        for (tier in 1..3) {
            val path = "/data/wallwar-rebirth/structure/building/hive/level_$tier.nbt"
            val tag = requireNotNull(javaClass.getResourceAsStream(path)).use {
                NbtIo.readCompressed(it, NbtAccounter.unlimitedHeap())
            }
            val blocks = tag.getListOrEmpty("blocks")
            check(blocks.size == 2)
            val palette = tag.getListOrEmpty("palette")
            for (y in 0..1) {
                val block = blocks.getCompoundOrEmpty(y)
                val pos = block.getListOrEmpty("pos")
                check((0..2).map { pos.getIntOr(it, -1) } == listOf(0, y, 0))
                val name = palette.getCompoundOrEmpty(block.getIntOr("state", -1)).getStringOr("Name", "")
                check(if (y == 1) name == "minecraft:bee_nest" else name.startsWith("minecraft:white_"))
            }
        }
    }

    @Test
    fun originalTemplatesRemainAvailable() {
        for (tier in 1..3) {
            val path = "/data/wallwar-rebirth/structure/building/hive_legacy/level_$tier.nbt"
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
