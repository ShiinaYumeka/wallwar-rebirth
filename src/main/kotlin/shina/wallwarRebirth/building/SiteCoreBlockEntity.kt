package shina.wallwarRebirth.building

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import shina.wallwarRebirth.world.ArenaRuntime
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Container
import net.minecraft.world.Containers
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showTitle
import java.util.*

class SiteCoreBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ModSites.TYPE, pos, state), CrossbowSite {
    override var buildingId: String = ""
    var buildingLevel: Int = 0
    var health: Int = 0
    var team: String = ""
    var facing: String = Direction.SOUTH.serializedName
    var age: Int = 0
    var fallAge: Int = 0
    internal var colony: HiveColony? = null
    var actionAge: Int = 0
    var weaponCooldown: Int = 0
    var producedMonster: String = "zombie"
    var marching: Boolean = true
    var holding: Boolean = false
    internal var towerId: UUID? = null
    var holdEpoch: Int = 0
    var holdAnchor: BlockPos? = null
    var eggReleaseAge: Int = 0
    var healthDisplayId: UUID? = null
    override var crossbowId: UUID? = null
    var reinforce: ItemStack = ItemStack.EMPTY
    var reinforceMineral: String = ""
    var reinforceTwo: ItemStack = ItemStack.EMPTY
    var reinforceTwoMineral: String = ""
    var diffuse: ItemStack = ItemStack.EMPTY
    var gunner: UUID? = null
    var healAge: Int = 0
    internal var baseLastStandLevel = 0
    internal var baseLastStandDrainAge = 0
    internal val baseLastStandRecipients = HashSet<UUID>()
    var releaseCount: Int = 0
    var lastHurtAge: Int = -1
    var wallHealedGameTime: Long = -1L
    internal var retryProductionAt = 0
    var dripAge: Int = 0
    val barracksStock: MutableList<String> = ArrayList()
    val dripQueue: MutableList<String> = ArrayList()
    internal var reflecting = false
    internal var relocating = false
    internal var dropModulesOnRemove = false
    internal var commandPost = false
    internal var commandOwner: UUID? = null
    internal var edgarBarracks = false
    internal var treasureReactor = false
    internal var lordFortified = false
    internal var defenseFormationUntil = 0L
    internal var echoing = false
    private val parts = SiteParts(blockPos)
    val partPositions: MutableList<BlockPos> get() = parts
    internal val partBounds get() = parts.bounds
    internal var shapedPartsReady = false
    internal val coveredBelow: MutableList<CoveredBlock> = ArrayList()
    internal val mineralAges: MutableMap<String, Int> = HashMap()
    var crystalFurnaceOn: Boolean = false
    var crystalFurnaceTicks: Int = 0
    var crystalFurnaceIron: Int = 0
    var crystalFurnaceCopper: Int = 0
    var granaryFood: Int = 0
    var granaryFoodTicks: Int = 0
    internal val brewing = BrewingState()
    var libraryBooks: Int = 0
    var libraryShelves: Int = 0
    var librarySupplyShelves: Boolean = false
    var enchantBookshelves: Int = 0
    var enchantAutoOn: Boolean = true
    var enchantScanAge: Int = 0
    val storage: SimpleContainer = SimpleContainer(STORAGE_SIZE).also { container ->
        container.addListener { setChanged() }
    }
    val barracksMaterials: SimpleContainer = SimpleContainer(BARRACKS_MATERIALS).also { container ->
        container.addListener { setChanged() }
    }
    val barracksEggs: SimpleContainer = SimpleContainer(BARRACKS_EGGS).also { container ->
        container.addListener { setChanged() }
    }
    internal val deferredDrops = ArrayList<ItemStack>()
    private var appearanceColor: DyeColor? = null
    private var appearanceRetryAt = 0L

