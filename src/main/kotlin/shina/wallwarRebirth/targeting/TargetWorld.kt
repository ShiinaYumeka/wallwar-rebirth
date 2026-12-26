package shina.wallwarRebirth.targeting

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/** Lists candidates. It does not shoot, path, or apply damage. */
interface TargetWorld {
    fun players(level: ServerLevel): List<ActorTarget>
    fun summons(level: ServerLevel): List<ActorTarget>
    /** Broad phase only. The caller still checks exact distance, team and liveness. */
    fun nearbySummons(level: ServerLevel, origin: Vec3, radius: Double): List<ActorTarget> = summons(level)
    fun cores(level: ServerLevel): List<CoreTarget>
}
