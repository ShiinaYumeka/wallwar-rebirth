package shina.wallwarRebirth.monster

import shina.wallwarRebirth.world.BridgeRepair
import com.mojang.serialization.Codec
import com.mojang.serialization.Dynamic
import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.tags.ItemTags
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.Brain
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.ai.memory.MemoryModuleType
import net.minecraft.world.entity.npc.villager.Villager
import net.minecraft.world.entity.npc.villager.VillagerProfession
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.building.FarmlandWork
import shina.wallwarRebirth.building.LibraryWork
import shina.wallwarRebirth.building.MineralReactorCapture
import shina.wallwarRebirth.building.VillagerCommandGui
import shina.wallwarRebirth.item.CommandItem
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.navigation.LongRangeTravel
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import xyz.nucleoid.packettweaker.PacketContext

class SummonedVillager(type: EntityType<out SummonedVillager>, level: Level) : Villager(type, level), PolymerEntity, SummonedUnit {
    override var kindId: String = Monsters.VILLAGER.id
    override var summonedTeam: String = ""
    override val mind: SummonedBrain = SummonedBrain(this, this)
    internal val workMovement = SummonMovement(this)
    internal val longTravel = LongRangeTravel(this, workMovement)
    internal val escape = SummonedEscape.Memory()
    internal var workCrop: BlockPos? = null
    var assignedFarm: BlockPos? = null
    private val deferredWorkSites = HashMap<BlockPos, Int>()
    var workAge: Int = 0
    var librarianNotes: Int = 0
    var librarianShelvesCarried: Int = 0
    var librarianState: String = "待命"
    internal var librarianLibrary: BlockPos? = null
    internal var librarianLastRecordPos: BlockPos? = null
    internal var librarianWritingPhase: Boolean = false
    internal var librarianPatrolTarget: BlockPos? = null
    internal var librarianRecordTicks: Int = 0
    internal var librarianWriteTicks: Int = 0
    internal var librarianBatchBooks: Int = 0
    internal val librarianVisited: MutableSet<BlockPos> = HashSet()
    internal val librarianCooldowns: MutableMap<BlockPos, Long> = HashMap()

    init {
        SummonedGear.applyStats(this, Monsters.VILLAGER, fill = true)
        setPersistenceRequired()
        age = 0
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.VILLAGER

    override fun registerGoals() {
        goalSelector.addGoal(1, FloatGoal(this))
    }

    override fun makeBrain(dynamic: Dynamic<*>): Brain<*> = brainProvider().makeBrain(dynamic)

    override fun refreshBrain(level: ServerLevel) {
        val current = getBrain()
        current.stopAll(level, this)
        this.brain = current.copyWithoutBehaviors()
    }

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        val hurt = super.hurtServer(level, source, amount)
        forgetPanic()
        if (hurt && amount > 0f && !Match.frozen(level)) {
            mind.onDamaged(level, source)
        }
        return hurt
    }

    override fun setLastHurtByMob(attacker: net.minecraft.world.entity.LivingEntity?) {
        super.setLastHurtByMob(attacker)
        forgetPanic()
    }

