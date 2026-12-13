package shina.wallwarRebirth.tutorial

import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.contract.GameplayEvents
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.SummonedVillager

internal object TutorialGameplayEvents : GameplayEvents {
    override fun onBuildingUpgraded(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onBuildingUpgraded(level.server, level, session, site)
    }

    override fun onBuildingPlaced(player: ServerPlayer, site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onBuildingPlaced(level.server, level, session, player, site)
    }

    override fun onBarracksProduced(site: SiteCoreBlockEntity, definition: MonsterDefinition, spawned: List<LivingEntity>) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onBarracksProduced(level.server, level, session, site, definition, spawned)
    }

    override fun onBarracksSelectMonster(player: ServerPlayer, site: SiteCoreBlockEntity, monster: MonsterDefinition) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onBarracksSelectMonster(level.server, session, player, site, monster)
    }

    override fun onOreMined(player: ServerPlayer) {
        val level = player.level()
        if (!TutorialManager.isTutorialWorld(level)) return
        val session = TutorialManager.sessionOf(player.uuid) ?: return
        TutorialDirector.onOreMined(level.server, session, player)
    }

    override fun onMinerDelivered(level: ServerLevel, team: String, delivered: Int) {
        if (!TutorialManager.isTutorialWorld(level) || delivered <= 0) return
        val session = TutorialManager.sessionByTeam(team) ?: return
        if (team != session.redTeam) return
        TutorialDirector.onMinerDelivered(level.server, session, delivered)
    }

    override fun onReactorCaptureStart(site: SiteCoreBlockEntity, villager: SummonedVillager) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onReactorCaptureStart(level.server, level, session, site, villager)
    }

    override fun onReactorCaptured(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onReactorCaptured(level.server, level, session, site)
    }

    override fun onModuleInstalled(site: SiteCoreBlockEntity, slot: ModuleSlot) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onModuleInstalled(level.server, level, session, site, slot)
    }

    override fun onBuildingDestroyed(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        val session = sessionFor(level, site) ?: return
        TutorialDirector.onBuildingDestroyed(level.server, level, session, site)
    }

    private fun sessionFor(level: ServerLevel, site: SiteCoreBlockEntity): TutorialSession? =
        if (TutorialManager.isTutorialWorld(level)) TutorialManager.sessionAt(site.blockPos) else null
}
