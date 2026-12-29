package shina.wallwarRebirth.building

import com.mojang.serialization.Codec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.UUIDUtil
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.SimpleContainer
import shina.wallwarRebirth.rules.MatchRules
import java.util.UUID

internal fun SiteCoreBlockEntity.rememberCovered(pos: BlockPos, state: BlockState) {
    if (coveredBelow.any { it.pos == pos }) return
    coveredBelow.add(CoveredBlock(pos, state))
}

internal fun SiteCoreBlockEntity.restoreCovered(world: ServerLevel) {
    if (coveredBelow.isEmpty()) return
    val pending = coveredBelow.toList()
    coveredBelow.clear()
    for ((pos, state1) in pending) {
        if (world.isOutsideBuildHeight(pos)) continue
        val state = world.getBlockState(pos)
        val cleared = state.isAir ||
            state.block is SiteStructureBlock ||
            state.block is SiteCoreBlock
        if (!cleared) continue
        world.setBlock(
            pos,
            state1,
            Block.UPDATE_ALL,
        )
    }
}

internal fun readIds(input: ValueInput, key: String, into: MutableList<String>) {
    val ids = input.read(key, Codec.STRING.listOf()).orElse(emptyList()) ?: return
    for (id in ids) {
        if (id != null) into.add(id)
    }
}

internal fun SiteCoreBlockEntity.readContainer(input: ValueInput, key: String, container: SimpleContainer) {
    container.clearContent()
    val items = input.read(key, ItemStack.OPTIONAL_CODEC.listOf()).orElse(emptyList()) ?: return
    items.forEachIndexed { slot, stack ->
        if (stack.isEmpty) return@forEachIndexed
        if (slot < container.containerSize) container.setItem(slot, stack)
        else deferredDrops.add(stack.copy())
    }
}

internal fun SiteCoreBlockEntity.writeState(output: ValueOutput) {
    output.putString("Building", buildingId)
    output.putInt("Level", buildingLevel)
    output.putInt("Health", health)
    output.putString("Team", team)
    output.putString("Facing", facing)
    output.putInt("Age", age)
    output.putInt("FallAge", fallAge)
    colony?.let { output.putIntArray("HiveRest", it.snapshot()) }
    output.putInt("ActionAge", actionAge)
    output.putInt("WeaponCooldown", weaponCooldown)
    output.putString("ProducedMonster", producedMonster)
    output.putBoolean("Marching", marching)
    output.putBoolean("CommandPost", commandPost)
    output.putString("CommandOwner", commandOwner?.toString() ?: "")
    output.putBoolean("EdgarBarracks", edgarBarracks)
    if (treasureReactor) output.putBoolean("TreasureReactor", true)
    if (lordFortified) output.putBoolean("LordFortified", true)
    if (defenseFormationUntil > 0) output.putLong("DefenseFormationUntil", defenseFormationUntil)
    output.putBoolean("Holding", holding)
    towerId?.let { output.store("TowerId", UUIDUtil.CODEC, it) }
    output.putInt("HoldEpoch", holdEpoch)
    output.putBoolean("HasHoldAnchor", holdAnchor != null)
    holdAnchor?.let { anchor ->
        output.putInt("HoldAnchorX", anchor.x)
        output.putInt("HoldAnchorY", anchor.y)
        output.putInt("HoldAnchorZ", anchor.z)
    }
    output.putInt("EggReleaseAge", eggReleaseAge)
    output.putString("HealthDisplay", healthDisplayId?.toString() ?: "")
    output.putString("Crossbow", crossbowId?.toString() ?: "")
    output.putString("ReinforceMineral", reinforceMineral)
    output.putString("ReinforceTwoMineral", reinforceTwoMineral)
    output.store("Reinforce", ItemStack.OPTIONAL_CODEC, reinforce)
    output.store("ReinforceTwo", ItemStack.OPTIONAL_CODEC, reinforceTwo)
    if (buildingId == Buildings.TESLA.id && !reinforceTwo.isEmpty) {
        output.putBoolean("TeslaReinforceHealthApplied", true)
    }
    output.store("Diffuse", ItemStack.OPTIONAL_CODEC, diffuse)
    output.putString("Gunner", gunner?.toString() ?: "")
    output.putInt("HealAge", healAge)
    if (baseLastStandLevel > 0) {
        output.putInt("BaseLastStandLevel", baseLastStandLevel)
        output.putInt("BaseLastStandDrainAge", baseLastStandDrainAge)
        output.store("BaseLastStandRecipients", UUIDUtil.CODEC.listOf(), baseLastStandRecipients.toList())
    }
    output.putInt("ReleaseCount", releaseCount)
    output.putInt("LastHurtAge", lastHurtAge)
    output.putLong("WallHealedGameTime", wallHealedGameTime)
    output.putInt("DripAge", dripAge)
    output.store("BarracksStock", Codec.STRING.listOf(), barracksStock.toList())
    output.store("DripQueue", Codec.STRING.listOf(), dripQueue.toList())
    output.store("Parts", Codec.LONG.listOf(), partPositions.map { it.asLong() })
    output.store("CoveredBelow", CoveredBlock.CODEC.listOf(), coveredBelow.toList())
    output.store("MineralAges", Codec.unboundedMap(Codec.STRING, Codec.INT), mineralAges)
    output.putBoolean("CrystalFurnaceOn", crystalFurnaceOn)
    output.putInt("CrystalFurnaceTicks", crystalFurnaceTicks)
    output.putInt("CrystalFurnaceIron", crystalFurnaceIron)
    output.putInt("CrystalFurnaceCopper", crystalFurnaceCopper)
    output.putInt("GranaryFood", granaryFood)
    output.putInt("GranaryFoodTicks", granaryFoodTicks)
    brewing.write(output)
    output.putInt("LibraryBooks", libraryBooks)
    output.putInt("LibraryShelves", libraryShelves)
    output.putBoolean("LibrarySupplyShelves", librarySupplyShelves)
    output.putInt("EnchantBookshelves", enchantBookshelves)
    output.putBoolean("EnchantAutoOn", enchantAutoOn)
    output.putInt("EnchantScanAge", enchantScanAge)
    val items = (0 until storage.containerSize).map { storage.getItem(it) }
    output.store("Storage", ItemStack.OPTIONAL_CODEC.listOf(), items)
    output.store(
        "BarracksMaterials",
        ItemStack.OPTIONAL_CODEC.listOf(),
        (0 until barracksMaterials.containerSize).map { barracksMaterials.getItem(it) },
    )
    output.store(
        "BarracksEggs",
        ItemStack.OPTIONAL_CODEC.listOf(),
        (0 until barracksEggs.containerSize).map { barracksEggs.getItem(it) },
    )
}

