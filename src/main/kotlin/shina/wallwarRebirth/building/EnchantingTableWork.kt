package shina.wallwarRebirth.building

import net.minecraft.ChatFormatting
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.util.RandomSource
import net.minecraft.world.Containers
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.item.enchantment.ItemEnchantments
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses

object EnchantingTableWork {
    private const val SCAN_INTERVAL_TICKS = 10

    private enum class PoolKind { ARMOR, MELEE, BOW, CROSSBOW, TOOL }

    private data class PoolEntry(
        val key: ResourceKey<Enchantment>,
        val minLevel: Int,
        val maxLevel: Int,
        val weight: Int = 1,
    )

    fun teamTable(level: ServerLevel, team: String): SiteCoreBlockEntity? {
        if (team.isEmpty()) return null
        return SiteCores.inLevel(level).firstOrNull { liveTable(it, level, team) }
    }

    fun unfullTeamTable(level: ServerLevel, team: String): SiteCoreBlockEntity? =
        teamTable(level, team)?.takeIf { it.enchantBookshelves < MatchRules.ENCHANTING_TABLE_MAX_SHELVES }

    fun addBookshelf(site: SiteCoreBlockEntity, level: ServerLevel): Boolean {
        if (!liveTable(site, level, site.team)) return false
        if (site.enchantBookshelves >= MatchRules.ENCHANTING_TABLE_MAX_SHELVES) return false
        val slotIndex = site.enchantBookshelves
        val nextCount = slotIndex + 1
        val targetLevel = when {
            nextCount >= MatchRules.ENCHANTING_TABLE_LV3_SHELVES -> 3
            nextCount >= MatchRules.ENCHANTING_TABLE_LV2_SHELVES -> 2
            else -> 1
        }
        val rankUp = targetLevel > site.buildingLevel
        val layoutRank = maxOf(site.buildingLevel, targetLevel)
        val shelfPos = BuildingStyles.enchantingBookshelfPos(level, site.blockPos, layoutRank, site.facingDirection(), slotIndex)
            ?: return false
        if (!BuildingStyles.canPlaceBookshelf(level, site, shelfPos, replacingOwnParts = rankUp)) return false
        if (rankUp) {
            for (index in 0 until slotIndex) {
                val existingPos = BuildingStyles.enchantingBookshelfPos(level, site.blockPos, layoutRank, site.facingDirection(), index)
                    ?: return false
                if (!BuildingStyles.canPlaceBookshelf(level, site, existingPos, replacingOwnParts = true)) return false
            }
        } else {
            if (!BuildingStyles.placeBookshelfPart(level, site.blockPos, shelfPos)) return false
            if (shelfPos !in site.partPositions) site.partPositions.add(shelfPos)
        }
        site.enchantBookshelves = nextCount
        if (rankUp) {
            site.buildingLevel = targetLevel
            val maxHp = site.maxHealth(Buildings.ENCHANTING_TABLE)
            val heal = minOf(maxHp / 2, (maxHp - site.health).coerceAtLeast(0))
            site.health += heal
            val previous = site.partPositions.toList()
            site.partPositions.clear()
            site.partPositions.addAll(
                BuildingStyles.apply(
                    level,
                    site.blockPos,
                    Buildings.ENCHANTING_TABLE,
                    site.buildingLevel,
                    site.facingDirection(),
                    previous,
                ) { pos, state -> site.rememberCovered(pos, state) },
            )
            BuildingPlacement.settle(level, site, 0)
            level.playSound(null, site.blockPos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1f, 1.1f)
            level.sendParticles(
                ParticleTypes.ENCHANT,
                site.blockPos.x + 0.5,
                site.blockPos.y + 1.5,
                site.blockPos.z + 0.5,
                40,
                1.5,
                1.0,
                1.5,
                0.2,
            )
            broadcastTeam(
                level,
                site.team,
                Component.literal("我方附魔台已升至 ${site.buildingLevel} 级（书架 ${site.enchantBookshelves}/${MatchRules.ENCHANTING_TABLE_MAX_SHELVES}），回复 $heal 点生命")
                    .withStyle(ChatFormatting.LIGHT_PURPLE),
            )
        } else {
            BuildingPlacement.settle(level, site, 0)
            level.playSound(null, shelfPos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 1f)
            level.sendParticles(ParticleTypes.ENCHANT, shelfPos.x + 0.5, shelfPos.y + 1.0, shelfPos.z + 0.5, 15, 0.4, 0.4, 0.4, 0.15)
        }
        site.setChanged()
        return true
    }

