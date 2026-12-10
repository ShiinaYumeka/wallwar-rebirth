package shina.wallwarRebirth.building

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.shop.match.TeamWarehouses

internal object GranaryWork {
    private const val HEAL_TICKS = 60
    const val OUTPUT = 0

    enum class Tier(val radius: Double, val heal: Float, val cost: Int, val breadTicks: Int) {
        LOW(12.0, 2f, 0, 600),
        MEDIUM(18.0, 4f, 2, 400),
        HIGH(24.0, 6f, 3, 300),
    }

    fun tier(wheat: Int): Tier = when {
        wheat >= 192 -> Tier.HIGH
        wheat >= 64 -> Tier.MEDIUM
        else -> Tier.LOW
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        val wheat = TeamWarehouses.count(site.team, Items.WHEAT)
        val tier = tier(wheat)
        if (site.age % HEAL_TICKS == 0) heal(site, level, tier)

        val output = site.storage.getItem(OUTPUT)
        if (wheat < 3 || (!output.isEmpty && output.count >= output.maxStackSize)) return
        if (++site.granaryBreadTicks >= tier.breadTicks) {
            val bread = bread(level)
            if (!output.isEmpty && !ItemStack.isSameItemSameComponents(output, bread)) return
            if (!TeamWarehouses.tryDeduct(site.team, listOf(Items.WHEAT to 3))) return
            if (output.isEmpty) site.storage.setItem(OUTPUT, bread) else output.grow(1)
            site.granaryBreadTicks = 0
        }
        site.setChanged()
    }

    private fun heal(site: SiteCoreBlockEntity, level: ServerLevel, tier: Tier) {
        val center = Vec3.atCenterOf(site.blockPos)
        val now = level.gameTime
        val targets = level.getEntities(null, AABB.ofSize(center, tier.radius * 2, tier.radius * 2, tier.radius * 2)) {
            it is SummonedUnit && it.summonedTeam == site.team && it.living().isAlive &&
                it.living().health < it.living().maxHealth && it.position().distanceToSqr(center) <= tier.radius * tier.radius &&
                now >= it.mind.nextGranaryHeal
        }
        if (targets.isEmpty()) return
        if (tier.cost > 0 && !TeamWarehouses.tryDeduct(site.team, listOf(Items.WHEAT to tier.cost))) return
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