    fun forgetPanic() {
        val mind = getBrain()
        mind.eraseMemory(MemoryModuleType.HURT_BY)
        mind.eraseMemory(MemoryModuleType.HURT_BY_ENTITY)
        mind.eraseMemory(MemoryModuleType.IS_PANICKING)
        mind.eraseMemory(MemoryModuleType.PATH)
        mind.eraseMemory(MemoryModuleType.WALK_TARGET)
        mind.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE)
    }

    fun unemployed(): Boolean = villagerData.profession().`is`(VillagerProfession.NONE)

    internal fun deferWorkSite(pos: BlockPos) {
        deferredWorkSites.entries.removeIf { tickCount >= it.value }
        deferredWorkSites[pos.immutable()] = tickCount + 5 * MatchRules.TICKS_PER_SECOND
    }

    internal fun workSiteDeferred(pos: BlockPos): Boolean =
        deferredWorkSites[pos]?.let { tickCount < it } == true

    fun isFarmer(): Boolean = villagerData.profession().`is`(VillagerProfession.FARMER)

    fun isLibrarian(): Boolean = villagerData.profession().`is`(VillagerProfession.LIBRARIAN)

    fun becomeFarmer() {
        val world = level() as? ServerLevel ?: return
        setVillagerData(villagerData.withProfession(world.registryAccess(), VillagerProfession.FARMER))
        applyProfessionName(world, "唤灵·农民")
    }

    fun becomeLibrarian(library: BlockPos) {
        librarianLibrary = library.immutable()
        assignedFarm = null
        val world = level() as? ServerLevel ?: return
        if (!mainHandItem.isEmpty && mainHandItem.`is`(ItemTags.HOES)) {
            Containers.dropItemStack(world, library.x + 0.5, library.y + 1.0, library.z + 0.5, mainHandItem.copy())
            setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY)
            setDropChance(EquipmentSlot.MAINHAND, 0f)
        }
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.WHEAT)) continue
            inventory.setItem(slot, ItemStack.EMPTY)
            val overflow = TeamWarehouses.deposit(summonedTeam, stack)
            if (!overflow.isEmpty) {
                Containers.dropItemStack(world, library.x + 0.5, library.y + 1.0, library.z + 0.5, overflow)
            }
        }
        workCrop = null
        workAge = 0
        setVillagerData(villagerData.withProfession(world.registryAccess(), VillagerProfession.LIBRARIAN))
        applyProfessionName(world, "唤灵·图书管理员")
        librarianState = "巡逻记录中"
        librarianVisited.clear()
        librarianCooldowns.clear()
        librarianLastRecordPos = null
        librarianPatrolTarget = null
        librarianRecordTicks = 0
        resetLibrarianBatch()
    }

    internal fun isRecordCoolingDown(pos: BlockPos, now: Long): Boolean {
        val until = librarianCooldowns[pos] ?: return false
        if (now >= until) {
            librarianCooldowns.remove(pos)
            return false
        }
        return true
    }

    internal fun markRecordCooldown(pos: BlockPos, now: Long) {
        librarianCooldowns.entries.removeIf { now >= it.value }
        librarianCooldowns[pos.immutable()] = now + MatchRules.LIBRARY_RECORD_COOLDOWN_TICKS
    }

    internal fun resetLibrarianBatch() {
        librarianWriteTicks = 0
        librarianBatchBooks = 0
    }

    private fun applyProfessionName(world: ServerLevel, label: String) {
        customName = net.minecraft.network.chat.Component.literal(label).withStyle { style ->
            val shown = (world.server.scoreboard.getPlayerTeam(summonedTeam)?.color
                ?: net.minecraft.ChatFormatting.WHITE).let { color ->
                if (color == net.minecraft.ChatFormatting.RESET) net.minecraft.ChatFormatting.WHITE else color
            }
            style.withColor(shown).withItalic(false)
        }
        isCustomNameVisible = true
    }

    fun wheatCount(): Int {
        var total = 0
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (!stack.isEmpty && stack.`is`(Items.WHEAT)) total += stack.count
        }
        return total
    }

    fun wheatFull(): Boolean = wheatCount() >= MatchRules.FARMER_WHEAT_CAP

    internal fun takeWheat(amount: Int): Int {
        val accepted = minOf(amount, (MatchRules.FARMER_WHEAT_CAP - wheatCount()).coerceAtLeast(0))
        if (accepted == 0) return amount
        val leftover = inventory.addItem(ItemStack(Items.WHEAT, accepted))
        return amount - accepted + leftover.count
    }

    fun takeBackHoe(player: ServerPlayer): Boolean {
        if (!isFarmer() || mainHandItem.isEmpty || !mainHandItem.`is`(ItemTags.HOES)) return false
        val held = mainHandItem.copy()
        setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY)
        setDropChance(EquipmentSlot.MAINHAND, 0f)
        if (!player.inventory.add(held)) player.drop(held, false)
        playSound(SoundEvents.VILLAGER_YES, 1f, 1f)
        return true
    }

    fun cancelAllTasks(player: ServerPlayer? = null) {
        BridgeRepair.cancelFor(this)
        MineralReactorCapture.cancelFor(this)
        mind.finishCall()
        assignedFarm = null
        workCrop = null
        longTravel.reset()
        navigation.stop()
        if (mind.following() && player != null) {
            mind.applyCommand(player, follow = false)
        }
    }

    fun statusSummary(level: ServerLevel): String {
        if (mind.isVillagerRetreating()) return "躲避敌军中"
        if (BridgeRepair.isBusy(this)) return "前往修桥中"
        if (MineralReactorCapture.isBusy(this)) return "前往占领矿物反应堆中"
        if (mind.following()) return "跟随玩家中"
        val dest = mind.callDestination()
        if (dest != null) {
            return when {
                LibraryWork.live(level, dest, summonedTeam) != null -> "赶往大图书馆中"
                FarmlandWork.live(level, dest, summonedTeam) != null -> "赶往农田中"
                else -> "赶路中"
            }
        }
        if (isLibrarian()) return librarianState
        if (isFarmer()) {
            val bound = assignedFarm?.let { FarmlandWork.live(level, it, summonedTeam) }
            return if (bound != null) "在指定农田耕作中" else "自由耕作中"
        }
        return "空闲待命"
    }

    override fun mobInteract(player: Player, hand: InteractionHand): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS
        val world = level() as? ServerLevel ?: return InteractionResult.PASS
        if (player !is ServerPlayer || player.isSpectator || !isAlive ||
            summonedTeam.isEmpty() || player.team?.name != summonedTeam ||
            !AgricultureWork.active(world, blockPosition())
        ) return InteractionResult.PASS
        val incoming = player.getItemInHand(hand)
        if (CommandItem.isCommand(incoming)) return InteractionResult.PASS
        if (isFarmer() && incoming.`is`(ItemTags.HOES)) {
            val previous = mainHandItem
            setItemSlot(EquipmentSlot.MAINHAND, incoming.copyWithCount(1))
            setGuaranteedDrop(EquipmentSlot.MAINHAND)
            incoming.consume(1, player)
            if (!previous.isEmpty) {
                player.inventory.add(previous)
                if (!previous.isEmpty) player.drop(previous, false)
            }
            playSound(SoundEvents.VILLAGER_YES, 1f, 1f)
            return InteractionResult.SUCCESS_SERVER
        }
        VillagerCommandGui(player, this).open()
        return InteractionResult.SUCCESS_SERVER
    }

    override fun removeWhenFarAway(distance: Double): Boolean = false

    override fun getBaseExperienceReward(level: ServerLevel): Int = 0

    override fun wantsToPickUp(level: ServerLevel, stack: ItemStack): Boolean = false

    override fun canBreed(): Boolean = false

    override fun thunderHit(level: ServerLevel, lightning: net.minecraft.world.entity.LightningBolt) {}

    override fun remove(reason: RemovalReason) {
        BridgeRepair.cancelFor(this)
        MineralReactorCapture.cancelFor(this)
        SummonedUnits.remove(this)
        super.remove(reason)
    }

    override fun dropCustomDeathLoot(level: ServerLevel, source: DamageSource, recentlyHit: Boolean) {}

    override fun customServerAiStep(level: ServerLevel) {
        if (Match.frozen(level)) return
        shina.wallwarRebirth.monster.ai.VillagerAi.tick(this, level)
    }

    override fun addAdditionalSaveData(output: net.minecraft.world.level.storage.ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putInt("WorkAge", workAge)
        assignedFarm?.let { output.store("AssignedFarm", BlockPos.CODEC, it) }
        if (librarianNotes > 0) output.putInt("LibrarianNotes", librarianNotes)
        librarianLibrary?.let { output.store("LibrarianLibrary", BlockPos.CODEC, it) }
        librarianLastRecordPos?.let { output.store("LibrarianLastRecord", BlockPos.CODEC, it) }
        if (librarianWritingPhase) output.putBoolean("LibrarianWriting", true)
        if (librarianBatchBooks > 0) output.putInt("LibrarianBatchBooks", librarianBatchBooks)
        if (librarianWriteTicks > 0) output.putInt("LibrarianWriteTicks", librarianWriteTicks)
        if (librarianVisited.isNotEmpty()) output.store("LibrarianVisited", BlockPos.CODEC.listOf(), librarianVisited.toList())
        val now = level().gameTime
        val activeCooldowns = librarianCooldowns.entries
            .mapNotNull { (pos, until) ->
                val remaining = (until - now).toInt()
                if (remaining > 0) pos.asLong().toString() to remaining else null
            }
            .toMap()
        if (activeCooldowns.isNotEmpty()) {
            output.store("LibrarianCooldowns", Codec.unboundedMap(Codec.STRING, Codec.INT), activeCooldowns)
        }
        if (librarianShelvesCarried > 0) output.putInt("LibrarianShelvesCarried", librarianShelvesCarried)
        mind.save(output)
    }

    override fun readAdditionalSaveData(input: net.minecraft.world.level.storage.ValueInput) {
        super.readAdditionalSaveData(input)
        workAge = input.getIntOr("WorkAge", 0)
        assignedFarm = input.read("AssignedFarm", BlockPos.CODEC).orElse(null)
        librarianNotes = input.getIntOr("LibrarianNotes", 0).coerceIn(0, MatchRules.LIBRARY_MAX_NOTES)
        librarianLibrary = input.read("LibrarianLibrary", BlockPos.CODEC).orElse(null)
        librarianLastRecordPos = input.read("LibrarianLastRecord", BlockPos.CODEC).orElse(null)
        librarianWritingPhase = input.getBooleanOr("LibrarianWriting", false)
        librarianBatchBooks = input.getIntOr("LibrarianBatchBooks", 0)
            .coerceIn(0, librarianNotes / MatchRules.LIBRARY_BOOK_NOTES)
        librarianWriteTicks = if (librarianBatchBooks > 0) input.getIntOr("LibrarianWriteTicks", 0) else 0
        librarianVisited.clear()
        librarianVisited.addAll(input.read("LibrarianVisited", BlockPos.CODEC.listOf()).orElse(emptyList()))
        librarianCooldowns.clear()
        val now = level().gameTime
        val storedCooldowns = input.read("LibrarianCooldowns", Codec.unboundedMap(Codec.STRING, Codec.INT)).orElse(emptyMap())
        for ((key, remaining) in storedCooldowns) {
            if (remaining <= 0) continue
            val packed = key.toLongOrNull() ?: continue
            librarianCooldowns[BlockPos.of(packed)] = now + remaining
        }
        val legacyShelves = if (input.getBooleanOr("LibrarianCarryingShelf", false)) 1 else 0
        librarianShelvesCarried = input.getIntOr("LibrarianShelvesCarried", legacyShelves)
            .coerceIn(0, MatchRules.LIBRARIAN_SHELF_CAPACITY)
        mind.load(input)
        SummonedGear.apply(this, this)
        val world = level() as? ServerLevel
        if (world != null) {
            if (isFarmer()) applyProfessionName(world, "唤灵·农民")
            else if (isLibrarian()) applyProfessionName(world, "唤灵·图书管理员")
        }
    }
}
