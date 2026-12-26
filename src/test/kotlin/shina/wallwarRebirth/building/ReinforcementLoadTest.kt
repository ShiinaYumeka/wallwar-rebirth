package shina.wallwarRebirth.building

import org.junit.jupiter.api.Test

class ReinforcementLoadTest {
    @Test
    fun requiresSustainedLoadAndRecoversWithoutFlapping() {
        val load = ReinforcementLoad()
        repeat(2) { check(!load.sample(50_000_000) { true }) }
        check(!load.sample(42_000_000) { error("unnecessary entity scan") })
        repeat(2) { check(!load.sample(45_000_000) { true }) }
        check(load.sample(45_000_000) { true })
        check(load.sample(39_000_000) { true })
        check(!load.sample(35_000_000) { error("unnecessary entity scan") })
        check(!load.sample(50_000_000) { true })
    }

    @Test
    fun smallForcesNeverStallAndCasualtiesFreeTheQueue() {
        val load = ReinforcementLoad()
        repeat(5) { check(!load.sample(80_000_000) { false }) }
        repeat(3) { load.sample(50_000_000) { true } }
        check(!load.sample(55_000_000) { false })
        check(!load.sample(55_000_000) { true })
    }
}
