package shina.wallwarRebirth.building

import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import shina.wallwarRebirth.contract.WallwarTeams
import java.util.UUID

/** A paid, unplaced building belongs to the team. Reissuing it invalidates the previous copy. */
internal object CoreReservations {
    private const val KEY = "WallwarCoreTicket"
    private val tickets = mutableMapOf<Pair<String, String>, String>()

    fun pending(team: String, id: String): Boolean = (team to id) in tickets

    fun valid(team: String, id: String, stack: ItemStack): Boolean {
        val ticket = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getStringOr(KEY, "").orEmpty()
        // Untagged cores from older matches remain usable until a new ticket is issued.
        return ticket == tickets[team to id].orEmpty()
    }

    fun issue(team: String, id: String, stack: ItemStack, deliver: () -> Unit) {
        val ticket = UUID.randomUUID().toString()
        CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putString(KEY, ticket) }
        val key = team to id
        val previous = tickets.put(key, ticket)
        try {
            deliver()
        } catch (failure: Exception) {
            if (previous == null) tickets.remove(key) else tickets[key] = previous
            throw failure
        }
    }

    fun placed(team: String, id: String) {
        tickets.remove(team to id)
    }

    fun clearTeam(team: String) {
        tickets.keys.removeIf { it.first == team }
    }

    fun write(tag: CompoundTag) {
        val list = ListTag()
        for ((key, ticket) in tickets) {
            val (team, id) = key
            if (team != WallwarTeams.RED && team != WallwarTeams.BLUE) continue
            list.add(CompoundTag().apply {
                putString("Team", team)
                putString("Building", id)
                putString("Ticket", ticket)
            })
        }
        tag.put("CoreReservations", list)
    }

    fun read(tag: CompoundTag) {
        tickets.clear()
        val list = tag.getListOrEmpty("CoreReservations")
        for (index in list.indices) {
            val entry = list.getCompoundOrEmpty(index)
            val team = entry.getStringOr("Team", "")
            val id = entry.getStringOr("Building", "")
            val ticket = entry.getStringOr("Ticket", "")
            if (team != WallwarTeams.RED && team != WallwarTeams.BLUE) continue
            if (Buildings.byId(id)?.teamUnique == true && ticket.isNotEmpty()) tickets[team to id] = ticket
        }
    }
}
