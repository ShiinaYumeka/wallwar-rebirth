package shina.wallwarRebirth.building

import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.Bootstrap
import net.minecraft.util.RandomSource
import net.minecraft.world.SimpleContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import shina.wallwarRebirth.monster.ai.VillagerAi
import shina.wallwarRebirth.rules.MatchRules

class AgricultureAndCombatTest {
    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrapRegistries() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }

    @Test
    fun fortuneOneHasOneDoubleYieldAmongThreePossibleRolls() {
        val rolls = object : RandomSource by RandomSource.create(0L) {
            var calls = 0
            override fun nextInt(bound: Int): Int {
                check(bound == 3)
                return calls++
            }
        }
        check(FarmlandWork.fortuneYield(0, rolls) == 1)
        check(rolls.calls == 0)
        check(List(3) { FarmlandWork.fortuneYield(1, rolls) } == listOf(1, 1, 2))
    }

    @Test
    fun farmerKeepsTheWholeLastCropBeforeReturningToDeposit() {
        val doubleYield = object : RandomSource by RandomSource.create(0L) {
            override fun nextInt(bound: Int): Int = 2
        }
        for (fortune in 0..1) {
            val inventory = SimpleContainer(ItemStack(Items.WHEAT, 19))
            check(!FarmlandWork.shouldDeposit(inventory))
            val overflow = FarmlandWork.collectHarvest(inventory, fortune, doubleYield)
            check(overflow.isEmpty)
            check(inventory.countItem(Items.WHEAT) == 20 + fortune)
            check(FarmlandWork.shouldDeposit(inventory))
        }
    }

    @Test
    fun onlyPhysicalInventoryOverflowIsDropped() {
        val inventory = SimpleContainer(ItemStack(Items.COBBLESTONE, 64))
        val overflow = FarmlandWork.collectHarvest(inventory, 0, RandomSource.create(0L))
        check(overflow.`is`(Items.WHEAT) && overflow.count == 1)
        check(inventory.countItem(Items.COBBLESTONE) == 64)
    }

    @Test
    fun efficiencyTwoShortensTheActualDiamondHoeHarvestInterval() {
        val hoe = ItemStack(Items.DIAMOND_HOE)
        fun interval(efficiency: Int) = FarmlandWork.farmerHarvestTicks(FarmlandWork.hoeToolSpeed(hoe, efficiency))
        check(interval(2) < interval(1))
        check(interval(1) < interval(0))
    }

    @Test
    fun breadRequiresTheFullBreadMarkerAndAcceptsBothNumericFormats() {
        val bread = ItemStack(Items.BREAD)
        check(!GranaryWork.isFullBread(bread))
        val tag = CompoundTag()
        tag.putInt("full_bread", 1)
        bread.set(DataComponents.CUSTOM_DATA, CustomData.of(tag))
        check(GranaryWork.isFullBread(bread))
        tag.putByte("full_bread", 1)
        bread.set(DataComponents.CUSTOM_DATA, CustomData.of(tag))
        check(GranaryWork.isFullBread(bread))
        val wheat = ItemStack(Items.WHEAT)
        wheat.set(DataComponents.CUSTOM_DATA, CustomData.of(tag))
        check(!GranaryWork.isFullBread(wheat))
    }

    @Test
    fun recordingUsesTheLibraryAsHorizontalOriginAndIncludesTheBoundary() {
        val home = BlockPos(-8, 60, 40)
        check(LibraryWork.withinRecordRange(home, home.offset(32, 12, 0)))
        check(LibraryWork.withinRecordRange(home, home.offset(-22, 0, -22)))
        check(!LibraryWork.withinRecordRange(home, home.offset(32, 0, 1)))
        check(!LibraryWork.withinRecordRange(home, home.offset(23, 0, 23)))
        check(!LibraryWork.withinRecordRange(home, home.offset(0, 0, -33)))
    }

    @Test
    fun repairOnlyTargetsLivingDamagedFriendlyBuildingsWithTwoExceptions() {
        fun canRepair(def: BuildingDefinition, hp: Int = 1, team: String = "red") =
            VillagerAi.repairable("red", team, def.id, hp, 20)
        check(canRepair(Buildings.BASE))
        check(canRepair(Buildings.HIVE, 19))
        check(!canRepair(Buildings.WALL))
        check(!canRepair(Buildings.SCARECROW))
        check(!canRepair(Buildings.BASE, 0))
        check(!canRepair(Buildings.BASE, 20))
        check(!canRepair(Buildings.BASE, team = "blue"))
        check(!canRepair(Buildings.BASE, team = ""))
        check(MatchRules.VILLAGER_REPAIR_TICKS == 200)
    }

    @Test
    fun trackingSurvivesImpactDiscardButStopsOnTimeoutOrMissingShell() {
        check(SuperWeaponAim.observingShot(130, 100, null, false))
        check(!SuperWeaponAim.observingShot(130, 100, null, true))
        check(!SuperWeaponAim.observingShot(700, 100, null, false))
        check(SuperWeaponAim.observingShot(239, 100, 200, true))
        check(!SuperWeaponAim.observingShot(240, 100, 200, true))
    }

    @Test
    fun wheatPricesAndBeeStatsCoverEveryLevel() {
        fun wheat(cost: List<ItemAmount>) = cost.single().also { check(it.item == Items.WHEAT) }.count
        check(wheat(Buildings.HIVE.purchaseCosts) == 12)
        check(Buildings.HIVE.upgrades.map { wheat(it.costs) } == listOf(12, 12))
        check(Buildings.FARMLAND.upgrades.map { wheat(it.costs) } == listOf(16, 16))
        check(MatchRules.HIVE_STING == listOf(2, 3, 4))
        check(MatchRules.HIVE_POISON_SECONDS == listOf(6, 8, 10))
    }
}
