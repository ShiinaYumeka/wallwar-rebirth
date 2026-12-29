package shina.wallwarRebirth.match

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.LevelResource
import shina.wallwarRebirth.building.CoreReservations
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.Observer
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.world.ArenaMaps
import shina.wallwarRebirth.world.ArenaRuntime
import java.util.UUID
import kotlin.math.hypot

object MatchPersistence {
    internal fun file(current: MinecraftServer) =
        current.getWorldPath(LevelResource.ROOT).resolve("data").resolve("wallwar-match.nbt")

    internal fun save(current: MinecraftServer) {
        val tag = CompoundTag()
        tag.putString("Phase", Match.phase.name)
        tag.putBoolean("ResetPending", Match.resetPending)
        tag.putBoolean("WorldReady", Match.worldReady)
        tag.putBoolean("TestMode", Match.testMode)
        tag.putInt("MapSize", Match.mapSize)
        tag.putInt("StartingIron", Match.startingResources.iron)
        tag.putInt("StartingCopper", Match.startingResources.copper)
        tag.putString("SelectedMap", Match.selectedMapId)
        tag.putString("ActiveMap", Match.activeMapId)
        val arena = current.getLevel(MatchRules.DIMENSION)
        if (arena != null) ArenaRuntime.save(arena, tag)
        tag.putLong("RedBase", Match.redBase.asLong())
        tag.putLong("BlueBase", Match.blueBase.asLong())
        writeSpawn(tag, "RedSpawn", Match.redSpawn)
        writeSpawn(tag, "BlueSpawn", Match.blueSpawn)
        val list = ListTag()
        val ops = current.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        for (member in Match.members.values) {
            val entry = CompoundTag()
            entry.putString("Id", member.id.toString())
            entry.putString("Team", member.team)
            entry.putString("ClassId", member.classId)
            entry.putBoolean("ClassLocked", member.classLocked)
            entry.putLong("SkillReadyAt", member.skillReadyAt)
            entry.putLong("SwordPassiveReadyAt", member.swordPassiveReadyAt)
            entry.putLong("CarpenterPassiveReadyAt", member.carpenterPassiveReadyAt)
            entry.putBoolean("Ready", member.ready)
            entry.putBoolean("Spectating", member.spectating)
            entry.putBoolean("KitGiven", member.kitGiven)
            writeRespawn(entry, member.respawnAt, current.tickCount)
            entry.putBoolean("ChampionFastRespawn", member.championFastRespawn)
            val zombies = ListTag()
            for (id in member.edgarZombies) {
                zombies.add(CompoundTag().also { it.putString("Id", id.toString()) })
            }
            entry.put("EdgarZombies", zombies)
            entry.putBoolean("PendingReset", member.pendingReset)
            if (Match.isFormalParticipant(member.id)) BoundItems.writePending(member.id, entry, ops)
            entry.putInt("HeldLevel", member.heldLevel)
            entry.putFloat("HeldProgress", member.heldProgress)
            val items = ListTag()
            for (stack in member.heldItems) {
                val saved = ItemStack.CODEC.encodeStart(ops, stack).resultOrPartial { }.orElse(null)
                if (saved is CompoundTag) items.add(saved)
            }
            entry.put("HeldItems", items)
            list.add(entry)
        }
        tag.put("Members", list)
        TeamWarehouses.write(tag, ops)
        CoreReservations.write(tag)
        if (Match.isFight() && arena != null) Observer.write(tag, arena)
        MatchSaveFile.write(file(current), tag)
        if (arena != null) ArenaRuntime.saved(arena)
    }

