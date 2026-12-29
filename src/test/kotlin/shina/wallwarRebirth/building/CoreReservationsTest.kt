package shina.wallwarRebirth.building

import net.minecraft.SharedConstants
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.Bootstrap
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.shop.match.TeamWarehouses

class CoreReservationsTest {
    private val red = WallwarTeams.RED
    private val blue = WallwarTeams.BLUE
    private val id = "crystal_furnace"

    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrapRegistries() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }

    @AfterEach
    fun reset() {
        TeamWarehouses.clear()
        CoreReservations.read(CompoundTag())
    }

    @Test
    fun formerLibraryTicketsDoNotReserveAnotherLibrary() {
        CoreReservations.issue(red, "library", ItemStack(Items.LECTERN)) {}
        val tag = CompoundTag()
        CoreReservations.write(tag)
        CoreReservations.read(tag)
        check(!CoreReservations.pending(red, "library"))
        check(!Buildings.LIBRARY.teamUnique)
    }

    @Test
    fun reissueAfterReloadInvalidatesOnlyTheOldTicket() {
        val original = ItemStack(Items.FURNACE)
        val other = ItemStack(Items.FURNACE)
        val replacement = ItemStack(Items.FURNACE)
        check(CoreReservations.valid(red, id, original))
        CoreReservations.issue(red, id, original) {}
        CoreReservations.issue(blue, id, other) {}
        val tag = CompoundTag()
        CoreReservations.write(tag)
        CoreReservations.read(tag)
        check(CoreReservations.valid(red, id, original.copy()))
        check(!CoreReservations.valid(blue, id, original))
        CoreReservations.issue(red, id, replacement) {}
        check(!CoreReservations.valid(red, id, original))
        check(CoreReservations.valid(red, id, replacement))
        CoreReservations.placed(red, id)
        check(!CoreReservations.pending(red, id))
        check(!CoreReservations.valid(red, id, replacement))
        check(CoreReservations.valid(blue, id, other))
    }

    @Test
    fun failedDeliveryRestoresPreviousReservationOrRemovesNewOne() {
        val original = ItemStack(Items.FURNACE)
        fun failDelivery() {
            assertThrows<IllegalStateException> {
                CoreReservations.issue(red, id, ItemStack(Items.FURNACE)) { error("delivery failed") }
            }
        }
        failDelivery()
        check(!CoreReservations.pending(red, id))
        CoreReservations.issue(red, id, original) {}
        failDelivery()
        check(CoreReservations.valid(red, id, original))
    }

    @Test
    fun warehouseSlotStaysLiveWhenBattleStarts() {
        val box = checkNotNull(TeamWarehouses.of(red))
        val slot = TeamWarehouses.slot(box, 0)
        box.setItem(0, ItemStack(Items.COPPER_INGOT))
        CoreReservations.issue(red, id, ItemStack(Items.FURNACE)) {}
        TeamWarehouses.clear()
        check(!CoreReservations.pending(red, id))
        check(slot.item.isEmpty)
        val current = checkNotNull(TeamWarehouses.of(red))
        current.setItem(0, ItemStack(Items.IRON_INGOT, 32))
        check(slot.item.`is`(Items.IRON_INGOT) && slot.item.count == 32)
        check(slot.remove(4).count == 4 && current.getItem(0).count == 28)
    }
}
