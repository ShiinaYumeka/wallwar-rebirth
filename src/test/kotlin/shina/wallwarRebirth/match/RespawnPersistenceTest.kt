package shina.wallwarRebirth.match

import net.minecraft.nbt.CompoundTag
import org.junit.jupiter.api.Test
import shina.wallwarRebirth.rules.MatchRules

class RespawnPersistenceTest {
    @Test
    fun restartPreservesOnlyRemainingTicks() {
        for (remaining in listOf(0, 1, 7, MatchRules.RESPAWN_TICKS / 2, MatchRules.RESPAWN_TICKS)) {
            val tag = CompoundTag()
            MatchPersistence.writeRespawn(tag, 85000 + remaining, 85000)
            check(MatchPersistence.restoredRespawnAt(tag, 3) == if (remaining == 0) 0 else 3 + remaining)
        }
    }

    @Test
    fun expiredAndLegacyDeadlinesAreBounded() {
        val tag = CompoundTag()
        check(MatchPersistence.restoredRespawnAt(tag, 2) == 0)
        tag.putInt("RespawnAt", 90000)
        check(MatchPersistence.restoredRespawnAt(tag, 2) == 2 + MatchRules.RESPAWN_TICKS)
        MatchPersistence.writeRespawn(tag, 19, 23)
        check(MatchPersistence.restoredRespawnAt(tag, 2) == 0)
    }
}