    internal fun load(current: MinecraftServer) {
        // A fresh save in the same JVM must restore defaults, including the
        // member roster, warehouses and observer state from the previous world.
        val tag = MatchSaveFile.read(file(current)) ?: CompoundTag()
        val phase = runCatching { Match.Phase.valueOf(tag.getStringOr("Phase", Match.Phase.LOBBY.name)) }
            .getOrDefault(Match.Phase.LOBBY)
        Observer.restore(tag)
        val loadedSize = tag.getIntOr("MapSize", MatchRules.MAP_SIZE)
        val inRange = loadedSize in MatchRules.minimumMapSize()..MatchRules.maximumMapSize()
        val stepped = (loadedSize - MatchRules.MAP_SIZE) % MatchRules.MAP_SIZE_STEP == 0
        val ops = current.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val members = LinkedHashMap<UUID, Match.Member>()
        BoundItems.forgetAll()
        val list = tag.getListOrEmpty("Members")
        for (index in list.indices) {
            val entry = list.getCompoundOrEmpty(index)
            val id = runCatching { UUID.fromString(entry.getStringOr("Id", "")) }.getOrNull() ?: continue
            val member = Match.Member(id)
            member.team = entry.getStringOr("Team", "")
            member.classId = Classes.normalize(entry.getStringOr("ClassId", Classes.MINER))
            member.classLocked = entry.getBooleanOr("ClassLocked", true)
            member.skillReadyAt = entry.getLongOr("SkillReadyAt", 0L)
            member.swordPassiveReadyAt = entry.getLongOr("SwordPassiveReadyAt", 0L)
            member.carpenterPassiveReadyAt = entry.getLongOr("CarpenterPassiveReadyAt", 0L)
            member.ready = entry.getBooleanOr("Ready", false)
            member.spectating = entry.getBooleanOr("Spectating", false)
            member.kitGiven = entry.getBooleanOr("KitGiven", entry.getBooleanOr("IronGiven", false))
            member.respawnAt = restoredRespawnAt(entry, current.tickCount)
            member.championFastRespawn = entry.getBooleanOr("ChampionFastRespawn", false)
            val zombies = entry.getListOrEmpty("EdgarZombies")
            for (zombieIndex in zombies.indices) {
                val saved = zombies.getCompoundOrEmpty(zombieIndex).getStringOr("Id", "")
                runCatching { UUID.fromString(saved) }.getOrNull()?.let { member.edgarZombies.add(it) }
            }
            member.pendingReset = entry.getBooleanOr("PendingReset", false)
            BoundItems.readPending(id, entry, ops)
            member.heldLevel = entry.getIntOr("HeldLevel", 0)
            member.heldProgress = entry.getFloatOr("HeldProgress", 0f)
            val items = entry.getListOrEmpty("HeldItems")
            val stacks = ArrayList<ItemStack>()
            for (itemIndex in items.indices) {
                val saved = items.getCompoundOrEmpty(itemIndex)
                val stack = ItemStack.CODEC.parse(ops, saved).resultOrPartial { }.orElse(ItemStack.EMPTY)
                if (stack != null) {
                    stacks.add(stack)
                }
            }
            member.heldItems = stacks
            members[id] = member
        }
        val warehouses = TeamWarehouses.decode(tag, ops)
        Match.selectedMapId = ArenaMaps.find(tag.getStringOr("SelectedMap", ""))?.id ?: ArenaMaps.RANDOM_ID
        Match.activeMapId = ArenaMaps.find(tag.getStringOr("ActiveMap", ""))?.id ?: ArenaMaps.PLAINS_ID
        Match.worldReady = tag.getBooleanOr("WorldReady", false)
        Match.testMode = tag.getBooleanOr("TestMode", false)
        Match.mapSize = if (inRange && stepped) loadedSize else MatchRules.MAP_SIZE
        Match.startingResources = StartingResources(
            tag.getIntOr("StartingIron", MatchRules.START_IRON),
            tag.getIntOr("StartingCopper", MatchRules.START_COPPER),
        ).withinCapacity()
        Match.redBase = BlockPos.of(tag.getLongOr("RedBase", 0L))
        Match.blueBase = BlockPos.of(tag.getLongOr("BlueBase", 0L))
        Match.redSpawn = readSpawn(tag, "RedSpawn")
        Match.blueSpawn = readSpawn(tag, "BlueSpawn")
        TeamWarehouses.restore(warehouses)
        CoreReservations.read(tag)
        Match.members.clear()
        Match.members.putAll(members)
        Match.restorePhase(phase, tag.getBooleanOr("ResetPending", false))
        if (Match.worldReady) {
            current.getLevel(MatchRules.DIMENSION)?.let { ArenaRuntime.restore(it, tag) }
        }
    }

    internal fun writeRespawn(entry: CompoundTag, deadline: Int, now: Int) {
        entry.putInt("RespawnRemaining", (deadline - now).coerceAtLeast(0))
    }

    internal fun restoredRespawnAt(entry: CompoundTag, now: Int): Int {
        // Legacy saves contain a process-local deadline. Retain the old upper bound for those.
        val legacy = (entry.getIntOr("RespawnAt", 0) - now).coerceAtLeast(0)
        val left = entry.getIntOr("RespawnRemaining", legacy).coerceIn(0, MatchRules.RESPAWN_TICKS)
        return if (left > 0) now + left else 0
    }

    internal fun writeSpawn(tag: CompoundTag, key: String, spawn: Match.Spawn) {
        tag.putDouble(key + "X", spawn.x)
        tag.putDouble(key + "Y", spawn.y)
        tag.putDouble(key + "Z", spawn.z)
        tag.putFloat(key + "Yaw", spawn.yaw)
    }

    internal fun readSpawn(tag: CompoundTag, key: String): Match.Spawn = Match.Spawn(
        tag.getDoubleOr(key + "X", 0.5),
        tag.getDoubleOr(key + "Y", 80.0),
        tag.getDoubleOr(key + "Z", 0.5),
        tag.getFloatOr(key + "Yaw", 0f),
    )

    internal fun horizontal(a: BlockPos, b: BlockPos): Double {
        val dx = (a.x - b.x).toDouble()
        val dz = (a.z - b.z).toDouble()
        return hypot(dx, dz)
    }
}