    fun serverTick(level: ServerLevel) {
        if (deferredDrops.isNotEmpty()) {
            val pos = blockPos
            for (stack in deferredDrops) {
                Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, stack)
            }
            deferredDrops.clear()
        }
        val definition = Buildings.byId(buildingId) ?: return
        if (buildingId == Buildings.FARMLAND.id) FarmlandWork.ensureRealParts(this, level)
        BuildingStyles.ensureRealParts(this, level)
        if (buildingLevel <= 0) return
        refreshTeamAppearance(level, definition)
        fallAge++
        if (fallAge >= MatchRules.BUILDING_FALL_TICKS) {
            fallAge = 0
            setChanged()
            if (descend(level, definition)) return
        }
        if (buildingId == Buildings.TOWER.id) TowerCrossbows.ensure(this, level)
        CrystalFurnaceWork.tick(this, level)
        if (buildingId == Buildings.BREWING_SHED.id && level.dimension() == MatchRules.DIMENSION && Match.phase == Match.Phase.SETTLE) {
            AgricultureWork.cancelBrewing(this, level)
        }
        if (Match.frozen(level) || Ports.buildingRules.isFrozen(level, blockPos)) {
            HealthBars.tick(this, level, definition)
            return
        }
        age++
        DefenseFormation.tick(this, level)
        var produced = false
        for (mineral in definition.minerals()) {
            if (buildingId == Buildings.MINERAL_REACTOR.id && team.isEmpty()) continue
            val interval = intervalOf(mineral) ?: continue
            val key = itemKey(mineral.item)
            val next = (mineralAges[key] ?: 0) + 1
            if (next >= interval) {
                mineralAges[key] = 0
                produced = true
                val hit = rolled(level, mineral)
                if (hit) {
                    val stack = ItemStack(mineral.item, outputCount(mineral))
                    if (buildingId == Buildings.BASE.id || buildingId == Buildings.MINERAL_REACTOR.id) {
                        TeamWarehouses.acceptAll(team, stack)
                    } else {
                        offer(stack)
                    }
                }
            } else {
                mineralAges[key] = next
            }
        }
        if (produced || age % 20 == 0) setChanged()
        BaseLastStand.tick(this, level)
        if (isRemoved) return
        BuildingCombat.tick(this, level)
        AgricultureWork.tick(this, level)
        HealthBars.tick(this, level, definition)
    }

    fun assign(
        definition: BuildingDefinition,
        replace: Boolean,
        teamName: String,
        facing: Direction,
        raised: Boolean = false,
        initialLevel: Int = 1,
        independent: Boolean = false,
        farmSpacing: Double = MatchRules.FARMLAND_PLACEMENT_SPACING,
    ): String? {
        if (!replace && buildingId.isNotEmpty()) return "已经选定"
        val world = level as? ServerLevel ?: return "这个位置不能放置"
        if (definition.category == BuildingCategory.WONDER && wonderOnMap(world)) return "全图已经有一座奇观"
        if (definition.teamUnique && SuperWeapons.placed(world, teamName, definition.id, this)) {
            return "本队已有一座${definition.displayName}"
        }
        val lift = if (raised) 0 else BuildingStyles.coreLift(world, definition, initialLevel, facing)
        val origin = if (lift > 0) blockPos.above(lift) else blockPos
        val refusal = BuildingPlacement.rejection(
            world, origin, definition, initialLevel, facing, teamName, independent,
            except = if (lift > 0) blockPos else null, farmSpacing = farmSpacing,
        )
        if (refusal != null) return refusal
        if (lift > 0) {
            val moved = raiseCore(world, lift) ?: return "这个位置不能放置"
            val error = moved.assign(definition, replace, teamName, facing, raised = true, initialLevel = initialLevel, independent = independent, farmSpacing = farmSpacing)
            if (error != null) {
                world.setBlock(moved.blockPos, Blocks.AIR.defaultBlockState(), CLEAR_MOVED)
                return error
            }
            BuildingPlacement.settle(world, moved, lift)
            return null
        }
        buildingId = definition.id
        buildingLevel = initialLevel
        health = definition.maxHealth(initialLevel)
        team = teamName
        this.facing = facing.serializedName
        age = 0
        fallAge = 0
        colony?.recall()
        colony = if (definition.id == Buildings.HIVE.id) HiveColony() else null
        actionAge = BuildingCombat.initialActionAge(definition)
        weaponCooldown = SuperWeapons.cooldownTicks(definition, initialLevel)
        edgarBarracks = false
        treasureReactor = false
        lordFortified = false
        defenseFormationUntil = 0L
        producedMonster = defaultMonster(definition)
        marching = true
        holding = false
        towerId = if (definition.id == Buildings.PILLAGER.id) UUID.randomUUID() else null
        holdEpoch = 0
        holdAnchor = null
        eggReleaseAge = 0
        Containers.dropContents(world, blockPos, barracksMaterials as Container)
        Containers.dropContents(world, blockPos, barracksEggs as Container)
        barracksMaterials.clearContent()
        barracksEggs.clearContent()
        mineralAges.clear()
        CrystalFurnaceWork.reset(this)
        granaryFood = 0
        granaryFoodTicks = 0
        brewing.clear()
        libraryBooks = 0
        libraryShelves = 0
        librarySupplyShelves = false
        enchantBookshelves = 0
        enchantAutoOn = true
        enchantScanAge = 0
        clearModules()
        partPositions.clear()
        partPositions.addAll(
            BuildingStyles.apply(world, blockPos, definition, buildingLevel, facing, emptyList(), { pos, state -> rememberCovered(pos, state) }),
        )
        setChanged()
        ArenaRuntime.constructionTerrain(world)?.decorations?.let { decorations ->
            val cells = BuildingFootprints.cells(definition, blockPos, facing)
            val low = partPositions.minOfOrNull { it.y } ?: blockPos.y
            val high = partPositions.maxOfOrNull { it.y } ?: blockPos.y
            decorations.clearFootprint(world, cells, minOf(low, blockPos.y), maxOf(high, blockPos.y + 2))
        }
        if (!raised) BuildingPlacement.settle(world, this, 0)
        return null
    }

    private fun raiseCore(world: ServerLevel, lift: Int): SiteCoreBlockEntity? {
        val to = blockPos.above(lift)
        if (world.isOutsideBuildHeight(to)) return null
        val carried = world.getBlockState(blockPos)
        if (carried.block !is SiteCoreBlock) return null
        val occupant = world.getBlockState(to)
        if (!occupant.isAir && !BuildingStyles.isNonSolid(world, to) && !ArenaRuntime.replaceableDecoration(world, to)) return null
        world.setBlock(to, carried, Block.UPDATE_ALL)
        world.setBlock(blockPos, Blocks.AIR.defaultBlockState(), CLEAR_MOVED)
        return world.getBlockEntity(to) as? SiteCoreBlockEntity
    }

    override fun facingDirection(): Direction = Direction.byName(facing) ?: Direction.SOUTH

    override fun crossbowPos(): BlockPos = blockPos

    override fun crossbowLevel(): Level? = level

    fun isAlly(player: Player): Boolean = team.isNotEmpty() && (player.team?.name ?: "") == team

    internal fun canManage(player: ServerPlayer): Boolean {
        val world = player.level()
        return level === world && player.isAlive && !player.isSpectator && isAlly(player) &&
            !isRemoved && health > 0 && world.getBlockEntity(blockPos) === this
    }

    fun maxHealth(definition: BuildingDefinition): Int {
        val lordBonus = if (lordFortified) MatchRules.LORD_TOWER_HEALTH_BONUS else 0
        val moduleBonus = when {
            definition.id == Buildings.TESLA.id && !reinforceTwo.isEmpty -> MatchRules.TESLA_REINFORCE_TWO_HEALTH
            definition.id == Buildings.MINERAL_REACTOR.id && !reinforce.isEmpty -> MatchRules.MINERAL_REACTOR_REINFORCE_HEALTH
            else -> 0
        }
        return definition.maxHealth(buildingLevel) + lordBonus + moduleBonus
    }

    internal fun applyLordFortification() {
        if (lordFortified || !DefenseFormation.supports(buildingId)) return
        lordFortified = true
        health += MatchRules.LORD_TOWER_HEALTH_BONUS
        setChanged()
    }

    internal fun canBeTargetedBySummons(now: Long): Boolean = now >= defenseFormationUntil

    fun encloses(pos: BlockPos): Boolean = parts.encloses(pos)

    fun damage(amount: Int, struck: BlockPos = blockPos, attackerName: String? = null, attacker: LivingEntity? = null) {
        storedDamage(amount, struck, attackerName, attacker)
    }

    fun installBase(teamName: String, facing: Direction, raised: Boolean = false) {
        val world = level as? ServerLevel
        if (!raised && world != null) {
            val lift = BuildingStyles.coreLift(world, Buildings.BASE, 1, facing)
            if (lift > 0) {
                val moved = raiseCore(world, lift)
                if (moved != null) {
                    moved.installBase(teamName, facing, raised = true)
                    BuildingPlacement.settle(world, moved, lift)
                    return
                }
            }
        }
        buildingId = Buildings.BASE.id
        buildingLevel = 1
        health = Buildings.BASE.maxHealth(1)
        team = teamName
        baseLastStandLevel = 0
        baseLastStandDrainAge = 0
        baseLastStandRecipients.clear()
        this.facing = facing.serializedName
        partPositions.clear()
        coveredBelow.clear()
        if (world != null) {
            partPositions.addAll(
                BuildingStyles.apply(world, blockPos, Buildings.BASE, 1, facing, emptyList(), { pos, state -> rememberCovered(pos, state) }),
            )
        }
        setChanged()
        if (!raised) {
            val settled = level as? ServerLevel
            if (settled != null) BuildingPlacement.settle(settled, this, 0)
        }
    }

    fun installMineralReactor(facing: Direction, raised: Boolean = false) {
        val world = level as? ServerLevel
        if (!raised && world != null) {
            val lift = BuildingStyles.coreLift(world, Buildings.MINERAL_REACTOR, 3, facing)
            if (lift > 0) {
                val moved = raiseCore(world, lift)
                if (moved != null) {
                    moved.installMineralReactor(facing, raised = true)
                    BuildingPlacement.settle(world, moved, lift)
                    return
                }
            }
        }
        buildingId = Buildings.MINERAL_REACTOR.id
        buildingLevel = 3
        health = Buildings.MINERAL_REACTOR.maxHealth(3)
        team = ""
        treasureReactor = false
        this.facing = facing.serializedName
        age = 0
        fallAge = 0
        mineralAges.clear()
        clearModules()
        partPositions.clear()
        coveredBelow.clear()
        if (world != null) {
            partPositions.addAll(
                BuildingStyles.apply(world, blockPos, Buildings.MINERAL_REACTOR, 3, facing, emptyList(), { pos, state -> rememberCovered(pos, state) }),
            )
        }
        setChanged()
        if (!raised) {
            val settled = level as? ServerLevel
            if (settled != null) BuildingPlacement.settle(settled, this, 0)
        }
    }

    private fun wonderOnMap(world: ServerLevel): Boolean =
        SiteCores.all().any { core ->
            core.level === world &&
                !core.isRemoved &&
                core.blockPos != blockPos &&
                Buildings.byId(core.buildingId)?.category == BuildingCategory.WONDER
        }

    fun damageFromMonster(attacker: LivingEntity, attackerTeam: String, amount: Int, struck: BlockPos, attackerName: String) {
        storedDamageFromMonster(attacker, attackerTeam, amount, struck, attackerName)
    }

    fun destroy() {
        storedDestroy()
    }

    override fun setLevel(level: Level) {
        if (this.level !== level) SiteCores.remove(this)
        super.setLevel(level)
        if (!level.isClientSide) SiteCores.add(this)
    }

    override fun setRemoved() {
        colony?.recall()
        SiteCores.remove(this)
        super.setRemoved()
    }

    internal fun refreshTeamAppearance(level: ServerLevel, definition: BuildingDefinition) {
        val color = BuildingTeamColors.dye(level, team)
        if (appearanceColor == color && level.gameTime < appearanceRetryAt) return
        appearanceColor = color
        appearanceRetryAt = if (BuildingStyles.refreshTeamColors(level, this, definition, color)) {
            Long.MAX_VALUE
        } else {
            level.gameTime + MatchRules.TICKS_PER_SECOND
        }
    }

    fun demolish(player: ServerPlayer): Boolean = storedDemolish(player)

    fun tryUpgrade(player: ServerPlayer): Boolean {
        if (isRemoved || health <= 0) return false
        val definition = Buildings.byId(buildingId) ?: return false
        if (buildingLevel >= definition.maxLevel) {
            player.sendSystemMessage(Component.literal("已满级"))
            return false
        }
        val next = definition.upgradeTo(buildingLevel + 1) ?: return false
        val warehouse = TeamWarehouses.of(team)
        if (!InventoryCosts.has(player, storage, warehouse, next.costs)) {
            player.sendSystemMessage(Component.literal("材料不足"))
            return false
        }
        val world = level as? ServerLevel ?: return false
        if (!BuildingStyles.hasUpgradeLayout(world, definition, next.toLevel)) {
            player.sendSystemMessage(Component.literal("缺少升级所需的建筑样式"))
            return false
        }
        BuildingStyles.replacementRejection(world, this, definition, next.toLevel)?.let {
            player.sendSystemMessage(Component.literal(it))
            return false
        }
        InventoryCosts.take(player, storage, warehouse, next.costs)
        if (buildingId == Buildings.WALL.id) {
            ProfessionEffects.refundWallUpgrade(player, next.costs)
        }
        val oldCooldown = if (SuperWeapons.isSuperWeapon(definition.id)) {
            SuperWeapons.cooldownTicks(definition, buildingLevel)
        } else {
            0
        }
        buildingLevel += 1
        if (oldCooldown > 0) {
            val cut = oldCooldown - SuperWeapons.cooldownTicks(definition, buildingLevel)
            if (cut > 0) weaponCooldown = (weaponCooldown - cut).coerceAtLeast(0)
        }
        if (definition.id != Buildings.BASE.id) {
            val maxHealth = maxHealth(definition)
            health = minOf(maxHealth, health + maxHealth / 2)
        }
        sanitizeMinerals(definition)
        val previous = partPositions.toList()
        partPositions.clear()
        partPositions.addAll(
            BuildingStyles.apply(world, blockPos, definition, buildingLevel, facingDirection(), previous, { pos, state -> rememberCovered(pos, state) }),
        )
        setChanged()
        player.containerMenu.broadcastChanges()
        player.sendSystemMessage(Component.literal("${definition.displayName}已升至 $buildingLevel 级"))
        Ports.gameplayEvents.onBuildingUpgraded(this)
        return true
    }

    fun produceCycle() {
        storedProduceCycle()
    }

    fun offer(stack: ItemStack) {
        storedOffer(stack)
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        if (relocating) {
            super.preRemoveSideEffects(pos, state)
            return
        }
        val world = level
        if (world != null) {
            val server = world as? ServerLevel
            if (server != null) {
                if (buildingId == Buildings.BREWING_SHED.id) AgricultureWork.cancelBrewing(this, server)
                BarracksWork.discardStock(this, server)
                restoreCovered(server)
                CannonCrew.evict(this, server)
            }
            Containers.dropContents(world, pos, storage as Container)
            storage.clearContent()
            Containers.dropContents(world, pos, barracksMaterials as Container)
            Containers.dropContents(world, pos, barracksEggs as Container)
            barracksMaterials.clearContent()
            barracksEggs.clearContent()
            if (dropModulesOnRemove) {
                dropModule(world, pos, reinforce)
                dropModule(world, pos, reinforceTwo)
                dropModule(world, pos, diffuse)
            }
            reinforce = ItemStack.EMPTY
            reinforceTwo = ItemStack.EMPTY
            diffuse = ItemStack.EMPTY
        }
        super.preRemoveSideEffects(pos, state)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        writeState(output)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        readState(input)
    }

    fun productionLines(): List<Pair<String, Boolean>> = storedProductionLines()

    fun chooseReleaseCount(count: Int) {
        if (count !in MatchRules.BARRACKS_RELEASE_MIN..MatchRules.BARRACKS_RELEASE_MAX) return
        releaseCount = count
        setChanged()
    }

    fun moduleRefusal(slot: ModuleSlot, stack: ItemStack): String? = storedModuleRefusal(slot, stack)

    fun exchangeModule(slot: ModuleSlot, incoming: ItemStack): ItemStack = storedExchangeModule(slot, incoming)

    fun moduleActive(slot: ModuleSlot): Boolean = storedModuleActive(slot)

    fun moduleStack(slot: ModuleSlot): ItemStack = storedModuleStack(slot)

    fun holdOrigin(): BlockPos = holdAnchor ?: blockPos

    companion object {
        private const val CLEAR_MOVED = Block.UPDATE_CLIENTS or Block.UPDATE_SUPPRESS_DROPS
        const val STORAGE_SIZE = 36
        const val BARRACKS_MATERIALS = 16
        const val BARRACKS_EGGS = 12

        fun defaultMonster(definition: BuildingDefinition): String =
            if (definition.id == Buildings.PILLAGER.id) "pillager" else "zombie"

        fun itemKey(item: Item): String = BuiltInRegistries.ITEM.getKey(item).toString()

        fun secondsText(ticks: Int): String {
            val whole = ticks / 20
            val remainder = ticks % 20
            if (remainder == 0) return "$whole 秒"
            val hundredths = remainder * 5
            val fraction = hundredths.toString().padStart(2, '0').trimEnd('0')
            return "$whole.$fraction 秒"
        }
    }
}