    fun dropBooksOnDestroy(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.buildingId != Buildings.ENCHANTING_TABLE.id || site.enchantBookshelves <= 0) return
        var remaining = site.enchantBookshelves * MatchRules.ENCHANTING_TABLE_DROPPED_BOOKS_PER_SHELF
        val pos = site.blockPos
        while (remaining > 0) {
            val count = minOf(remaining, Items.BOOK.defaultMaxStackSize)
            Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, ItemStack(Items.BOOK, count))
            remaining -= count
        }
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (!AgricultureWork.active(level, site.blockPos) || !site.enchantAutoOn || site.health <= 0 || site.team.isEmpty()) return
        site.enchantScanAge++
        if (site.enchantScanAge < SCAN_INTERVAL_TICKS) return
        site.enchantScanAge = 0
        val idx = (site.buildingLevel - 1).coerceIn(0, 2)
        val radius = MatchRules.ENCHANTING_TABLE_RADIUS[idx]
        val radiusSq = radius * radius
        val baseCost = MatchRules.ENCHANTING_TABLE_MOB_LAPIS[idx]
        var available = countSiteLapis(site)
        val cx = site.blockPos.x + 0.5
        val cz = site.blockPos.z + 0.5
        val registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        val random = level.random
        for (unit in SummonedUnits.all()) {
            if (available < baseCost) break
            val mob = unit.living()
            if (!mob.isAlive || mob.level() !== level) continue
            if (unit.summonedTeam != site.team || unit.mind.enchantedByTable) continue
            if (unit is SummonedVillager) continue
            val dx = mob.x - cx
            val dz = mob.z - cz
            if (dx * dx + dz * dz > radiusSq) continue
            val targets = summonTargets(unit)
            if (targets.isEmpty()) continue
            val cost = if (targets.any { it.second == PoolKind.ARMOR }) baseCost * 2 else baseCost
            if (available < cost || !takeLapisForSite(site, cost)) continue
            available -= cost
            for ((stack, kind) in targets) {
                applyRandomEnchant(stack, kind, site.buildingLevel, registry, random, preserveCurses = false)
            }
            unit.mind.enchantedByTable = true
            level.playSound(null, mob.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.55f, 1.15f)
            level.sendParticles(ParticleTypes.ENCHANT, mob.x, mob.y + 1.2, mob.z, 18, 0.4, 0.5, 0.4, 0.25)
            level.sendParticles(
                ParticleTypes.ENCHANT,
                site.blockPos.x + 0.5,
                site.blockPos.y + 1.2,
                site.blockPos.z + 0.5,
                8,
                0.3,
                0.3,
                0.3,
                0.15,
            )
        }
    }

    fun enchantPlayer(site: SiteCoreBlockEntity, player: ServerPlayer): Pair<Boolean, String> {
        if (!AgricultureWork.active(player.level(), site.blockPos)) return false to "只能在战斗阶段附魔"
        if (!liveTable(site, player.level(), site.team)) return false to "附魔台已失效"
        if (!site.isAlly(player)) return false to "只有同队可以使用"
        val main = player.mainHandItem
        val kind = if (isArmor(main)) PoolKind.ARMOR else classifyHandItem(main)
        if (kind == null) return false to "请在主手持有可附魔的武器、工具或护甲"
        val cost = MatchRules.ENCHANTING_TABLE_PLAYER_LAPIS
        if (!takeLapisForPlayer(player, site.team, cost)) {
            return false to "青金石不足（需要 $cost 个）"
        }
        val level = player.level()
        val registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        applyRandomEnchant(main, kind, site.buildingLevel, registry, level.random, preserveCurses = true)
        player.inventory.setChanged()
        level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1f, 1.05f)
        level.sendParticles(ParticleTypes.ENCHANT, player.x, player.y + 1.2, player.z, 30, 0.5, 0.7, 0.5, 0.3)
        return true to "已消耗 $cost 个青金石，重新附魔主手装备"
    }

    fun countSiteLapis(site: SiteCoreBlockEntity): Int {
        var local = 0
        for (slot in 0 until site.storage.containerSize) {
            val stack = site.storage.getItem(slot)
            if (!stack.isEmpty && stack.`is`(Items.LAPIS_LAZULI)) local += stack.count
        }
        return local + TeamWarehouses.count(site.team, Items.LAPIS_LAZULI)
    }

    private fun takeLapisForSite(site: SiteCoreBlockEntity, amount: Int): Boolean {
        if (countSiteLapis(site) < amount) return false
        var left = amount
        for (slot in 0 until site.storage.containerSize) {
            if (left <= 0) break
            val stack = site.storage.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.LAPIS_LAZULI)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) site.storage.setItem(slot, ItemStack.EMPTY)
        }
        if (left > 0 && !TeamWarehouses.tryDeduct(site.team, listOf(Items.LAPIS_LAZULI to left))) {
            return false
        }
        site.storage.setChanged()
        site.setChanged()
        return true
    }

    private fun takeLapisForPlayer(player: ServerPlayer, team: String, amount: Int): Boolean {
        var inInv = 0
        val inv = player.inventory
        for (slot in 0 until inv.containerSize) {
            val stack = inv.getItem(slot)
            if (!stack.isEmpty && stack.`is`(Items.LAPIS_LAZULI)) inInv += stack.count
        }
        if (inInv + TeamWarehouses.count(team, Items.LAPIS_LAZULI) < amount) return false
        var left = amount
        for (slot in 0 until inv.containerSize) {
            if (left <= 0) break
            val stack = inv.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.LAPIS_LAZULI)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) inv.setItem(slot, ItemStack.EMPTY)
        }
        inv.setChanged()
        if (left > 0 && !TeamWarehouses.tryDeduct(team, listOf(Items.LAPIS_LAZULI to left))) {
            return false
        }
        return true
    }

    private fun summonTargets(unit: shina.wallwarRebirth.monster.SummonedUnit): List<Pair<ItemStack, PoolKind>> {
        val mob = unit.living()
        val definition = Monsters.byId(unit.kindId) ?: return emptyList()
        val result = ArrayList<Pair<ItemStack, PoolKind>>()
        if (definition.copperGear || definition.wornArmor) {
            for (slot in ARMOR_SLOTS) {
                val stack = mob.getItemBySlot(slot)
                if (!stack.isEmpty) result.add(stack to PoolKind.ARMOR)
            }
        }
        val main = mob.mainHandItem
        if (!main.isEmpty) {
            val kind = classifyHandItem(main)
            if (kind != null) result.add(main to kind)
        }
        return result
    }

    private fun classifyHandItem(stack: ItemStack): PoolKind? = when {
        stack.`is`(ItemTags.SWORDS) || stack.`is`(ItemTags.AXES) -> PoolKind.MELEE
        stack.`is`(Items.BOW) -> PoolKind.BOW
        stack.`is`(Items.CROSSBOW) -> PoolKind.CROSSBOW
        stack.`is`(ItemTags.PICKAXES) || stack.`is`(ItemTags.HOES) -> PoolKind.TOOL
        else -> null
    }

    private fun isArmor(stack: ItemStack): Boolean =
        stack.`is`(ItemTags.HEAD_ARMOR) ||
            stack.`is`(ItemTags.CHEST_ARMOR) ||
            stack.`is`(ItemTags.LEG_ARMOR) ||
            stack.`is`(ItemTags.FOOT_ARMOR)

    private fun applyRandomEnchant(
        stack: ItemStack,
        kind: PoolKind,
        tableLevel: Int,
        registry: Registry<Enchantment>,
        random: RandomSource,
        preserveCurses: Boolean,
    ) {
        val pool = poolFor(kind, tableLevel)
        if (pool.isEmpty()) return
        var roll = random.nextInt(pool.sumOf { it.weight })
        val entry = pool.first {
            roll -= it.weight
            roll < 0
        }
        val holder = registry.get(entry.key).orElse(null) ?: return
        val level = if (entry.minLevel == entry.maxLevel) {
            entry.minLevel
        } else {
            entry.minLevel + random.nextInt(entry.maxLevel - entry.minLevel + 1)
        }
        val mutable = ItemEnchantments.Mutable(ItemEnchantments.EMPTY)
        if (preserveCurses) {
            val existing = stack.get(DataComponents.ENCHANTMENTS)
            if (existing != null) {
                preserveEnchant(existing, mutable, registry, Enchantments.BINDING_CURSE)
                preserveEnchant(existing, mutable, registry, Enchantments.VANISHING_CURSE)
            }
        }
        mutable[holder] = level
        stack[DataComponents.ENCHANTMENTS] = mutable.toImmutable()
    }

    private fun preserveEnchant(
        existing: ItemEnchantments,
        mutable: ItemEnchantments.Mutable,
        registry: Registry<Enchantment>,
        key: ResourceKey<Enchantment>,
    ) {
        val holder: Holder<Enchantment> = registry.get(key).orElse(null) ?: return
        val level = existing.getLevel(holder)
        if (level > 0) mutable[holder] = level
    }

    private fun poolFor(kind: PoolKind, tableLevel: Int): List<PoolEntry> {
        val tier = tableLevel.coerceIn(1, 3)
        return when (kind) {
            PoolKind.ARMOR -> when (tier) {
                1 -> listOf(
                    PoolEntry(Enchantments.PROTECTION, 1, 1, weight = 3),
                    PoolEntry(Enchantments.BLAST_PROTECTION, 1, 1, weight = 3),
                    PoolEntry(Enchantments.PROJECTILE_PROTECTION, 1, 1, weight = 3),
                    PoolEntry(Enchantments.FIRE_PROTECTION, 1, 1, weight = 3),
                    PoolEntry(Enchantments.UNBREAKING, 1, 1, weight = 8),
                )
                2 -> listOf(
                    PoolEntry(Enchantments.PROTECTION, 1, 2),
                    PoolEntry(Enchantments.BLAST_PROTECTION, 1, 2),
                    PoolEntry(Enchantments.PROJECTILE_PROTECTION, 1, 2),
                    PoolEntry(Enchantments.FIRE_PROTECTION, 1, 2),
                    PoolEntry(Enchantments.THORNS, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 1, 2),
                )
                else -> listOf(
                    PoolEntry(Enchantments.PROTECTION, 2, 3),
                    PoolEntry(Enchantments.BLAST_PROTECTION, 2, 3),
                    PoolEntry(Enchantments.PROJECTILE_PROTECTION, 2, 3),
                    PoolEntry(Enchantments.FIRE_PROTECTION, 2, 3),
                    PoolEntry(Enchantments.THORNS, 1, 2),
                    PoolEntry(Enchantments.UNBREAKING, 2, 3),
                )
            }
            PoolKind.MELEE -> when (tier) {
                1 -> listOf(
                    PoolEntry(Enchantments.SHARPNESS, 1, 1, weight = 3),
                    PoolEntry(Enchantments.KNOCKBACK, 1, 1, weight = 3),
                    PoolEntry(Enchantments.SMITE, 1, 1, weight = 3),
                    PoolEntry(Enchantments.BANE_OF_ARTHROPODS, 1, 1, weight = 3),
                    PoolEntry(Enchantments.UNBREAKING, 1, 1, weight = 8),
                )
                2 -> listOf(
                    PoolEntry(Enchantments.SHARPNESS, 1, 2),
                    PoolEntry(Enchantments.KNOCKBACK, 1, 1),
                    PoolEntry(Enchantments.FIRE_ASPECT, 1, 1),
                    PoolEntry(Enchantments.SMITE, 1, 2),
                    PoolEntry(Enchantments.BANE_OF_ARTHROPODS, 1, 2),
                    PoolEntry(Enchantments.UNBREAKING, 1, 2),
                )
                else -> listOf(
                    PoolEntry(Enchantments.SHARPNESS, 2, 3),
                    PoolEntry(Enchantments.KNOCKBACK, 1, 2),
                    PoolEntry(Enchantments.FIRE_ASPECT, 1, 2),
                    PoolEntry(Enchantments.SMITE, 2, 3),
                    PoolEntry(Enchantments.BANE_OF_ARTHROPODS, 2, 3),
                    PoolEntry(Enchantments.UNBREAKING, 2, 3),
                )
            }
            PoolKind.BOW -> when (tier) {
                1 -> listOf(
                    PoolEntry(Enchantments.POWER, 1, 1),
                    PoolEntry(Enchantments.PUNCH, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 1, 1, weight = 4),
                )
                2 -> listOf(
                    PoolEntry(Enchantments.POWER, 1, 2),
                    PoolEntry(Enchantments.PUNCH, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 1, 2),
                )
                else -> listOf(
                    PoolEntry(Enchantments.POWER, 2, 3),
                    PoolEntry(Enchantments.PUNCH, 1, 2),
                    PoolEntry(Enchantments.FLAME, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 2, 3),
                )
            }
            PoolKind.CROSSBOW -> when (tier) {
                1 -> listOf(
                    PoolEntry(Enchantments.QUICK_CHARGE, 1, 1),
                    PoolEntry(Enchantments.PIERCING, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 1, 1, weight = 4),
                )
                2 -> listOf(
                    PoolEntry(Enchantments.QUICK_CHARGE, 1, 2),
                    PoolEntry(Enchantments.PIERCING, 1, 2),
                    PoolEntry(Enchantments.UNBREAKING, 1, 2),
                )
                else -> listOf(
                    PoolEntry(Enchantments.QUICK_CHARGE, 2, 3),
                    PoolEntry(Enchantments.PIERCING, 2, 3),
                    PoolEntry(Enchantments.MULTISHOT, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 2, 3),
                )
            }
            PoolKind.TOOL -> when (tier) {
                1 -> listOf(
                    PoolEntry(Enchantments.FORTUNE, 1, 1),
                    PoolEntry(Enchantments.UNBREAKING, 1, 1, weight = 2),
                )
                2 -> listOf(
                    PoolEntry(Enchantments.EFFICIENCY, 1, 1),
                    PoolEntry(Enchantments.FORTUNE, 1, 2),
                    PoolEntry(Enchantments.UNBREAKING, 1, 2),
                )
                else -> listOf(
                    PoolEntry(Enchantments.EFFICIENCY, 1, 1),
                    PoolEntry(Enchantments.FORTUNE, 2, 3),
                    PoolEntry(Enchantments.UNBREAKING, 2, 3),
                )
            }
        }
    }

    private fun broadcastTeam(level: ServerLevel, team: String, message: Component) {
        if (team.isEmpty()) return
        for (player in level.server.playerList.players) {
            if (player.team?.name == team) player.sendSystemMessage(message)
        }
    }

    private fun liveTable(core: SiteCoreBlockEntity, level: ServerLevel, team: String): Boolean =
        core.level === level &&
            !core.isRemoved &&
            core.health > 0 &&
            core.buildingId == Buildings.ENCHANTING_TABLE.id &&
            core.team.isNotEmpty() &&
            core.team == team

    private val ARMOR_SLOTS = listOf(
        EquipmentSlot.HEAD,
        EquipmentSlot.CHEST,
        EquipmentSlot.LEGS,
        EquipmentSlot.FEET,
    )
}
