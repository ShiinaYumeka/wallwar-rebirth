package shina.wallwarRebirth.building

import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object DefenseFormation {
    private const val PARTICLE_INTERVAL = 10
    private const val RADIUS = 1.05
    private val ring = List(12) { index ->
        val angle = 2.0 * PI * index / 12
        Vec3(RADIUS * cos(angle), 0.85, RADIUS * sin(angle))
    }

    fun supports(buildingId: String): Boolean = buildingId == Buildings.TOWER.id || buildingId == Buildings.TESLA.id

    fun activate(player: ServerPlayer): Int {
        val level = player.level()
        val team = player.team?.name ?: return 0
        if (team.isEmpty() || !Match.isArena(level)) return 0
        val radius = MatchRules.LORD_FORMATION_RADIUS
        val expires = level.gameTime + MatchRules.LORD_FORMATION_TICKS
        var count = 0
        for (site in SiteCores.inLevel(level)) {
            if (site.team != team || site.health <= 0 || !supports(site.buildingId)) continue
            if (player.distanceToSqr(Vec3.atCenterOf(site.blockPos)) > radius * radius) continue
            site.defenseFormationUntil = maxOf(site.defenseFormationUntil, expires)
            site.setChanged()
            particles(site, level)
            count++
        }
        return count
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (!site.canBeTargetedBySummons(level.gameTime) &&
            (site.age + site.blockPos.hashCode()) % PARTICLE_INTERVAL == 0
        ) particles(site, level)
    }

    private fun particles(site: SiteCoreBlockEntity, level: ServerLevel) {
        val base = Vec3.atBottomCenterOf(site.blockPos)
        for (offset in ring) {
            val point = base.add(offset)
            level.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0)
        }
    }
}
