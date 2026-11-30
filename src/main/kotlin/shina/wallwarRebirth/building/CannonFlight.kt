package shina.wallwarRebirth.building

import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object CannonFlight {
    private const val HIT = 0.05
    private const val MAX_TICKS = 12000
    private val ANGLE = Math.toRadians(MatchRules.CANNON_LAUNCH_ANGLE)

    fun velocity(start: Vec3, aim: Vec3): Vec3? {
        val offset = aim.subtract(start)
        val distance = sqrt(offset.x * offset.x + offset.z * offset.z)
        if (distance < 1.0e-4) return null
        val speed = speedFor(distance, offset.y) ?: return null
        val cosine = cos(ANGLE)
        val sine = sin(ANGLE)
        return Vec3(offset.x / distance * speed * cosine, speed * sine, offset.z / distance * speed * cosine)
    }

    private fun speedFor(distance: Double, height: Double): Double? {
        val cosine = cos(ANGLE)
        var low = distance / (MAX_TICKS * cosine)
        if (low < 1.0e-3) low = 1.0e-3
        var high = low
        var guard = 0
        while (arrivalY(distance, high, ANGLE) < height && high < 4096.0 && guard++ < 24) high *= 2.0
        if (arrivalY(distance, high, ANGLE) < height - HIT) return null
        repeat(40) {
            val mid = (low + high) / 2.0
            if (arrivalY(distance, mid, ANGLE) < height) low = mid else high = mid
        }
        val arrived = arrivalY(distance, high, ANGLE)
        if (arrived < height - HIT || arrived > height + HIT) return null
        return high
    }

    private fun arrivalY(distance: Double, speed: Double, theta: Double): Double {
        val horizontal = speed * cos(theta)
        if (horizontal < 1.0e-8) return Double.NEGATIVE_INFINITY
        var vertical = speed * sin(theta)
        var traveled = 0.0
        var height = 0.0
        repeat(MAX_TICKS) {
            vertical -= MatchRules.CANNON_GRAVITY
            val nextTraveled = traveled + horizontal
            val nextHeight = height + vertical
            if (nextTraveled >= distance) {
                val blend = (distance - traveled) / (nextTraveled - traveled)
                return height + (nextHeight - height) * blend
            }
            traveled = nextTraveled
            height = nextHeight
        }
        return Double.NEGATIVE_INFINITY
    }
}
