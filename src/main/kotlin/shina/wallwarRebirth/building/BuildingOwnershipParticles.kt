package shina.wallwarRebirth.building

import net.minecraft.core.SectionPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.Classes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object BuildingOwnershipParticles {
    private const val REFRESH_TICKS = 10L
    private const val NEIGHBOR_RANGE = 16.0
    private const val VIEW_RANGE = 32.0
    private const val RING_RADIUS = 0.9
    private const val POINTS = 16
    private val reinforcementMarker = DustParticleOptions(0xFFD066, 2.2f)
    private val offsets = List(POINTS) { index ->
        val angle = index * 2.0 * PI / POINTS
        Vec3(RING_RADIUS * cos(angle), 1.08, RING_RADIUS * sin(angle))
    }

    fun tick(level: ServerLevel) {
        val viewers = level.players()
        if (viewers.isEmpty() || level.gameTime % REFRESH_TICKS != 0L) return
        val sites = SiteCores.inLevel(level).filter { it.health > 0 && it.buildingId.isNotEmpty() }
        val conquerors = if (Match.isFight() && Match.isArena(level)) {
            viewers.filter { it.isAlive && !it.isSpectator && Classes.hasProfession(it, Classes.CONQUEROR) }
        } else emptyList()
        val ownedByChunk = sites.filter { it.team.isNotEmpty() }.groupBy { ChunkPos.asLong(it.blockPos) }
        val particles = HashMap<String, DustParticleOptions>()
        for (site in sites) {
            val center = Vec3.atBottomCenterOf(site.blockPos)
            if (conquerors.isNotEmpty() && (!site.reinforce.isEmpty || !site.reinforceTwo.isEmpty || !site.diffuse.isEmpty)) {
                val audience = conquerors.filter { it.distanceToSqr(center) <= VIEW_RANGE * VIEW_RANGE }
                if (audience.isNotEmpty()) showReinforcement(site, audience)
            }
            if (viewers.none { it.distanceToSqr(center) <= VIEW_RANGE * VIEW_RANGE }) continue
            if (!Buildings.neutral(site.buildingId) &&
                (site.team.isEmpty() || !hasOtherTeamNearby(site, ownedByChunk))) continue
            val particle = particles.getOrPut(site.team) {
                DustParticleOptions(level.server.scoreboard.getPlayerTeam(site.team)?.color?.color ?: 0xFFFFFF, 1.2f)
            }
            for (offset in offsets) {
                val point = center.add(offset)
                level.sendParticles(particle, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0)
            }
        }
    }

    private fun showReinforcement(site: SiteCoreBlockEntity, viewers: List<ServerPlayer>) {
        val pos = site.blockPos
        val top = maxOf(pos.y, site.partPositions.maxOfOrNull { it.y } ?: pos.y)
        for (offset in offsets) {
            val packet = ClientboundLevelParticlesPacket(
                reinforcementMarker, true, true,
                pos.x + 0.5 + offset.x, top + 1.45, pos.z + 0.5 + offset.z,
                0f, 0f, 0f, 0f, 1,
            )
            for (viewer in viewers) viewer.connection.send(packet)
        }
    }

    private fun hasOtherTeamNearby(site: SiteCoreBlockEntity, byChunk: Map<Long, List<SiteCoreBlockEntity>>): Boolean {
        val pos = site.blockPos
        val chunkX = SectionPos.blockToSectionCoord(pos.x)
        val chunkZ = SectionPos.blockToSectionCoord(pos.z)
        // A radius of one chunk can only touch this chunk and its eight neighbors.
        for (x in chunkX - 1..chunkX + 1) for (z in chunkZ - 1..chunkZ + 1) {
            val sites = byChunk[ChunkPos.asLong(x, z)] ?: continue
            if (sites.any { it.team != site.team && it.blockPos.distSqr(pos) <= NEIGHBOR_RANGE * NEIGHBOR_RANGE }) return true
        }
        return false
    }
}