data class CoveredBlock(val pos: BlockPos, val state: BlockState) {
    companion object {
        val CODEC: Codec<CoveredBlock> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("pos").forGetter { it.pos },
                BlockState.CODEC.fieldOf("state").forGetter { it.state },
            ).apply(instance, ::CoveredBlock)
        }
    }
}

fun ServerPlayer.reportBuilding(message: String) {
    if (message == BuildingStyles.BLOCKED) {
        showTitle(Component.literal(message).withStyle(ChatFormatting.RED))
        playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 1f, 1f)
        return
    }
    sendSystemMessage(Component.literal(message))
}

enum class ModuleSlot(val item: Item) {
    PRIMARY(shina.wallwarRebirth.item.ModItems.REINFORCE),
    SECONDARY(shina.wallwarRebirth.item.ModItems.REINFORCE_TWO),
    DIFFUSION(shina.wallwarRebirth.item.ModItems.DIFFUSION),
}

internal fun MineralOutput.describeBase(): String = describe(baseTicks)

internal fun MineralOutput.describe(ticks: Int, percent: Int = chancePercent, amount: Int = count): String {
    val every = "每 ${SiteCoreBlockEntity.secondsText(ticks)}"
    val odds = when {
        percent > 0 -> "有 $percent% 概率 "
        chance <= 1 -> ""
        else -> "有 1/$chance 概率 "
    }
    return if (odds.isEmpty()) "$every $amount 个" else "$every $odds$amount 个"
}
