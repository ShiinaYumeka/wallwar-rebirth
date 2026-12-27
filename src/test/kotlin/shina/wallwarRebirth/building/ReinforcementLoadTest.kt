package shina.wallwarRebirth.building

import org.junit.jupiter.api.Test

class ReinforcementLoadTest {
    @Test
    fun requiresSustainedLoadAndRecoversWithoutFlapping() {
        val load = ReinforcementLoad()
        repeat(2) { check(!load.sample(50_000_000) { 200 }) }
        check(!load.sample(42_000_000) { 200 })
        repeat(2) { check(!load.sample(45_000_000) { 200 }) }
        check(load.sample(45_000_000) { 200 })
        check(load.sample(39_000_000) { 200 })
        check(!load.sample(35_000_000) { 200 })
        check(!load.sample(50_000_000) { 200 })
    }

    @Test
    fun reservesTimeForMeleeAndReleasesWhenTheArmyShrinks() {
        val load = ReinforcementLoad()
        repeat(4) { check(!load.sample(10_000_000) { error("unnecessary entity scan") }) }
        repeat(2) { check(!load.sample(23_000_000) { 500 }) }
        check(load.sample(23_000_000) { 500 })
        check(load.sample(19_000_000) { 500 })
        check(!load.sample(19_000_000) { 400 })
        repeat(3) { check(!load.sample(14_000_000) { 1500 }) }
        repeat(2) { check(!load.sample(15_000_000) { 750 }) }
        check(load.sample(15_000_000) { 750 })
        check(load.sample(12_000_000) { 750 })
        check(!load.sample(11_900_000) { error("unnecessary entity scan") })
    }

    @Test
    fun smallForcesNeverStallAndCasualtiesFreeTheQueue() {
        val load = ReinforcementLoad()
        repeat(5) { check(!load.sample(80_000_000) { 199 }) }
        repeat(3) { load.sample(50_000_000) { 200 } }
        check(!load.sample(55_000_000) { 199 })
        check(!load.sample(55_000_000) { 200 })
    }
}
