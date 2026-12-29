package shina.wallwarRebirth.building
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import shina.wallwarRebirth.profession.ProfessionEffects

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LevelEvent
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar

internal fun SiteCoreBlockEntity.reflect(attacker: LivingEntity?, dealt: Int) {
    if (!moduleActive(ModuleSlot.SECONDARY) || attacker == null || !attacker.isAlive || dealt <= 0) return
    if (friendly(attacker)) return
    val world = level as? ServerLevel ?: return
    attacker.hurtServer(world, world.damageSources().thorns(attacker), MatchRules.WALL_THORNS_DAMAGE.toFloat())
}

internal fun SiteCoreBlockEntity.friendly(attacker: LivingEntity): Boolean {
    if (team.isEmpty()) return false
    val other = when (attacker) {
        is Player -> attacker.team?.name ?: ""
        is SummonedUnit -> attacker.summonedTeam
        else -> return false
    }
    return other.isNotEmpty() && other == team
}

internal fun SiteCoreBlockEntity.warnBase(attackerName: String) {
    val world = level as? ServerLevel ?: return
    val text = Component.literal("${attackerName}正在破坏我方核心 剩余生命 $health")
    val recipients = if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(world)) {
        shina.wallwarRebirth.tutorial.TutorialManager.sessionAt(blockPos)?.onlinePlayers(world.server).orEmpty()
    } else {
        world.server.playerList.players
    }
    for (player in recipients) {
        if ((player.team?.name ?: "") != team) continue
        player.showActionBar(text)
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.PLAYERS, 1f, 1f)
    }
}

internal fun SiteCoreBlockEntity.descend(level: ServerLevel, definition: BuildingDefinition): Boolean {
    if (health <= 0 || relocating) return false
    val to = blockPos.below()
    if (level.isOutsideBuildHeight(to)) return false
    val supports = supportCells(level)
    if (supports.isEmpty() || supports.any { level.isOutsideBuildHeight(it) }) return false
    if (!unsupported(level, definition, supports) || !pathClear(level)) return false
    if (BuildingStyles.replacementRejection(level, this, definition, buildingLevel, to) != null) return false
    for (pos in supports) {
        if (!level.getBlockState(pos).`is`(BlockTags.PLANKS)) continue
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
        coveredBelow.removeIf { it.pos == pos }
    }
    val parts = partPositions.toList()
    partPositions.clear()
    BuildingStyles.clearTrackedParts(level, blockPos, parts, BuildingStyles.hasRealWorldParts(definition))
    val from = blockPos
    val state = level.getBlockState(from)
    level.setBlock(to, state, Block.UPDATE_ALL)
    val moved = level.getBlockEntity(to) as? SiteCoreBlockEntity ?: return false
    moved.absorb(this)
    relocating = true
    level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
    moved.partPositions.clear()
    moved.partPositions.addAll(
        BuildingStyles.apply(level, to, definition, moved.buildingLevel, moved.facingDirection(), emptyList()) { pos, state ->
            moved.rememberCovered(pos, state)
        },
    )
    moved.repositionDisplays(level)
    shina.wallwarRebirth.monster.SummonedUnits.rebindBuilding(level, from, moved)
    moved.setChanged()
    return true
}

internal fun SiteCoreBlockEntity.supportCells(level: ServerLevel): List<BlockPos> {
    val definition = Buildings.byId(buildingId) ?: return emptyList()
    val floors = Long2IntOpenHashMap().apply { defaultReturnValue(Int.MAX_VALUE) }
    floors.put(ChunkPos.asLong(blockPos.x, blockPos.z), blockPos.y)
    for (part in partPositions) {
        val key = ChunkPos.asLong(part.x, part.z)
        if (part.y < floors.get(key)) floors.put(key, part.y)
    }
    val cells = ArrayList<BlockPos>()
    for (column in BuildingFootprints.cells(definition, blockPos, facingDirection())) {
        val lowest = floors.get(ChunkPos.asLong(column.x, column.z))
        if (lowest == Int.MAX_VALUE) continue
        val under = BlockPos(column.x, lowest - 1, column.z)
        if (level.isOutsideBuildHeight(under)) return emptyList()
        cells.add(under)
    }
    return cells
}

internal fun SiteCoreBlockEntity.pathClear(level: ServerLevel): Boolean {
    val occupied = HashSet<BlockPos>()
    occupied.add(blockPos)
    occupied.addAll(partPositions)
    for (pos in occupied) {
        val under = pos.below()
        if (under in occupied) continue
        val state = level.getBlockState(under)
        if (state.`is`(BlockTags.PLANKS) || BuildingStyles.isNonSolid(level, under)) continue
        return false
    }
    return true
}

