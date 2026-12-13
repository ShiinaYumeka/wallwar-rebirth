package shina.wallwarRebirth.monster.ai

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.util.DefaultRandomPos
import net.minecraft.world.entity.ai.util.LandRandomPos
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.EnchantingTableWork
import shina.wallwarRebirth.building.LibraryWork
import shina.wallwarRebirth.building.Relay
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.targeting.Targeting

object LibrarianAi {
    private enum class Work { RETREAT, DELIVER_SHELF, RETURN_SHELF, PICKUP_SHELF, WRITE, PATROL, IDLE_NEAR, WANDER }

    private const val RETREAT_RANGE = 8.0
    private const val RETREAT_SPEED = 0.72
    private const val BUILDING_REACH = 3.5
    private const val RECRUIT_REACH = 3.0
    private const val CALL_MAX_STALLS = 8
    private const val WANDER_HORIZONTAL = 8
    private const val WANDER_VERTICAL = 5

    fun tryEvadeThreat(mob: SummonedVillager, level: ServerLevel, range: Double = RETREAT_RANGE): Boolean {
        val threat = nearestThreat(mob, level, range) ?: return false
        flee(mob, level, threat)
        return true
    }

    fun tickCallToLibrary(mob: SummonedVillager, level: ServerLevel, library: SiteCoreBlockEntity) {
        val existing = LibraryWork.existingLibrarian(level, mob.summonedTeam)
        if (existing != null && existing !== mob) {
            mob.mind.finishCall()
            mob.longTravel.reset()
            mob.navigation.stop()
            return
        }
        if (tryEvadeThreat(mob, level, 6.5)) return
        if (isNearSite(mob, library, RECRUIT_REACH)) {
            mob.longTravel.reset()
            mob.navigation.stop()
            mob.mind.finishCall()
            if (!mob.isLibrarian()) mob.becomeLibrarian(library.blockPos)
            else {
                mob.librarianLibrary = library.blockPos.immutable()
                mob.librarianWritingPhase = mob.librarianNotes >= MatchRules.LIBRARY_BOOK_NOTES
            }
            return
        }
        val action = Work.PATROL to library.blockPos
        if (mob.longTravel.isStalled(action, CALL_MAX_STALLS)) {
            mob.mind.failCall(level, "道路受阻，村民未能抵达大图书馆")
            mob.deferWorkSite(library.blockPos)
            mob.longTravel.reset()
            mob.navigation.stop()
            return
        }
        mob.longTravel.travelTo(
            action = action,
            level = level,
            goal = library.blockPos,
            reach = RECRUIT_REACH,
            speed = MatchRules.VILLAGER_WALK_SPEED,
            urgent = true,
            partialFloor = true,
            approachParts = approachParts(library, mob),
        ) { isNearSite(mob, library, RECRUIT_REACH) }
    }

    fun tick(mob: SummonedVillager, level: ServerLevel) {
        if (!AgricultureWork.active(level, mob.blockPosition())) {
            mob.librarianState = "待命"
            mob.workMovement.stop()
            mob.navigation.stop()
            return
        }
        syncHandItem(mob)
        val threat = nearestThreat(mob, level)
        if (threat != null) {
            mob.librarianState = "躲避敌军中"
            mob.librarianRecordTicks = 0
            mob.resetLibrarianBatch()
            flee(mob, level, threat)
            return
        }
        val team = mob.summonedTeam
        val library = LibraryWork.teamLibrary(level, team)
        if (library == null) {
            mob.librarianLibrary = null
        } else if (library.blockPos != mob.librarianLibrary) {
            mob.resetLibrarianBatch()
            if (mob.mind.distanceToCenter(library.blockPos) > RECRUIT_REACH) {
                mob.librarianState = "返回大图书馆"
                pathToSite(mob, level, Work.WRITE, library, RECRUIT_REACH, coreOnly = true)
                return
            }
            mob.librarianLibrary = library.blockPos.immutable()
            mob.librarianWritingPhase = mob.librarianNotes >= MatchRules.LIBRARY_BOOK_NOTES
        }
        val unfullTable = EnchantingTableWork.unfullTeamTable(level, team)

        val supplyShelves = library?.librarySupplyShelves == true
        if (mob.librarianShelvesCarried > 0) {
            tickCarryShelves(mob, level, library, if (library == null || supplyShelves) unfullTable else null)
            return
        }

        if (library != null && supplyShelves && unfullTable != null && mob.librarianBatchBooks == 0 && LibraryWork.availableShelves(library) > 0) {
            tickPickupShelves(mob, level, library, unfullTable)
            return
        }

        if (mob.librarianWritingPhase) {
            if (library == null || mob.librarianNotes < MatchRules.LIBRARY_BOOK_NOTES) {
                mob.librarianWritingPhase = false
                mob.resetLibrarianBatch()
                mob.librarianVisited.clear()
                mob.librarianPatrolTarget = null
            } else {
                tickWrite(mob, level, library)
                return
            }
        }

        tickPatrol(mob, level, library)
    }

