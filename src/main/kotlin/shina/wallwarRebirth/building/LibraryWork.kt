package shina.wallwarRebirth.building

import shina.wallwarRebirth.world.BridgeRepair
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import java.util.UUID
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow

object LibraryWork {
    fun live(level: ServerLevel, pos: BlockPos, team: String): SiteCoreBlockEntity? {
        val site = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        return if (liveLibrary(site, level, team)) site else null
    }

    fun existingLibrarian(level: ServerLevel, site: SiteCoreBlockEntity): SummonedVillager? =
        SummonedUnits.villagers(level).firstOrNull {
            it.isAlive && it.summonedTeam == site.team && it.isLibrarian() && it.librarianLibrary == site.blockPos
        }

    fun vacantLibrary(level: ServerLevel, mob: SummonedVillager): SiteCoreBlockEntity? =
        SiteCores.loaded(level).asSequence()
            .filter { liveLibrary(it, level, mob.summonedTeam) && !mob.workSiteDeferred(it.blockPos) }
            .filter { existingLibrarian(level, it) == null && incomingCandidate(level, it.team, it.blockPos) == null }
            .minByOrNull { mob.position().distanceToSqr(Vec3.atCenterOf(it.blockPos)) }

    fun incomingCandidate(level: ServerLevel, team: String, libraryPos: BlockPos): SummonedVillager? {
        if (team.isEmpty()) return null
        return SummonedUnits.villagers(level)
            .firstOrNull {
                it.summonedTeam == team &&
                    it.isAlive &&
                    it.mind.callDestination() == libraryPos
            }
    }