internal fun SiteCoreBlockEntity.readState(input: ValueInput) {
    buildingId = input.getStringOr("Building", "")
    buildingLevel = input.getIntOr("Level", 0)
    lordFortified = DefenseFormation.supports(buildingId) && input.getBooleanOr("LordFortified", false)
    defenseFormationUntil = if (DefenseFormation.supports(buildingId)) input.getLongOr("DefenseFormationUntil", 0) else 0
    team = input.getStringOr("Team", "")
    facing = input.getStringOr("Facing", Direction.SOUTH.serializedName)
    age = input.getIntOr("Age", 0)
    fallAge = input.getIntOr("FallAge", 0)
    colony?.recall()
    colony = if (buildingId == Buildings.HIVE.id) {
        buildingLevel = buildingLevel.coerceIn(1, MatchRules.HIVE_CAPACITY.size)
        val capacity = MatchRules.HIVE_CAPACITY[buildingLevel - 1]
        HiveColony(input.getIntArray("HiveRest").orElseGet { intArrayOf(0) }.take(capacity))
    } else null
    actionAge = input.getIntOr("ActionAge", 0)
    val fullCooldown = Buildings.byId(buildingId)?.let { SuperWeapons.cooldownTicks(it, buildingLevel) } ?: 0
    // A previously relocated weapon may have saved zero before its first cooldown could finish.
    val firstCooldownRemaining = (fullCooldown - age.coerceAtLeast(0)).coerceAtLeast(0)
    weaponCooldown = if (fullCooldown > 0) {
        input.getIntOr("WeaponCooldown", fullCooldown).coerceAtLeast(firstCooldownRemaining)
    } else {
        0
    }
    producedMonster = input.getStringOr("ProducedMonster", "zombie")
    marching = input.getBooleanOr("Marching", true)
    commandPost = input.getBooleanOr("CommandPost", false)
    commandOwner = input.getStringOr("CommandOwner", "").takeIf { it.isNotEmpty() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    edgarBarracks = input.getBooleanOr("EdgarBarracks", false)
    treasureReactor = buildingId == Buildings.MINERAL_REACTOR.id && team.isNotEmpty() && input.getBooleanOr("TreasureReactor", false)
    holding = input.getBooleanOr("Holding", false)
    // Both old towers and their old units lack an ID. Newly built towers always have one.
    towerId = input.read("TowerId", UUIDUtil.CODEC).orElse(null)
    holdEpoch = input.getIntOr("HoldEpoch", 0)
    holdAnchor = if (input.getBooleanOr("HasHoldAnchor", false)) {
        BlockPos(
            input.getIntOr("HoldAnchorX", 0),
            input.getIntOr("HoldAnchorY", 0),
            input.getIntOr("HoldAnchorZ", 0),
        )
    } else {
        null
    }
    eggReleaseAge = input.getIntOr("EggReleaseAge", 0)
    healthDisplayId = input.getStringOr("HealthDisplay", "").takeIf { it.isNotEmpty() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    crossbowId = input.getStringOr("Crossbow", "").takeIf { it.isNotEmpty() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    reinforceMineral = input.getStringOr("ReinforceMineral", "")
    reinforceTwoMineral = input.getStringOr("ReinforceTwoMineral", "")
    reinforce = input.read("Reinforce", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY) ?: ItemStack.EMPTY
    reinforceTwo = input.read("ReinforceTwo", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY) ?: ItemStack.EMPTY
    diffuse = input.read("Diffuse", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY) ?: ItemStack.EMPTY
    health = input.getIntOr("Health", -1)
    if (buildingId == Buildings.HIVE.id) health = health.coerceAtMost(maxHealth(Buildings.HIVE))
    if (health < 0) {
        health = Buildings.byId(buildingId)?.let(::maxHealth) ?: 0
    } else if (health > 0 && buildingId == Buildings.TESLA.id && !reinforceTwo.isEmpty &&
        !input.getBooleanOr("TeslaReinforceHealthApplied", false)
    ) {
        // Old towers already had the module equipped, but their saved health did not include its bonus.
        health += MatchRules.TESLA_REINFORCE_TWO_HEALTH
    }
    if (buildingId == Buildings.TESLA.id || buildingId == Buildings.QUAKE.id ||
        buildingId == Buildings.TOWER.id || buildingId == Buildings.MINERAL_REACTOR.id
    ) {
        val definition = Buildings.byId(buildingId) ?: error("Unknown building $buildingId")
        health = health.coerceAtMost(maxHealth(definition))
    }
    gunner = input.getStringOr("Gunner", "").takeIf { it.isNotEmpty() }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    healAge = input.getIntOr("HealAge", 0)
    baseLastStandLevel = input.getIntOr("BaseLastStandLevel", 0)
    baseLastStandDrainAge = input.getIntOr("BaseLastStandDrainAge", 0)
    baseLastStandRecipients.clear()
    input.read("BaseLastStandRecipients", UUIDUtil.CODEC.listOf()).orElse(null)?.let(baseLastStandRecipients::addAll)
    releaseCount = input.getIntOr("ReleaseCount", 0)
    lastHurtAge = input.getIntOr("LastHurtAge", -1)
    wallHealedGameTime = input.getLongOr("WallHealedGameTime", -1L)
    dripAge = input.getIntOr("DripAge", 0)
    barracksStock.clear()
    readIds(input, "BarracksStock", barracksStock)
    dripQueue.clear()
    readIds(input, "DripQueue", dripQueue)
    partPositions.clear()
    val parts = input.read("Parts", Codec.LONG.listOf()).orElse(emptyList()) ?: emptyList()
    for (packed in parts) {
        if (packed != null) partPositions.add(BlockPos.of(packed))
    }
    coveredBelow.clear()
    val covered = input.read("CoveredBelow", CoveredBlock.CODEC.listOf()).orElse(emptyList()) ?: emptyList()
    for (block in covered) {
        if (block != null) coveredBelow.add(block)
    }
    mineralAges.clear()
    val ages = input.read("MineralAges", Codec.unboundedMap(Codec.STRING, Codec.INT)).orElse(emptyMap()) ?: emptyMap()
    for ((name, ticks) in ages) {
        if (name != null && ticks != null) mineralAges[name] = ticks
    }
    crystalFurnaceOn = input.getBooleanOr("CrystalFurnaceOn", false)
    crystalFurnaceTicks = input.getIntOr("CrystalFurnaceTicks", 0)
    crystalFurnaceIron = input.getIntOr("CrystalFurnaceIron", 0)
    crystalFurnaceCopper = input.getIntOr("CrystalFurnaceCopper", 0)
    granaryFood = input.getIntOr("GranaryFood", 0).coerceIn(0, MatchRules.GRANARY_MAX_FOOD)
    granaryFoodTicks = input.getIntOr("GranaryFoodTicks", 0).coerceAtLeast(0)
    brewing.read(input)
    libraryBooks = input.getIntOr("LibraryBooks", 0)
    libraryShelves = input.getIntOr("LibraryShelves", 0)
    librarySupplyShelves = input.getBooleanOr("LibrarySupplyShelves", false)
    enchantBookshelves = input.getIntOr("EnchantBookshelves", 0)
    enchantAutoOn = input.getBooleanOr("EnchantAutoOn", true)
    enchantScanAge = input.getIntOr("EnchantScanAge", 0)
    val items = input.read("Storage", ItemStack.OPTIONAL_CODEC.listOf()).orElse(emptyList())
    if (items != null) {
        items.forEachIndexed { slot, stack ->
            if (slot < storage.containerSize) storage.setItem(slot, stack)
        }
    }
    readContainer(input, "BarracksMaterials", barracksMaterials)
    readContainer(input, "BarracksEggs", barracksEggs)
}