    private fun tickCarryShelves(
        mob: SummonedVillager,
        level: ServerLevel,
        library: SiteCoreBlockEntity?,
        unfullTable: SiteCoreBlockEntity?,
    ) {
        if (unfullTable != null) {
            mob.librarianState = "搬运书架中"
            if (isNearSite(mob, unfullTable, BUILDING_REACH)) {
                mob.workMovement.stop()
                mob.navigation.stop()
                mob.lookControl.setLookAt(Vec3.atCenterOf(unfullTable.blockPos))
                if ((mob.tickCount + mob.id) % 10 == 0 && EnchantingTableWork.addBookshelf(unfullTable, level)) {
                    mob.librarianShelvesCarried--
                    mob.swing(InteractionHand.MAIN_HAND)
                    syncHandItem(mob)
                }
                return
            }
            pathToSite(mob, level, Work.DELIVER_SHELF, unfullTable, BUILDING_REACH)
            return
        }
        if (library != null && library.libraryShelves < MatchRules.LIBRARY_MAX_STORED_SHELVES) {
            mob.librarianState = "暂存书架中"
            if (isNearSite(mob, library, BUILDING_REACH)) {
                mob.workMovement.stop()
                mob.navigation.stop()
                val returned = minOf(mob.librarianShelvesCarried, MatchRules.LIBRARY_MAX_STORED_SHELVES - library.libraryShelves)
                library.libraryShelves += returned
                library.setChanged()
                mob.librarianShelvesCarried -= returned
                mob.swing(InteractionHand.MAIN_HAND)
                syncHandItem(mob)
                return
            }
            pathToSite(mob, level, Work.RETURN_SHELF, library, BUILDING_REACH)
            return
        }
        mob.librarianState = "待命(手持书架)"
        stayNearAnchor(mob, level, library ?: Relay.teamBase(level, mob.summonedTeam))
    }

