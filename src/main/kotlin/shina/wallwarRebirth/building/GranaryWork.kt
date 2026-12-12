package shina.wallwarRebirth.building

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.roundToInt

internal object GranaryWork {
    private const val HEAL_TICKS = 60

    enum class Tier(val radius: Double, val heal: Float, val cost: Int, val rate: Double) {
        LOW(12.0, 2f, 1, 1.0),
        MEDIUM(18.0, 4f, 2, 1.5),
        HIGH(24.0, 6f, 3, 2.0),
    }

    fun tier(food: Int): Tier = when {
        food >= 80 -> Tier.HIGH
        food >= 40 -> Tier.MEDIUM
        else -> Tier.LOW
    }

    fun farmLevelSum(level: ServerLevel, team: String): Int {
        if (team.isEmpty()) return 0
        return SiteCores.inLevel(level)
            .filter { !it.isRemoved && it.health > 0 && it.team == team && it.buildingId == Buildings.FARMLAND.id }
            .sumOf { it.buildingLevel.coerceAtLeast(1) }
            .coerceAtMost(MatchRules.GRANARY_FARM_LEVEL_CAP)
    }

    fun foodPerCycle(farmLevels: Int, tier: Tier): Int =
        ((1 + farmLevels) * tier.rate).roundToInt().coerceAtLeast(1)

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.granaryFood < MatchRules.GRANARY_MAX_FOOD) {
            site.granaryFoodTicks++
            if (site.granaryFoodTicks >= MatchRules.GRANARY_FOOD_PRODUCE_TICKS) {
                site.granaryFoodTicks = 0
                val gain = foodPerCycle(farmLevelSum(level, site.team), tier(site.granaryFood))
                site.granaryFood = (site.granaryFood + gain).coerceAtMost(MatchRules.GRANARY_MAX_FOOD)
                site.setChanged()
            }
        } else {
            site.granaryFoodTicks = 0
        }
        if (site.age % HEAL_TICKS == 0) heal(site, level, tier(site.granaryFood))
    }

    fun takeBread(site: SiteCoreBlockEntity, level: ServerLevel, player: ServerPlayer, requested: Int): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "仅在战斗阶段可以领取"
        if (site.buildingId != Buildings.GRANARY.id || site.level !== level || site.health <= 0 || site.isRemoved) {
            return false to "粮屯已失效"
        }
        val available = site.granaryFood / MatchRules.GRANARY_BREAD_FOOD_COST
        val count = minOf(requested, available)
        if (count <= 0) return false to "食物不足（每个全麦面包需 ${MatchRules.GRANARY_BREAD_FOOD_COST} 份食物）"
        val spent = count * MatchRules.GRANARY_BREAD_FOOD_COST
        site.granaryFood -= spent
        site.setChanged()
        repeat(count) {
            val item = bread(level)
            if (!player.inventory.add(item)) player.drop(item, false)
        }
        return true to "已取出 $count 个全麦面包（消耗 $spent 份食物）"
    }

    fun breadPreview(level: ServerLevel): ItemStack = bread(level)

    private fun heal(site: SiteCoreBlockEntity, level: ServerLevel, tier: Tier) {
        if (site.granaryFood < tier.cost) return
        val center = Vec3.atCenterOf(site.blockPos)
        val now = level.gameTime
        val targets = level.getEntities(null, AABB.ofSize(center, tier.radius * 2, tier.radius * 2, tier.radius * 2)) {
            it is SummonedUnit && it.summonedTeam == site.team && it.living().isAlive &&
                it.living().health < it.living().maxHealth && it.position().distanceToSqr(center) <= tier.radius * tier.radius &&
                now >= it.mind.nextGranaryHeal
        }
        if (targets.isEmpty()) return
        site.granaryFood -= tier.cost
        site.setChanged()
        for (entity in targets) {
            val unit = entity as SummonedUnit
            unit.living().heal(tier.heal)
            unit.mind.nextGranaryHeal = now + HEAL_TICKS
        }
    }

    private val breadResult by lazy {
        val data = checkNotNull(javaClass.getResourceAsStream("/data/wallwar/recipe/farm/_food/bread.json"))
        data.bufferedReader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject.get("result") }
    }

    private fun bread(level: ServerLevel): ItemStack =
        ItemStack.CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), breadResult).orThrow
}
