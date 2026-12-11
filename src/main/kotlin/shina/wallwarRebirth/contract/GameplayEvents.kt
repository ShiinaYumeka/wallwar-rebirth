package shina.wallwarRebirth.contract

import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.SummonedVillager

/** Gameplay notifications delivered on the server thread at the point the action succeeds. */
internal interface GameplayEvents {
    fun onBuildingUpgraded(site: SiteCoreBlockEntity)
    fun onBuildingPlaced(player: ServerPlayer, site: SiteCoreBlockEntity)
    fun onBarracksProduced(site: SiteCoreBlockEntity, definition: MonsterDefinition, spawned: List<LivingEntity>)
    fun onBarracksSelectMonster(player: ServerPlayer, site: SiteCoreBlockEntity, monster: MonsterDefinition)
    fun onOreMined(player: ServerPlayer)
    fun onMinerDelivered(level: ServerLevel, team: String, delivered: Int)
    fun onReactorCaptureStart(site: SiteCoreBlockEntity, villager: SummonedVillager)
    fun onReactorCaptured(site: SiteCoreBlockEntity)
    fun onModuleInstalled(site: SiteCoreBlockEntity, slot: ModuleSlot)
    fun onBuildingDestroyed(site: SiteCoreBlockEntity)
}