internal fun unsupported(level: ServerLevel, definition: BuildingDefinition, supports: List<BlockPos>): Boolean {
    if (definition.footprint == Footprint.SQUARE_1 && supports.size == 1) {
        val state = level.getBlockState(supports[0])
        if (state.`is`(BlockTags.PLANKS)) {
            val under = supports[0].below()
            if (level.isOutsideBuildHeight(under)) return false
            val below = level.getBlockState(under)
            return below.`is`(BlockTags.PLANKS) || BuildingStyles.isNonSolid(level, under)
        }
    }
    return supports.all { pos ->
        val state = level.getBlockState(pos)
        state.`is`(BlockTags.PLANKS) || BuildingStyles.isNonSolid(level, pos)
    }
}

internal fun SiteCoreBlockEntity.absorb(from: SiteCoreBlockEntity) {
    buildingId = from.buildingId
    buildingLevel = from.buildingLevel
    health = from.health
    team = from.team
    facing = from.facing
    age = from.age
    fallAge = 0
    from.colony?.recall()
    colony = from.colony
    from.colony = null
    actionAge = from.actionAge
    weaponCooldown = from.weaponCooldown
    producedMonster = from.producedMonster
    commandPost = from.commandPost
    commandOwner = from.commandOwner
    edgarBarracks = from.edgarBarracks
    treasureReactor = from.treasureReactor
    lordFortified = from.lordFortified
    defenseFormationUntil = from.defenseFormationUntil
    marching = from.marching
    holding = from.holding
    towerId = from.towerId
    holdEpoch = from.holdEpoch
    holdAnchor = from.holdAnchor?.immutable()
    eggReleaseAge = from.eggReleaseAge
    healthDisplayId = from.healthDisplayId
    crossbowId = from.crossbowId
    reinforce = from.reinforce.copy()
    reinforceMineral = from.reinforceMineral
    reinforceTwo = from.reinforceTwo.copy()
    reinforceTwoMineral = from.reinforceTwoMineral
    diffuse = from.diffuse.copy()
    gunner = from.gunner
    healAge = from.healAge
    baseLastStandLevel = from.baseLastStandLevel
    baseLastStandDrainAge = from.baseLastStandDrainAge
    baseLastStandRecipients.clear()
    baseLastStandRecipients.addAll(from.baseLastStandRecipients)
    releaseCount = from.releaseCount
    lastHurtAge = from.lastHurtAge
    wallHealedGameTime = from.wallHealedGameTime
    dripAge = from.dripAge
    barracksStock.clear()
    barracksStock.addAll(from.barracksStock)
    dripQueue.clear()
    dripQueue.addAll(from.dripQueue)
    coveredBelow.clear()
    coveredBelow.addAll(from.coveredBelow)
    mineralAges.clear()
    mineralAges.putAll(from.mineralAges)
    crystalFurnaceOn = from.crystalFurnaceOn
    crystalFurnaceTicks = from.crystalFurnaceTicks
    crystalFurnaceIron = from.crystalFurnaceIron
    crystalFurnaceCopper = from.crystalFurnaceCopper
    granaryFood = from.granaryFood
    granaryFoodTicks = from.granaryFoodTicks
    brewing.copyFrom(from.brewing)
    libraryBooks = from.libraryBooks
    libraryShelves = from.libraryShelves
    librarySupplyShelves = from.librarySupplyShelves
    enchantBookshelves = from.enchantBookshelves
    enchantAutoOn = from.enchantAutoOn
    enchantScanAge = from.enchantScanAge
    copyItems(from.storage, storage)
    copyItems(from.barracksMaterials, barracksMaterials)
    copyItems(from.barracksEggs, barracksEggs)
}

internal fun copyItems(from: SimpleContainer, to: SimpleContainer) {
    for (slot in 0 until to.containerSize) {
        val stack = if (slot < from.containerSize) from.getItem(slot).copy() else ItemStack.EMPTY
        to.setItem(slot, stack)
    }
}

internal fun SiteCoreBlockEntity.repositionDisplays(level: ServerLevel) {
    healthDisplayId?.let { id ->
        val label = level.getEntity(id) as? BuildingHealthLabel ?: return@let
        label.corePos = blockPos
        label.snapTo(blockPos.x + 0.5, blockPos.y + 1.2, blockPos.z + 0.5, 0f, 0f)
    }
    crossbowId?.let { id ->
        val crossbow = level.getEntity(id) as? TowerCrossbow ?: return@let
        crossbow.corePos = blockPos
        crossbow.snapTo(blockPos.x + 0.5, blockPos.y + 1.02, blockPos.z + 0.5, crossbow.yRot, 0f)
    }
}

