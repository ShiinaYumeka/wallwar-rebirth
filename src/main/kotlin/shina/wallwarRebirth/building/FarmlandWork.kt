package shina.wallwarRebirth.building

import shina.wallwarRebirth.world.BridgeRepair
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.world.Containers
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import java.util.UUID
import kotlin.math.ceil

object FarmlandWork {
    private const val FARMER_MAX_SPEED_BONUS = 2.0
    private const val FARMER_SPEED_BONUS_PER_TOOL_POINT = 0.15

    fun isPart(core: SiteCoreBlockEntity, pos: BlockPos): Boolean =
        BuildingStyles.isUnbreakablePart(core, pos)

    fun owner(level: ServerLevel, pos: BlockPos): SiteCoreBlockEntity? =
        BuildingStyles.ownerOfProtectedPart(level, pos)

    @JvmStatic
    fun isProtected(level: BlockGetter, pos: BlockPos): Boolean =
        BuildingStyles.isProtectedPart(level, pos)

    fun ensureRealParts(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.buildingId != Buildings.FARMLAND.id) return
        val trapdoor = site.blockPos.above()
        val remaining = ArrayList<BlockPos>()
        var changed = false
        for (pos in site.partPositions) {
            if (pos == site.blockPos) continue
            if (pos == trapdoor) {
                val state = level.getBlockState(pos)
                val fake = level.getBlockEntity(pos) as? SiteStructureBlockEntity
                val trap = state.block is TrapDoorBlock ||
                    fake?.appearance?.block is TrapDoorBlock ||
                    state.block is SiteStructureBlock
                if (trap && state.block !is SiteCoreBlock) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
                }
                changed = true
                continue
            }
            val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity
            if (entity != null) {
                level.setBlock(pos, entity.appearance, Block.UPDATE_ALL)
                changed = true
            }
            remaining.add(pos)
        }
        if (!changed && remaining.size == site.partPositions.size) return
        site.partPositions.clear()
        site.partPositions.addAll(remaining)
        site.setChanged()
    }

    fun tick(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.buildingId != Buildings.FARMLAND.id) return
        ensureRealParts(site, level)
        site.actionAge++
        val seconds = MatchRules.FARMLAND_GROWTH_SECONDS.getOrElse(site.buildingLevel - 1) { MatchRules.FARMLAND_GROWTH_SECONDS.first() }
        val interval = seconds * MatchRules.TICKS_PER_SECOND
        if (site.actionAge < interval) return
        site.actionAge = 0
        grow(site, level)
        site.setChanged()
    }

    fun call(site: SiteCoreBlockEntity, level: ServerLevel, requester: UUID? = null): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段召集"
        if (!liveFarmland(site, level, site.team)) return false to "目标农田已失效"
        val origin = Vec3.atCenterOf(site.blockPos)
        val villagers = SummonedUnits.all().asSequence()
            .mapNotNull { it as? SummonedVillager }
            .filter { villager ->
                villager.isAlive &&
                    villager.level() === level &&
                    villager.unemployed() &&
                    villager.summonedTeam.isNotEmpty() &&
                    villager.summonedTeam == site.team &&
                    !villager.mind.called() &&
                    !MineralReactorCapture.isBusy(villager) && !BridgeRepair.isBusy(villager)
            }
            .toList()
        val chosen = villagers.minWithOrNull(
            compareBy<SummonedVillager> { Relay.bucket(origin.distanceTo(it.position())) }
                .thenBy { it.health }
                .thenBy { it.id },
        ) ?: return false to "没有可召集的空闲唤灵·村民（可右键任意农民直接指派到此农田）"
        chosen.workCrop = null
        chosen.mind.acceptCall(site.blockPos, requester)
        val dist = origin.distanceTo(chosen.position()).toInt()
        return true to "已召集最近的唤灵·村民前往农田（距此约 $dist 格）"
    }

    fun assignVillager(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        villager: SummonedVillager,
        requester: UUID? = null,
    ): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段指派"
        if (!villager.isAlive || villager.level() !== level) return false to "该村民当前不可用"
        if (!liveFarmland(site, level, villager.summonedTeam)) return false to "目标农田已失效"
        if (villager.isLibrarian()) return false to "图书管理员无法改派农田"
        if (BridgeRepair.isBusy(villager)) return false to "该村民正在修桥，请先取消指派"
        MineralReactorCapture.cancelFor(villager)
        villager.workCrop = null
        villager.mind.acceptCall(site.blockPos, requester)
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return true to "已指派该村民前往目标农田（距此约 $dist 格）"
    }

    fun nearestIdle(level: ServerLevel, team: String, origin: Vec3, seeker: SummonedVillager): SiteCoreBlockEntity? {
        if (team.isEmpty() || BridgeRepair.isBusy(seeker) || MineralReactorCapture.isBusy(seeker)) return null
        return SiteCores.all()
            .filter { core ->
                liveFarmland(core, level, team) &&
                    !seeker.workSiteDeferred(core.blockPos) &&
                    !worked(core, level) &&
                    !claimed(level, core.blockPos, seeker) &&
                    nearestSeeker(level, team, core) === seeker
            }
            .minWithOrNull(
                compareBy<SiteCoreBlockEntity> { Relay.bucket(origin.distanceTo(Vec3.atCenterOf(it.blockPos))) }
                    .thenBy { it.health }
                    .thenBy { it.blockPos.asLong() },
            )
    }

    fun nearestFriendly(
        level: ServerLevel,
        team: String,
        origin: Vec3,
        accept: (BlockPos) -> Boolean = { true },
    ): SiteCoreBlockEntity? {
        if (team.isEmpty()) return null
        return SiteCores.all()
            .filter { core -> liveFarmland(core, level, team) && accept(core.blockPos) }
            .minWithOrNull(
                compareBy<SiteCoreBlockEntity> { Relay.bucket(origin.distanceTo(Vec3.atCenterOf(it.blockPos))) }
                    .thenBy { it.health }
                    .thenBy { it.blockPos.asLong() },
            )
    }

    fun live(level: ServerLevel, pos: BlockPos, team: String): SiteCoreBlockEntity? {
        val site = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        return if (liveFarmland(site, level, team)) site else null
    }

    fun matureWheat(level: ServerLevel, team: String, pos: BlockPos): WheatPlot? {
        val core = owner(level, pos) ?: return null
        if (!liveFarmland(core, level, team)) return null
        val crop = cropOf(level, pos)?.takeIf { it.mature } ?: return null
        return WheatPlot(core, pos, crop.state, crop.block)
    }

    fun nearestWheatInSite(
        level: ServerLevel,
        core: SiteCoreBlockEntity,
        origin: Vec3,
        accept: (BlockPos) -> Boolean = { true },
    ): WheatPlot? {
        var best: WheatPlot? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (pos in core.partPositions) {
            if (!accept(pos)) continue
            val crop = cropOf(level, pos) ?: continue
            if (!crop.mature) continue
            val dist = origin.distanceTo(Vec3.atCenterOf(pos))
            if (dist < bestDist) {
                bestDist = dist
                best = WheatPlot(core, pos, crop.state, crop.block)
            }
        }
        return best
    }

    fun countMatureWheat(level: ServerLevel, core: SiteCoreBlockEntity): Int =
        core.partPositions.count { pos -> cropOf(level, pos)?.mature == true }

    fun farmerCount(level: ServerLevel, core: SiteCoreBlockEntity): Int =
        SummonedUnits.all().count { unit ->
            val villager = unit as? SummonedVillager ?: return@count false
            villager.isAlive &&
                villager.level() === level &&
                villager.summonedTeam == core.team &&
                (
                    (villager.isFarmer() && !villager.mind.following() &&
                        (villager.assignedFarm == core.blockPos || workSite(villager, level) == core.blockPos)) ||
                        villager.mind.callDestination() == core.blockPos
                    )
        }

    fun hasCaretaker(level: ServerLevel, site: SiteCoreBlockEntity, except: SummonedVillager? = null): Boolean =
        SummonedUnits.all().any { unit ->
            val villager = unit as? SummonedVillager ?: return@any false
            if (villager === except || !villager.isAlive || villager.level() !== level || villager.summonedTeam != site.team) {
                return@any false
            }
            if (villager.mind.callDestination() == site.blockPos) return@any true
            if (!villager.isFarmer() || villager.mind.following()) return@any false
            val bound = villager.assignedFarm
            if (bound != null) {
                bound == site.blockPos
            } else {
                nearestFriendly(level, site.team, villager.position())?.blockPos == site.blockPos
            }
        }

    fun nearestUnattendedWheat(
        level: ServerLevel,
        team: String,
        origin: Vec3,
        seeker: SummonedVillager,
        range: Double? = null,
        accept: (BlockPos) -> Boolean = { true },
    ): WheatPlot? {
        var best: WheatPlot? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (core in SiteCores.all()) {
            if (!liveFarmland(core, level, team)) continue
            if (hasCaretaker(level, core, except = seeker)) continue
            for (pos in core.partPositions) {
                if (!accept(pos)) continue
                val crop = cropOf(level, pos) ?: continue
                if (!crop.mature) continue
                val dist = origin.distanceTo(Vec3.atCenterOf(pos))
                if (range != null && dist > range) continue
                if (dist < bestDist) {
                    bestDist = dist
                    best = WheatPlot(core, pos, crop.state, crop.block)
                }
            }
        }
        return best
    }

    fun nearestUnattendedFarmland(
        level: ServerLevel,
        team: String,
        origin: Vec3,
        seeker: SummonedVillager,
        accept: (BlockPos) -> Boolean = { true },
    ): SiteCoreBlockEntity? {
        if (team.isEmpty()) return null
        return SiteCores.all()
            .filter { core ->
                liveFarmland(core, level, team) &&
                    accept(core.blockPos) &&
                    !hasCaretaker(level, core, except = seeker)
            }
            .minWithOrNull(
                compareBy<SiteCoreBlockEntity> { Relay.bucket(origin.distanceTo(Vec3.atCenterOf(it.blockPos))) }
                    .thenBy { it.health }
                    .thenBy { it.blockPos.asLong() },
            )
    }

    fun nearestWheat(
        level: ServerLevel,
        team: String,
        origin: Vec3,
        range: Double? = null,
        accept: (BlockPos) -> Boolean = { true },
    ): WheatPlot? {
        var best: WheatPlot? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (core in SiteCores.all()) {
            if (!liveFarmland(core, level, team)) continue
            for (pos in core.partPositions) {
                if (!accept(pos)) continue
                val crop = cropOf(level, pos) ?: continue
                if (!crop.mature) continue
                val dist = origin.distanceTo(Vec3.atCenterOf(pos))
                if (range != null && dist > range) continue
                if (dist < bestDist) {
                    bestDist = dist
                    best = WheatPlot(core, pos, crop.state, crop.block)
                }
            }
        }
        return best
    }

    private fun harvest(level: ServerLevel, plot: WheatPlot): Boolean {
        val crop = cropOf(level, plot.pos) ?: return false
        if (!crop.mature) return false
        show(level, plot.pos, crop.block.getStateForAge(0))
        level.levelEvent(null, LevelEvent.PARTICLES_DESTROY_BLOCK, plot.pos, Block.getId(crop.state))
        level.playSound(null, plot.pos, SoundEvents.CROP_BREAK, SoundSource.BLOCKS, 1f, 1f)
        return true
    }

    internal fun harvestForFarmer(level: ServerLevel, plot: WheatPlot, farmer: SummonedVillager): Boolean {
        if (!harvest(level, plot)) return false
        val hoe = farmer.mainHandItem.takeIf { it.`is`(ItemTags.HOES) }
        val speed = hoe?.let { hoeToolSpeed(farmer, it) } ?: 1f
        val amount = hoe?.let { fortuneYield(farmer, it, 1) } ?: 1
        dropYield(level, plot.pos, Items.WHEAT, farmer.takeWheat(amount))
        farmer.workAge = farmerHarvestTicks(speed)
        hoe?.hurtAndBreak(1, farmer, EquipmentSlot.MAINHAND)
        return true
    }

    internal fun farmerHarvestTicks(toolSpeed: Float): Int {
        val extraSpeed = (toolSpeed.toDouble() - 1.0).coerceAtLeast(0.0)
        val bonus = (extraSpeed * FARMER_SPEED_BONUS_PER_TOOL_POINT).coerceAtMost(FARMER_MAX_SPEED_BONUS)
        return ceil(MatchRules.FARMER_HARVEST_TICKS / (1.0 + bonus)).toInt()
    }

    // Vanilla ore-style Fortune multiplier, applied to the harvest's own base yield.
    private fun fortuneYield(holder: LivingEntity, hoe: ItemStack, base: Int): Int {
        val fortune = enchantmentLevel(holder, hoe, Enchantments.FORTUNE)
        return if (fortune == 0) base else base * holder.random.nextInt(fortune + 2).coerceAtLeast(1)
    }

    private fun dropYield(level: ServerLevel, pos: BlockPos, item: Item, amount: Int) {
        var remaining = amount
        while (remaining > 0) {
            val stack = item.defaultInstance
            val count = minOf(remaining, stack.maxStackSize)
            stack.count = count
            Block.popResource(level, pos, stack)
            remaining -= count
        }
    }

    fun grow(site: SiteCoreBlockEntity, level: ServerLevel, stages: Int = 1): Boolean {
        var grew = false
        for (pos in site.partPositions) {
            val crop = cropOf(level, pos) ?: continue
            if (crop.age >= crop.block.maxAge) continue
            show(level, pos, crop.block.getStateForAge((crop.age + stages).coerceAtMost(crop.block.maxAge)))
            grew = true
        }
        return grew
    }

    fun deposit(site: SiteCoreBlockEntity, unit: SummonedVillager): Boolean {
        val inventory = unit.inventory
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.WHEAT)) continue
            val remaining = TeamWarehouses.deposit(site.team, stack)
            inventory.setItem(slot, remaining)
            if (!remaining.isEmpty) return false
        }
        return true
    }

    fun dropStored(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (site.buildingId != Buildings.FARMLAND.id) return
        Containers.dropContents(level, site.blockPos, site.storage)
        site.storage.clearContent()
    }

    private fun claimed(level: ServerLevel, pos: BlockPos, seeker: SummonedVillager): Boolean =
        SummonedUnits.all().any { unit ->
            val villager = unit as? SummonedVillager ?: return@any false
            villager !== seeker &&
                villager.isAlive &&
                villager.level() === level &&
                villager.unemployed() &&
                villager.mind.callDestination() == pos
        }

    private fun nearestSeeker(level: ServerLevel, team: String, site: SiteCoreBlockEntity): SummonedVillager? {
        val origin = Vec3.atCenterOf(site.blockPos)
        return SummonedUnits.all().mapNotNull { unit ->
            val villager = unit as? SummonedVillager ?: return@mapNotNull null
            if (!villager.isAlive || villager.level() !== level) return@mapNotNull null
            if (!villager.unemployed() || villager.summonedTeam != team || villager.mind.called() || BridgeRepair.isBusy(villager) || MineralReactorCapture.isBusy(villager)) return@mapNotNull null
            if (villager.workSiteDeferred(site.blockPos)) return@mapNotNull null
            villager
        }.minWithOrNull(
            compareBy<SummonedVillager> { Relay.bucket(origin.distanceTo(it.position())) }
                .thenBy { it.health }
                .thenBy { it.id },
        )
    }

    private fun worked(site: SiteCoreBlockEntity, level: ServerLevel): Boolean =
        hasCaretaker(level, site, except = null)

    private fun workSite(villager: SummonedVillager, level: ServerLevel): BlockPos? {
        val origin = villager.position()
        val team = villager.summonedTeam
        if (villager.wheatFull()) return nearestFriendly(level, team, origin)?.blockPos
        val wheat = nearestWheat(level, team, origin)
        if (wheat != null) return wheat.core.blockPos
        return nearestFriendly(level, team, origin)?.blockPos
    }

    private fun liveFarmland(core: SiteCoreBlockEntity, level: ServerLevel, team: String): Boolean =
        core.level === level &&
            !core.isRemoved &&
            core.health > 0 &&
            core.buildingId == Buildings.FARMLAND.id &&
            core.team.isNotEmpty() &&
            core.team == team

    private fun cropOf(level: ServerLevel, pos: BlockPos): CropView? {
        val state = wheatState(level, pos) ?: return null
        val crop = state.block as? CropBlock ?: return null
        if (!state.`is`(Blocks.WHEAT)) return null
        val age = crop.getAge(state)
        return CropView(state, crop, age, crop.isMaxAge(state))
    }

    private fun hoeToolSpeed(holder: LivingEntity, stack: ItemStack): Float {
        val tool = stack.get(DataComponents.TOOL)
        var speed = 1f
        if (tool != null) {
            for (rule in tool.rules) {
                if (!rule.speed.isPresent) continue
                val value = rule.speed.get()
                if (value > speed) speed = value
            }
        }
        if (speed > 1f) {
            val efficiency = enchantmentLevel(holder, stack, Enchantments.EFFICIENCY)
            if (efficiency > 0) speed += efficiency * efficiency + 1
        }
        return speed
    }

    private fun enchantmentLevel(holder: LivingEntity, stack: ItemStack, enchantment: net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment>): Int {
        val enchants = stack.get(DataComponents.ENCHANTMENTS) ?: return 0
        val key = holder.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(enchantment).orElse(null) ?: return 0
        return enchants.getLevel(key)
    }

    private fun wheatState(level: ServerLevel, pos: BlockPos): BlockState? {
        val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity
        if (entity != null) return entity.appearance
        val state = level.getBlockState(pos)
        return if (state.`is`(Blocks.WHEAT)) state else null
    }

    private fun show(level: ServerLevel, pos: BlockPos, appearance: BlockState) {
        val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity
        if (entity != null) {
            entity.appearance = appearance
            entity.setChanged()
            for (player in level.players()) {
                if (player.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) <= 64.0 * 64.0) {
                    player.connection.send(ClientboundBlockUpdatePacket(pos, appearance))
                }
            }
            return
        }
        if (level.getBlockState(pos).block is CropBlock) {
            level.setBlock(pos, appearance, Block.UPDATE_ALL)
        }
    }

    data class WheatPlot(val core: SiteCoreBlockEntity, val pos: BlockPos, val state: BlockState, val block: CropBlock)

    private data class CropView(val state: BlockState, val block: CropBlock, val age: Int, val mature: Boolean)
}
