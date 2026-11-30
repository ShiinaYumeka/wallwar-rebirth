package shina.wallwarRebirth.monster.ai

import net.minecraft.server.level.ServerLevel
import shina.wallwarRebirth.monster.SummonedMiner

object MinerZombieAi {
    fun tick(mob: SummonedMiner, level: ServerLevel) {
        mob.mind.tickMinerWork(level)
    }
}
