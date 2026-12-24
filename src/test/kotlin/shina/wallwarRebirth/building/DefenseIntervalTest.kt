package shina.wallwarRebirth.building

import org.junit.jupiter.api.Test
import shina.wallwarRebirth.rules.MatchRules

class DefenseIntervalTest {
    @Test
    fun towerFiresAtEachTierIntervalWithAndWithoutReinforcement() {
        for ((reinforced, ticks) in listOf(false to listOf(30, 24, 20), true to listOf(18, 14, 12))) {
            for ((rank, expected) in ticks.withIndex()) {
                val interval = MatchRules.towerInterval(rank, reinforced)
                var age = 0
                for (tick in 1..expected * 2) {
                    val (next, fire) = IntervalGate.step(age, interval, hasTarget = true)
                    check(fire == (tick % expected == 0))
                    age = next
                }
            }
        }
    }
}