    fun call(site: SiteCoreBlockEntity, level: ServerLevel, requester: UUID? = null): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段召集"
        if (!liveLibrary(site, level, site.team)) return false to "目标大图书馆已失效"
        if (existingLibrarian(level, site) != null) {
            return false to "本馆已有图书管理员"
        }
        if (incomingCandidate(level, site.team, site.blockPos) != null) {
            return false to "已有唤灵·村民正在赶往大图书馆"
        }
        val origin = Vec3.atCenterOf(site.blockPos)
        val villagers = SummonedUnits.villagers(level)
            .filter { villager ->
                !villager.isLibrarian() &&
                    villager.summonedTeam.isNotEmpty() &&
                    villager.summonedTeam == site.team &&
                    !villager.mind.called() &&
                    !MineralReactorCapture.isBusy(villager) && !BridgeRepair.isBusy(villager)
            }
        val chosen = villagers.minWithOrNull(
            compareBy<SummonedVillager> { !it.unemployed() }
                .thenBy { Relay.bucket(origin.distanceTo(it.position())) }
                .thenBy { it.health }
                .thenBy { it.id },
        ) ?: return false to "没有可召集的友方唤灵·村民或农民"
        chosen.mind.acceptCall(site.blockPos, requester)
        val dist = origin.distanceTo(chosen.position()).toInt()
        val text = if (chosen.unemployed()) {
            "已召集附近的唤灵·村民前往大图书馆（距此约 $dist 格）"
        } else {
            "已召集附近的唤灵·农民前往大图书馆转职为图书管理员（距此约 $dist 格）"
        }
        return true to text
    }

    fun assignVillager(
        site: SiteCoreBlockEntity,
        level: ServerLevel,
        villager: SummonedVillager,
        requester: UUID? = null,
    ): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段指派"
        if (!villager.isAlive || villager.level() !== level) return false to "该村民当前不可用"
        if (!liveLibrary(site, level, villager.summonedTeam)) return false to "目标大图书馆已失效"
        val existing = existingLibrarian(level, site)
        if (existing != null && existing !== villager) {
            return false to "本馆已有其他图书管理员"
        }
        val incoming = incomingCandidate(level, site.team, site.blockPos)
        if (incoming != null && incoming !== villager) return false to "已有其他村民正在赶往大图书馆"
        if (BridgeRepair.isBusy(villager)) return false to "该村民正在修桥，请先取消指派"
        MineralReactorCapture.cancelFor(villager)
        villager.workCrop = null
        villager.mind.acceptCall(site.blockPos, requester)
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return true to "已指派该村民前往大图书馆（距此约 $dist 格）"
    }

    internal fun withinRecordRange(library: BlockPos, target: BlockPos): Boolean {
        val dx = target.x.toDouble() - library.x
        val dz = target.z.toDouble() - library.z
        return dx * dx + dz * dz <= MatchRules.LIBRARY_RECORD_RADIUS * MatchRules.LIBRARY_RECORD_RADIUS
    }

    fun recordableBuildings(level: ServerLevel, library: SiteCoreBlockEntity): List<SiteCoreBlockEntity> =
        SiteCores.loaded(level).filter { core ->
            !core.isRemoved && core.health > 0 && core.team == library.team &&
                core.buildingId.isNotEmpty() && core.buildingId != Buildings.LIBRARY.id &&
                !Buildings.neutral(core.buildingId) && withinRecordRange(library.blockPos, core.blockPos)
        }

    fun distanceMultiplier(from: BlockPos, to: BlockPos): Double {
        val dist = hypot((to.x - from.x).toDouble(), (to.z - from.z).toDouble())
        return when {
            dist < 6.0 -> 0.5
            dist < 8.0 -> 1.0
            dist < 14.0 -> 1.5
            else -> 2.0
        }
    }

    fun recordValue(site: SiteCoreBlockEntity, from: BlockPos? = null): Int {
        val tier = costTier(site.buildingId)
        val levelMult = when {
            site.buildingLevel >= 3 -> 2.0
            site.buildingLevel == 2 -> 1.5
            else -> 1.0
        }
        var modules = 0
        if (!site.reinforce.isEmpty) modules++
        if (!site.reinforceTwo.isEmpty) modules++
        if (!site.diffuse.isEmpty) modules++
        val base = (floor(tier * levelMult).toInt() + modules * 2).coerceAtLeast(1)
        val distMult = if (from != null) distanceMultiplier(from, site.blockPos) else 1.0
        return floor(base * distMult).toInt().coerceAtLeast(1)
    }

    fun writeTicks(notes: Int): Int {
        val steps = notes.coerceIn(0, MatchRules.LIBRARY_MAX_NOTES) / 10
        val speed = 1.2.pow(steps)
        return (MatchRules.LIBRARY_WRITE_BASE_TICKS / speed).toInt().coerceAtLeast(MatchRules.LIBRARY_WRITE_MIN_TICKS)
    }

    fun countRecoveredBooks(site: SiteCoreBlockEntity): Int {
        var total = 0
        for (slot in 0 until site.storage.containerSize) {
            val stack = site.storage.getItem(slot)
            if (!stack.isEmpty && stack.`is`(Items.BOOK)) total += stack.count
        }
        return total
    }

    fun deliverBooks(site: SiteCoreBlockEntity, amount: Int) {
        if (amount <= 0) return
        var remaining = amount
        while (remaining > 0) {
            val batch = minOf(remaining, Items.BOOK.defaultMaxStackSize)
            val overflow = TeamWarehouses.deposit(site.team, ItemStack(Items.BOOK, batch))
            if (!overflow.isEmpty) {
                val leftover = site.storage.addItem(overflow)
                if (!leftover.isEmpty) {
                    site.libraryBooks += leftover.count
                }
            }
            remaining -= batch
        }
        site.storage.setChanged()
        site.setChanged()
    }

    fun availableShelves(site: SiteCoreBlockEntity): Int =
        site.libraryShelves + (site.libraryBooks + countRecoveredBooks(site)) / MatchRules.LIBRARY_BOOKS_PER_SHELF

    fun takeShelves(site: SiteCoreBlockEntity, limit: Int): Int {
        val stored = minOf(site.libraryShelves, limit)
        val recovered = countRecoveredBooks(site)
        val crafted = minOf(limit - stored, (recovered + site.libraryBooks) / MatchRules.LIBRARY_BOOKS_PER_SHELF)
        val books = crafted * MatchRules.LIBRARY_BOOKS_PER_SHELF
        val fromStorage = minOf(recovered, books)
        if (fromStorage > 0) takeRecoveredBooks(site, fromStorage)
        site.libraryShelves -= stored
        site.libraryBooks -= books - fromStorage
        site.setChanged()
        return stored + crafted
    }

    private fun takeRecoveredBooks(site: SiteCoreBlockEntity, amount: Int) {
        var left = amount
        for (slot in 0 until site.storage.containerSize) {
            if (left <= 0) break
            val stack = site.storage.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.BOOK)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) site.storage.setItem(slot, net.minecraft.world.item.ItemStack.EMPTY)
        }
        site.storage.setChanged()
    }

    fun countWheat(site: SiteCoreBlockEntity): Int =
        site.storage.countItem(Items.WHEAT) + TeamWarehouses.count(site.team, Items.WHEAT)

    fun takeWheat(site: SiteCoreBlockEntity, amount: Int): Boolean {
        val cost = ItemAmount(Items.WHEAT, amount, "小麦")
        if (!InventoryCosts.tryTake(site.storage, TeamWarehouses.of(site.team), cost)) return false
        site.setChanged()
        return true
    }

    private fun costTier(buildingId: String): Int = when (buildingId) {
        Buildings.WALL.id, Buildings.RELAY.id -> 1
        Buildings.TOWER.id, Buildings.BARRACKS.id, Buildings.FARMLAND.id -> 2
        Buildings.CANNON.id, Buildings.TESLA.id, Buildings.PILLAGER.id, Buildings.CRYSTAL_FURNACE.id, Buildings.GRANARY.id -> 3
        Buildings.BASE.id, Buildings.MINERAL_REACTOR.id, Buildings.QUAKE.id, Buildings.WORKSHOP.id -> 4
        Buildings.ENCHANTING_TABLE.id, Buildings.GUIDED_CANNON.id, Buildings.TELEPORT_SPIRE.id, Buildings.BREWING_SHED.id -> 5
        else -> {
            val def = Buildings.byId(buildingId)
            if (def?.category == BuildingCategory.WONDER || def?.category == BuildingCategory.SUPERWEAPON) 5 else 2
        }
    }

    private fun liveLibrary(core: SiteCoreBlockEntity, level: ServerLevel, team: String): Boolean =
        core.level === level &&
            !core.isRemoved &&
            core.health > 0 &&
            core.buildingId == Buildings.LIBRARY.id &&
            core.team.isNotEmpty() &&
            core.team == team
}