internal fun SiteCoreBlockEntity.storedDamage(amount: Int, struck: BlockPos = blockPos, attackerName: String? = null, attacker: LivingEntity? = null) {
    if (amount <= 0 || isRemoved || buildingId.isEmpty() || health <= 0) return
    val world = level as? ServerLevel
    if (attacker is SummonedUnit && world != null && !canBeTargetedBySummons(world.gameTime)) return
    val effective = Ports.buildingRules.clampDamage(this, amount)
    if (world != null) {
        val state = world.getBlockState(struck)
        world.levelEvent(null, LevelEvent.PARTICLES_DESTROY_BLOCK, struck, Block.getId(state))
    }
    if (effective <= 0) return
    if (commandPost && buildingId == Buildings.BARRACKS.id && !echoing) {
        echoing = true
        try {
            echoCommandPost(effective, attackerName, attacker)
        } finally {
            echoing = false
        }
        return
    }
    val before = health
    health -= effective
    if (buildingId == Buildings.MINERAL_REACTOR.id && team.isEmpty() && health < MatchRules.MINERAL_REACTOR_NEUTRAL_MIN_HEALTH) {
        health = minOf(before, MatchRules.MINERAL_REACTOR_NEUTRAL_MIN_HEALTH)
    }
    if (health < 0) health = 0
    val dealt = before - health
    if (dealt > 0 && buildingId == Buildings.SCARECROW.id) lastHurtAge = age
    if (dealt > 0 && buildingId == Buildings.WALL.id) {
        lastHurtAge = age
        if (!reflecting) {
            reflecting = true
            try {
                reflect(attacker, dealt)
            } finally {
                reflecting = false
            }
        }
    }
    if (attackerName != null && buildingId == Buildings.BASE.id) warnBase(attackerName)
    setChanged()
    if (health == 0) {
        if (buildingId == Buildings.BASE.id && world != null) Ports.match.onBaseFallen(world, team)
        ProfessionEffects.rewardWrecker(this, attacker as? Player)
        ProfessionEffects.rewardConqueror(this, attacker as? Player)
        Ports.gameplayEvents.onBuildingDestroyed(this)
        val defenders = colony
        colony = null
        destroy()
        if (world != null) defenders?.release(world, blockPos, team, buildingLevel)
    }
}

internal fun SiteCoreBlockEntity.storedDamageFromMonster(attacker: LivingEntity, attackerTeam: String, amount: Int, struck: BlockPos, attackerName: String) {
    if (attackerTeam == team) return
    val world = level ?: return
    if (!canBeTargetedBySummons(world.gameTime)) return
    if (BuildingStyles.monsterIgnoresPart(this, struck)) return
    val bonus = (attacker as? shina.wallwarRebirth.monster.SummonedZombie)?.buildingDamageBonus ?: 0
    damage(amount + bonus, struck, attackerName, attacker)
}

internal fun SiteCoreBlockEntity.storedDestroy() {
    val world = level as? ServerLevel ?: return
    if (isRemoved || world.getBlockEntity(blockPos) !== this) return
    HealthBars.discard(this)
    TowerCrossbows.discard(this)
    BarracksWork.discardStock(this, world)
    FarmlandWork.dropStored(this, world)
    CrystalFurnaceWork.abortAndDrop(this, world)
    EnchantingTableWork.dropBooksOnDestroy(this, world)
    AgricultureWork.destroy(this, world)
    val parts = partPositions.toList()
    partPositions.clear()
    BuildingStyles.clearTrackedParts(
        world,
        blockPos,
        parts,
        Buildings.byId(buildingId)?.let { BuildingStyles.hasRealWorldParts(it) } == true,
    )
    restoreCovered(world)
    if (world.getBlockState(blockPos).block is SiteCoreBlock) {
        world.setBlock(blockPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
    }
}

internal fun SiteCoreBlockEntity.storedDemolish(player: ServerPlayer): Boolean {
    val world = level as? ServerLevel ?: return false
    if (player.level() !== world || !player.isAlive || player.isSpectator) return false
    if (isRemoved || health <= 0 || world.getBlockEntity(blockPos) !== this) return false
    if (Ports.buildingRules.blocksDemolish(player, this)) {
        player.sendSystemMessage(Component.literal("教程引导期间暂不允许拆除己方建筑"))
        return false
    }
    val definition = Buildings.byId(buildingId) ?: return false
    if (definition.category != BuildingCategory.NORMAL) {
        player.sendSystemMessage(Component.literal("不能拆除"))
        return false
    }
    if (buildingId == Buildings.MINERAL_REACTOR.id) {
        if (team.isEmpty() || player.team?.name != team) {
            player.sendSystemMessage(Component.literal("只有占领方可以拆除"))
            return false
        }
    } else if (team.isNotEmpty() && player.team?.name != team) {
        player.sendSystemMessage(Component.literal("只有同队可以拆除"))
        return false
    }
    dropModulesOnRemove = true
    val marks = ArrayList<BlockPos>()
    marks.add(blockPos)
    marks.addAll(partPositions)
    destroy()
    for (pos in marks) {
        world.sendParticles(ParticleTypes.EXPLOSION, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 1, 0.0, 0.0, 0.0, 0.0)
    }
    return true
}

private fun SiteCoreBlockEntity.echoCommandPost(dealt: Int, attackerName: String?, attacker: LivingEntity?) {
    val world = level as? ServerLevel ?: return
    val base = SiteCores.all().firstOrNull { site ->
        site.level === world && !site.isRemoved && site.team == team && site.buildingId == Buildings.BASE.id && site.health > 0
    } ?: return
    base.damage(dealt * MatchRules.COMMAND_POST_ECHO, base.blockPos, attackerName, attacker)
}

