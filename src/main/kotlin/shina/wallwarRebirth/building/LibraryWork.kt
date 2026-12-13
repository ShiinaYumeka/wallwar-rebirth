package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import java.util.ArrayDeque
import java.util.UUID
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow

object LibraryWork {
    fun live(level: ServerLevel, pos: BlockPos, team: String): SiteCoreBlockEntity? {
        val site = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        return if (liveLibrary(site, level, team)) site else null
    }

    fun teamLibrary(level: ServerLevel, team: String): SiteCoreBlockEntity? {
        if (team.isEmpty()) return null
        return SiteCores.inLevel(level).firstOrNull { liveLibrary(it, level, team) }
    }

    fun existingLibrarian(level: ServerLevel, team: String): SummonedVillager? {
        if (team.isEmpty()) return null
        return SummonedUnits.all().asSequence()
            .mapNotNull { it as? SummonedVillager }
            .firstOrNull { it.isAlive && it.level() === level && it.summonedTeam == team && it.isLibrarian() }
    }

    fun incomingCandidate(level: ServerLevel, team: String, libraryPos: BlockPos): SummonedVillager? {
        if (team.isEmpty()) return null
        return SummonedUnits.all().asSequence()
            .mapNotNull { it as? SummonedVillager }
            .firstOrNull {
                it.isAlive &&
                    it.level() === level &&
                    it.summonedTeam == team &&
                    !it.isLibrarian() &&
                    it.mind.callDestination() == libraryPos
            }
    }

    fun call(site: SiteCoreBlockEntity, level: ServerLevel, requester: UUID? = null): Pair<Boolean, String> {
        if (!AgricultureWork.active(level, site.blockPos)) return false to "只能在战斗阶段召集"
        if (existingLibrarian(level, site.team) != null) {
            return false to "本队已有存活的图书管理员，正等待其回来认领"
        }
        if (incomingCandidate(level, site.team, site.blockPos) != null) {
            return false to "已有唤灵·村民正在赶往大图书馆"
        }
        val origin = Vec3.atCenterOf(site.blockPos)
        val villagers = SummonedUnits.all().asSequence()
            .mapNotNull { it as? SummonedVillager }
            .filter { villager ->
                villager.level() === level &&
                    villager.isAlive &&
                    !villager.isLibrarian() &&
                    villager.summonedTeam.isNotEmpty() &&
                    villager.summonedTeam == site.team &&
                    !villager.mind.called() &&
                    !MineralReactorCapture.isBusy(villager)
            }
            .toList()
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
        if (!liveLibrary(site, level, villager.summonedTeam)) return false to "目标大图书馆已失效"
        val existing = existingLibrarian(level, villager.summonedTeam)
        if (existing != null && existing !== villager) {
            return false to "本队已有其他存活的图书管理员"
        }
        MineralReactorCapture.cancelFor(villager)
        villager.workCrop = null
        villager.mind.acceptCall(site.blockPos, requester)
        val dist = villager.position().distanceTo(Vec3.atCenterOf(site.blockPos)).toInt()
        return true to "已指派该村民前往大图书馆（距此约 $dist 格）"
    }

    fun connectedBuildings(level: ServerLevel, origin: SiteCoreBlockEntity, team: String): List<SiteCoreBlockEntity> {
        if (team.isEmpty()) return emptyList()
        val friendly = SiteCores.inLevel(level).filter { core ->
            !core.isRemoved &&
                core.health > 0 &&
                core.buildingId.isNotEmpty() && !Buildings.neutral(core.buildingId) &&
                core.team == team
        }
        if (friendly.isEmpty()) return emptyList()
        val visited = LinkedHashSet<SiteCoreBlockEntity>()
        val queue = ArrayDeque<SiteCoreBlockEntity>()
        visited.add(origin)
        queue.add(origin)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (candidate in friendly) {
                if (candidate in visited) continue
                if (areConnected(current, candidate)) {
                    visited.add(candidate)
                    queue.add(candidate)
                }
            }
        }
        return visited.filter { it.buildingId != Buildings.LIBRARY.id }
    }

    fun distanceMultiplier(from: BlockPos, to: BlockPos): Double {
        val dist = hypot((to.x - from.x).toDouble(), (to.z - from.z).toDouble())
        return when {
            dist < 10.0 -> 0.5
            dist < 16.0 -> 1.0
            dist < 24.0 -> 1.5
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

    fun countWheat(site: SiteCoreBlockEntity): Int {
        var local = 0
        for (slot in 0 until site.storage.containerSize) {
            val stack = site.storage.getItem(slot)
            if (!stack.isEmpty && stack.`is`(Items.WHEAT)) local += stack.count
        }
        return local + TeamWarehouses.count(site.team, Items.WHEAT)
    }

    fun takeWheat(site: SiteCoreBlockEntity, amount: Int): Boolean {
        if (countWheat(site) < amount) return false
        var left = amount
        for (slot in 0 until site.storage.containerSize) {
            if (left <= 0) break
            val stack = site.storage.getItem(slot)
            if (stack.isEmpty || !stack.`is`(Items.WHEAT)) continue
            val remove = minOf(left, stack.count)
            stack.shrink(remove)
            left -= remove
            if (stack.isEmpty) site.storage.setItem(slot, net.minecraft.world.item.ItemStack.EMPTY)
        }
        if (left > 0 && !TeamWarehouses.tryDeduct(site.team, listOf(Items.WHEAT to left))) {
            return false
        }
        site.storage.setChanged()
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

    private fun areConnected(a: SiteCoreBlockEntity, b: SiteCoreBlockEntity): Boolean =
        nearSite(a.blockPos, b) || nearSite(b.blockPos, a)

    private fun nearSite(origin: BlockPos, site: SiteCoreBlockEntity): Boolean {
        val range = MatchRules.BUILDING_PLACE_NEAR
        if (within(origin, site.blockPos, range)) return true
        for (part in site.partPositions) {
            if (within(origin, part, range)) return true
        }
        val definition = Buildings.byId(site.buildingId) ?: return false
        for (cell in BuildingFootprints.cells(definition, site.blockPos, site.facingDirection())) {
            if (within(origin, cell, range)) return true
        }
        return false
    }

    private fun within(a: BlockPos, b: BlockPos, range: Double): Boolean {
        val dx = (a.x + 0.5) - (b.x + 0.5)
        val dy = (a.y + 0.5) - (b.y + 0.5)
        val dz = (a.z + 0.5) - (b.z + 0.5)
        return dx * dx + dy * dy + dz * dz <= range * range
    }

    private fun liveLibrary(core: SiteCoreBlockEntity, level: ServerLevel, team: String): Boolean =
        core.level === level &&
            !core.isRemoved &&
            core.health > 0 &&
            core.buildingId == Buildings.LIBRARY.id &&
            core.team.isNotEmpty() &&
            core.team == team
}