    private fun tickPickupShelves(
        mob: SummonedVillager,
        level: ServerLevel,
        library: SiteCoreBlockEntity,
        table: SiteCoreBlockEntity,
    ) {
        mob.librarianState = "整理书架中"
        if (mob.mind.distanceToCenter(library.blockPos) <= BUILDING_REACH) {
            mob.workMovement.stop()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(library.blockPos))
            val limit = minOf(MatchRules.LIBRARIAN_SHELF_CAPACITY, MatchRules.ENCHANTING_TABLE_MAX_SHELVES - table.enchantBookshelves)
            mob.librarianShelvesCarried = LibraryWork.takeShelves(library, limit)
            if (mob.librarianShelvesCarried > 0) {
                mob.swing(InteractionHand.MAIN_HAND)
                level.playSound(null, library.blockPos, SoundEvents.VILLAGER_WORK_LIBRARIAN, SoundSource.BLOCKS, 0.9f, 1.1f)
                syncHandItem(mob)
            }
            return
        }
        pathToSite(mob, level, Work.PICKUP_SHELF, library, BUILDING_REACH, coreOnly = true)
    }

    private fun tickWrite(
        mob: SummonedVillager,
        level: ServerLevel,
        library: SiteCoreBlockEntity,
    ) {
        if (mob.mind.distanceToCenter(library.blockPos) > BUILDING_REACH) {
            mob.librarianState = "返馆写书中"
            mob.resetLibrarianBatch()
            pathToSite(mob, level, Work.WRITE, library, BUILDING_REACH, coreOnly = true)
            return
        }
        mob.workMovement.stop()
        mob.navigation.stop()
        mob.lookControl.setLookAt(Vec3.atCenterOf(library.blockPos))
        if (mob.librarianBatchBooks == 0) {
            val notesLimit = mob.librarianNotes / MatchRules.LIBRARY_BOOK_NOTES
            val wheatLimit = LibraryWork.countWheat(library) / MatchRules.LIBRARY_BOOK_WHEAT
            mob.librarianBatchBooks = minOf(notesLimit, wheatLimit)
            if (mob.librarianBatchBooks == 0) {
                mob.librarianState = "等待小麦中"
                return
            }
        }
        mob.librarianState = "写书中"
        val books = mob.librarianBatchBooks
        val needed = LibraryWork.writeTicks(mob.librarianNotes) * books
        if (mob.librarianWriteTicks < needed) {
            mob.librarianWriteTicks++
            if (mob.librarianWriteTicks % 20 == 0) {
                level.sendParticles(ParticleTypes.ENCHANT, mob.x, mob.y + 1.3, mob.z, 6, 0.3, 0.3, 0.3, 0.1)
            }
            if (mob.librarianWriteTicks < needed) return
        }
        if (!LibraryWork.takeWheat(library, books * MatchRules.LIBRARY_BOOK_WHEAT)) {
            mob.librarianState = "等待小麦中"
            return
        }
        mob.resetLibrarianBatch()
        mob.librarianNotes -= books * MatchRules.LIBRARY_BOOK_NOTES
        val wantShelves = library.librarySupplyShelves && EnchantingTableWork.unfullTeamTable(level, library.team) != null
        if (wantShelves) {
            library.libraryBooks += books
            library.setChanged()
        } else {
            LibraryWork.deliverBooks(library, books)
        }
        mob.swing(InteractionHand.MAIN_HAND)
        level.playSound(null, library.blockPos, SoundEvents.VILLAGER_WORK_LIBRARIAN, SoundSource.BLOCKS, 0.85f, 1.0f)
        if (mob.librarianNotes < MatchRules.LIBRARY_BOOK_NOTES) {
            mob.librarianWritingPhase = false
            mob.librarianVisited.clear()
            mob.librarianLastRecordPos = null
            mob.librarianPatrolTarget = null
        }
    }

    private fun tickPatrol(mob: SummonedVillager, level: ServerLevel, library: SiteCoreBlockEntity?) {
        val anchor = library ?: Relay.teamBase(level, mob.summonedTeam)
        if (anchor == null) {
            mob.librarianState = "待命"
            wander(mob)
            return
        }
        if (mob.librarianNotes >= MatchRules.LIBRARY_MAX_NOTES) {
            if (library != null) {
                mob.librarianWritingPhase = true
                mob.librarianLastRecordPos = null
                mob.librarianPatrolTarget = null
                mob.librarianRecordTicks = 0
                tickWrite(mob, level, library)
            } else {
                mob.librarianState = "记录已满(等待大图书馆)"
                stayNearAnchor(mob, level, anchor)
            }
            return
        }
        val now = level.gameTime
        val connected = LibraryWork.connectedBuildings(level, anchor, mob.summonedTeam)
        val candidates = connected.filter {
            it.blockPos !in mob.librarianVisited &&
                !mob.isRecordCoolingDown(it.blockPos, now) &&
                !mob.workSiteDeferred(it.blockPos)
        }
        if (candidates.isEmpty()) {
            if (library != null && mob.librarianNotes >= MatchRules.LIBRARY_BOOK_NOTES) {
                mob.librarianWritingPhase = true
                mob.librarianLastRecordPos = null
                mob.librarianPatrolTarget = null
                mob.librarianRecordTicks = 0
                tickWrite(mob, level, library)
                return
            }
            if (mob.librarianVisited.isNotEmpty()) {
                mob.librarianVisited.clear()
                mob.librarianLastRecordPos = null
                mob.librarianPatrolTarget = null
                return
            }
            mob.librarianState = when {
                library == null -> "等待大图书馆"
                connected.any { mob.isRecordCoolingDown(it.blockPos, now) } -> "等待建筑记录冷却"
                else -> "待命"
            }
            stayNearAnchor(mob, level, anchor)
            return
        }
        val locked = mob.librarianPatrolTarget?.let { pos ->
            candidates.firstOrNull { it.blockPos == pos && !deferIfBlocked(mob, Work.PATROL, pos) }
        }
        val target = locked ?: candidates.minByOrNull { mob.position().distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        if (target == null) {
            mob.librarianPatrolTarget = null
            stayNearAnchor(mob, level, anchor)
            return
        }
        mob.librarianPatrolTarget = target.blockPos.immutable()
        mob.librarianState = "巡逻记录中"
        if (isNearSite(mob, target, BUILDING_REACH)) {
            mob.workMovement.stop()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(target.blockPos))
            mob.librarianRecordTicks++
            if (mob.librarianRecordTicks % 15 == 0) {
                mob.swing(InteractionHand.MAIN_HAND)
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, mob.x, mob.y + 1.5, mob.z, 3, 0.3, 0.3, 0.3, 0.05)
            }
            if (mob.librarianRecordTicks >= MatchRules.LIBRARY_RECORD_TICKS) {
                val originPos = mob.librarianLastRecordPos ?: anchor.blockPos
                val gained = LibraryWork.recordValue(target, originPos)
                mob.librarianNotes = (mob.librarianNotes + gained).coerceAtMost(MatchRules.LIBRARY_MAX_NOTES)
                mob.librarianVisited.add(target.blockPos.immutable())
                mob.markRecordCooldown(target.blockPos, now)
                mob.librarianLastRecordPos = target.blockPos.immutable()
                mob.librarianPatrolTarget = null
                mob.librarianRecordTicks = 0
                level.playSound(null, mob.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.NEUTRAL, 0.9f, 1.0f)
                if (mob.librarianNotes >= MatchRules.LIBRARY_MAX_NOTES && library != null) {
                    mob.librarianWritingPhase = true
                    mob.librarianLastRecordPos = null
                }
            }
            return
        }
        mob.librarianRecordTicks = 0
        if (deferIfBlocked(mob, Work.PATROL, target.blockPos)) {
            mob.librarianPatrolTarget = null
            return
        }
        pathToSite(mob, level, Work.PATROL, target, BUILDING_REACH)
    }

    private fun syncHandItem(mob: SummonedVillager) {
        val wanted = if (mob.librarianShelvesCarried > 0) Items.BOOKSHELF else Items.WRITABLE_BOOK
        val count = mob.librarianShelvesCarried.coerceAtLeast(1)
        if (!mob.mainHandItem.`is`(wanted) || mob.mainHandItem.count != count) {
            mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack(wanted, count))
            mob.setDropChance(EquipmentSlot.MAINHAND, 0f)
        }
    }

    private fun nearestThreat(mob: SummonedVillager, level: ServerLevel, range: Double = RETREAT_RANGE): LivingEntity? {
        val rangeSq = range * range
        var best: LivingEntity? = null
        var bestDistSq = rangeSq
        for ((entity) in TargetWorlds.world.players(level)) {
            val player = entity as? ServerPlayer ?: continue
            if (!Targeting.canTargetPlayer(player)) continue
            if (!Targeting.hostile(mob.summonedTeam, player.team?.name.orEmpty())) continue
            val distSq = mob.distanceToSqr(player)
            if (distSq <= bestDistSq) {
                bestDistSq = distSq
                best = player
            }
        }
        for ((living, team) in TargetWorlds.world.summons(level)) {
            if (living === mob || !Targeting.canSeek(living)) continue
            if (!Targeting.hostile(mob.summonedTeam, team)) continue
            val distSq = mob.distanceToSqr(living)
            if (distSq <= bestDistSq) {
                bestDistSq = distSq
                best = living
            }
        }
        return best
    }

    private fun flee(mob: SummonedVillager, level: ServerLevel, threat: LivingEntity) {
        val threatPos = threat.position()
        val shelter = SiteCores.inLevel(level).asSequence()
            .filter {
                !it.isRemoved &&
                    it.health > 0 &&
                    it.team == mob.summonedTeam &&
                    (Buildings.isCombatDefense(it.buildingId) || it.buildingId == Buildings.BASE.id)
            }
            .filter { Vec3.atCenterOf(it.blockPos).distanceToSqr(threatPos) > mob.distanceToSqr(threatPos) }
            .minByOrNull { mob.position().distanceToSqr(Vec3.atCenterOf(it.blockPos)) }
        if (shelter != null) {
            pathToSite(mob, level, Work.RETREAT, shelter, 4.0, speed = RETREAT_SPEED)
            return
        }
        val currentDistSq = mob.distanceToSqr(threatPos)
        mob.workMovement.move(Work.RETREAT, threatPos, RETREAT_SPEED, urgent = true) {
            val stands = LinkedHashSet<BlockPos>()
            repeat(4) {
                val dest = LandRandomPos.getPosAway(mob, 10, 4, threatPos) ?: return@repeat
                if (dest.distanceToSqr(threatPos) <= currentDistSq) return@repeat
                StandingTargets.at(level, mob, BlockPos.containing(dest))?.let(stands::add)
            }
            StandingTargets.path(mob, stands)
        }
    }

    private fun stayNearAnchor(mob: SummonedVillager, level: ServerLevel, anchor: SiteCoreBlockEntity?) {
        if (anchor == null) {
            wander(mob)
            return
        }
        if (mob.position().distanceTo(Vec3.atCenterOf(anchor.blockPos)) > MatchRules.FARMLAND_PRESENCE) {
            pathToSite(mob, level, Work.IDLE_NEAR, anchor, MatchRules.FARMLAND_PRESENCE)
            return
        }
        wander(mob)
    }

    private fun wander(mob: SummonedVillager) {
        mob.workMovement.move(Work.WANDER, mob.position(), MatchRules.VILLAGER_WALK_SPEED, refreshDistance = Double.POSITIVE_INFINITY) {
            val dest = DefaultRandomPos.getPos(mob, WANDER_HORIZONTAL, WANDER_VERTICAL) ?: return@move null
            mob.navigation.createPath(BlockPos.containing(dest), 0)
        }
    }

    private fun isNearSite(mob: SummonedVillager, site: SiteCoreBlockEntity, reach: Double): Boolean {
        val reachSq = reach * reach
        val pos = mob.position()
        if (pos.distanceToSqr(Vec3.atCenterOf(site.blockPos)) <= reachSq) return true
        for (part in site.partPositions) {
            if (pos.distanceToSqr(Vec3.atCenterOf(part)) <= reachSq) return true
        }
        return false
    }

    private fun pathToSite(
        mob: SummonedVillager,
        level: ServerLevel,
        work: Work,
        site: SiteCoreBlockEntity,
        reach: Double,
        speed: Double = MatchRules.VILLAGER_WALK_SPEED,
        coreOnly: Boolean = false,
    ) {
        mob.longTravel.travelTo(
            action = work to site.blockPos,
            level = level,
            goal = site.blockPos,
            reach = reach,
            speed = speed,
            urgent = work == Work.RETREAT || work == Work.DELIVER_SHELF,
            partialFloor = true,
            approachParts = if (coreOnly) listOf(site.blockPos) else approachParts(site, mob),
        ) { if (coreOnly) mob.mind.distanceToCenter(site.blockPos) <= reach else isNearSite(mob, site, reach) }
    }

    private fun approachParts(site: SiteCoreBlockEntity, mob: SummonedVillager): List<BlockPos> {
        val origin = mob.position()
        val floorY = site.blockPos.y
        val nearFloor = site.partPositions
            .filter { it.y in (floorY - 1)..(floorY + 2) }
            .sortedBy { origin.distanceToSqr(Vec3.atCenterOf(it)) }
            .take(12)
        return buildList {
            add(site.blockPos)
            addAll(nearFloor)
        }
    }

    private fun deferIfBlocked(mob: SummonedVillager, work: Work, pos: BlockPos): Boolean {
        if (!mob.longTravel.isStalled(work to pos, 4)) return false
        mob.deferWorkSite(pos)
        return true
    }
}
