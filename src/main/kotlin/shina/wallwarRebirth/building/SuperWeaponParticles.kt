package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.particles.ColorParticleOption
import net.minecraft.core.particles.DustColorTransitionOptions
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object SuperWeaponParticles {
    private val white = DustParticleOptions(0xF5F8FF, 1.8f)
    private val flightPurple = DustColorTransitionOptions(0xF5D9FF, 0xA244FF, 4.0f)
    private val flightGold = DustColorTransitionOptions(0xFFF8DC, 0xFF9B32, 4.0f)
    private val flightWhite = DustParticleOptions(0xFFFFFF, 4.0f)
    private val warningOrange = DustParticleOptions(0xFF7E2A, 4.0f)
    private val cyan = DustParticleOptions(0x46E8EE, 1.6f)
    private val aimWhite = DustParticleOptions(0xFFFFFF, 4.0f)
    private val aimPurple = DustParticleOptions(0xCA61FF, 4.0f)
    private val aimOuter = DustParticleOptions(0xE2B1FF, 3.5f)
    private val aimCyan = DustParticleOptions(0x4BFDFF, 4.0f)
    private val flash = ColorParticleOption.create(ParticleTypes.FLASH, 1f, 1f, 1f)

    private const val PUBLIC_RANGE = 96.0
    private const val CANNON_RANGE = 128.0
    private const val LAUNCH_TICKS = 24
    private const val SHOCKWAVE_EXPAND_TICKS = 12
    private const val SHOCKWAVE_TICKS = 24
    private const val ARRIVAL_TICKS = 12

    private class Animation(
        val level: ServerLevel,
        val start: Long,
        val duration: Int,
        val draw: (Int) -> Unit,
    )

    private val animations = ArrayList<Animation>()

    fun tick(server: MinecraftServer) {
        animations.removeIf { effect ->
            if (effect.level.server !== server) return@removeIf true
            val age = effect.level.gameTime - effect.start
            if (age in 1L..effect.duration.toLong()) effect.draw(age.toInt())
            age >= effect.duration
        }
    }

    fun preview(level: ServerLevel, team: String, center: Vec3, strike: Boolean, age: Long) {
        val drawOutline = age % 8L == 0L
        val drawMarker = age % 4L == 0L
        if (!drawMarker) return
        val viewers = level.players().filter { it.team?.name == team }
        if (viewers.isEmpty()) return
        for (dy in 0..3) point(viewers, aimWhite, center.add(0.0, dy.toDouble(), 0.0))
        if (!drawOutline) return
        if (strike) {
            previewCircle(level, viewers, center, MatchRules.GUIDED_CANNON_POWER, 52, aimPurple)
            previewCircle(level, viewers, center, MatchRules.GUIDED_CANNON_FALLOFF, 80, aimOuter)
        } else {
            val edge = MatchRules.TELEPORT_SPOT_SEARCH_RADIUS + 0.5
            for (step in 0..10) {
                val offset = -edge + step * edge / 5.0
                previewPoint(level, viewers, aimCyan, center.add(offset, 0.0, -edge))
                previewPoint(level, viewers, aimCyan, center.add(edge, 0.0, offset))
                previewPoint(level, viewers, aimCyan, center.add(-offset, 0.0, edge))
                previewPoint(level, viewers, aimCyan, center.add(-edge, 0.0, -offset))
            }
        }
    }

    private fun previewCircle(level: ServerLevel, viewers: List<ServerPlayer>, center: Vec3, radius: Double, count: Int, particle: ParticleOptions) {
        for (index in 0 until count) {
            previewPoint(level, viewers, particle, around(center, radius, index * 2.0 * PI / count))
        }
    }

    private fun previewPoint(level: ServerLevel, viewers: List<ServerPlayer>, particle: ParticleOptions, pos: Vec3) {
        val column = BlockPos.containing(pos)
        if (!level.worldBorder.isWithinBounds(column) ||
            !level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(column.x), SectionPos.blockToSectionCoord(column.z))
        ) return
        val surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.x, column.z)
        point(viewers, particle, Vec3(pos.x, surface + 0.45, pos.z))
    }

    fun launch(level: ServerLevel, origin: Vec3) {
        val viewers = nearby(level, origin, CANNON_RANGE)
        point(viewers, flash, origin, alwaysShow = true)
        cloud(viewers, ParticleTypes.FIREWORK, origin, 40, 0.9f, 0.4f, 0.12f, alwaysShow = true)
        animate(level, LAUNCH_TICKS) { age ->
            if (age % 4 != 0) return@animate
            val audience = nearby(level, origin, CANNON_RANGE)
            ring(audience, origin, 1.4 + age * 0.12, 24, flightPurple, alwaysShow = true)
        }
    }

    fun trail(level: ServerLevel, from: Vec3, to: Vec3, descending: Boolean, tick: Int) {
        if (from.distanceToSqr(to) < 1.0e-6) return
        val viewers = nearby(level, to, CANNON_RANGE)
        if (viewers.isEmpty()) return
        val radius = if (descending) 1.7 else 1.35
        for (step in 1..2) {
            val center = from.lerp(to, step * 0.5)
            val angle = (tick - 1 + step * 0.5) * 0.46
            val purple = around(center, radius, angle)
            val accent = around(center, radius, angle + PI)
            cloud(viewers, flightPurple, purple, 3, 0.15f, 0.16f, 0f, alwaysShow = true)
            cloud(viewers, if (descending) flightGold else flightWhite, accent, 3, 0.15f, 0.16f, 0f, alwaysShow = true)
        }
        if (tick % 2 == 0) {
            cloud(viewers, ParticleTypes.END_ROD, to, 8, 0.42f, 0.48f, 0.025f, alwaysShow = true)
        }
    }

    fun fallingWarning(level: ServerLevel, center: Vec3, progress: Double) {
        val viewers = nearby(level, center, CANNON_RANGE)
        val radius = 7.0 - progress * 5.6
        ring(viewers, center, radius, 24, warningOrange, alwaysShow = true)
        cloud(viewers, flightGold, center.add(0.0, 0.4, 0.0), 6, 0.2f, 0.35f, 0.025f, alwaysShow = true)
    }

    fun impact(level: ServerLevel, center: Vec3, radius: Double) {
        val ground = center.add(0.0, 0.65, 0.0)
        point(nearby(level, ground, CANNON_RANGE), flash, ground, alwaysShow = true)
        animate(level, SHOCKWAVE_TICKS) { age ->
            if (age % 2 != 0 || (age > SHOCKWAVE_EXPAND_TICKS && age % 4 != 0)) return@animate
            val viewers = nearby(level, ground, CANNON_RANGE)
            if (viewers.isEmpty()) return@animate
            val expansion = minOf(age, SHOCKWAVE_EXPAND_TICKS)
            val edge = radius * expansion / SHOCKWAVE_EXPAND_TICKS
            val color = if (age % 4 == 0) flightPurple else flightWhite
            ring(viewers, ground, edge, 12 + expansion * 3, color, alwaysShow = true)
            if (age <= SHOCKWAVE_EXPAND_TICKS) {
                for (index in 0 until 12) {
                    val angle = (index + age * 0.37) * PI / 6.0
                    val inside = edge - level.random.nextDouble() * radius / SHOCKWAVE_EXPAND_TICKS
                    point(viewers, ParticleTypes.EXPLOSION, around(ground, inside, angle), alwaysShow = true)
                }
            }
        }
    }

    fun arrival(level: ServerLevel, feet: Vec3) {
        val ground = feet.add(0.0, 0.15, 0.0)
        val viewers = nearby(level, ground)
        point(viewers, flash, ground.add(0.0, 0.9, 0.0))
        for (step in 0..6) {
            point(viewers, if (step % 2 == 0) white else cyan, ground.add(0.0, step * 0.5, 0.0))
        }
        animate(level, ARRIVAL_TICKS) { age ->
            if (age % 2 != 0) return@animate
            val audience = nearby(level, ground)
            if (age <= 8) ring(audience, ground, 0.65 + age * 0.24, 16, cyan)
            if (age in 4..10) ring(audience, ground.add(0.0, 0.35, 0.0), 0.45 + (age - 4) * 0.22, 12, white)
            val height = 0.4 + age * 0.23
            val sparkRadius = 1.1 * (1.0 - age / 14.0)
            for (index in 0 until 4) {
                val spark = around(ground.add(0.0, height, 0.0), sparkRadius, index * PI / 2.0 + age * 0.35)
                point(audience, ParticleTypes.END_ROD, spark)
            }
        }
    }

    fun followerArrival(level: ServerLevel, feet: Vec3) {
        val viewers = nearby(level, feet, range = 32.0)
        ring(viewers, feet.add(0.0, 0.15, 0.0), 0.65, 6, cyan)
    }

    private fun animate(level: ServerLevel, duration: Int, draw: (Int) -> Unit) {
        animations.add(Animation(level, level.gameTime, duration, draw))
    }

    private fun nearby(level: ServerLevel, point: Vec3, range: Double = PUBLIC_RANGE): List<ServerPlayer> =
        level.players().filter { it.distanceToSqr(point) <= range * range }

    private fun around(center: Vec3, radius: Double, angle: Double): Vec3 =
        center.add(cos(angle) * radius, 0.0, sin(angle) * radius)

    private fun ring(
        viewers: List<ServerPlayer>,
        center: Vec3,
        radius: Double,
        count: Int,
        particle: ParticleOptions,
        alwaysShow: Boolean = false,
    ) {
        if (viewers.isEmpty()) return
        for (index in 0 until count) {
            point(viewers, particle, around(center, radius, index * 2.0 * PI / count), alwaysShow)
        }
    }

    private fun point(viewers: List<ServerPlayer>, particle: ParticleOptions, pos: Vec3, alwaysShow: Boolean = false) =
        cloud(viewers, particle, pos, 1, 0f, 0f, 0f, alwaysShow)

    private fun cloud(
        viewers: List<ServerPlayer>,
        particle: ParticleOptions,
        pos: Vec3,
        count: Int,
        spread: Float,
        spreadY: Float,
        speed: Float,
        alwaysShow: Boolean = false,
    ) {
        if (viewers.isEmpty()) return
        val packet = ClientboundLevelParticlesPacket(
            particle, true, alwaysShow, pos.x, pos.y, pos.z, spread, spreadY, spread, speed, count,
        )
        for (viewer in viewers) viewer.connection.send(packet)
    }
}
