package shina.wallwarRebirth.tutorial

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.contract.BuildingRules

internal object TutorialBuildingRules : BuildingRules {
    override fun isFrozen(level: Level, pos: BlockPos): Boolean {
        if (!TutorialManager.isTutorialWorld(level)) return false
        val session = TutorialManager.sessionAt(pos) ?: return true
        return !session.isFighting()
    }

    override fun adjustBarracksProgress(site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        if (!TutorialManager.isTutorialWorld(level)) return
        val session = TutorialManager.sessionAt(site.blockPos) ?: return
        TutorialDirector.onBarracksTick(session, site)
    }

    override fun clampDamage(site: SiteCoreBlockEntity, incoming: Int): Int {
        val world = site.level ?: return incoming
        if (!TutorialManager.isTutorialWorld(world)) return incoming
        val session = TutorialManager.sessionAt(site.blockPos) ?: return incoming
        return TutorialDirector.clampBuildingDamage(session, site, incoming)
    }

    override fun blocksDemolish(player: ServerPlayer, site: SiteCoreBlockEntity): Boolean {
        if (!TutorialManager.isTutorialWorld(player.level())) return false
        val session = TutorialManager.sessionOf(player.uuid) ?: return false
        if (!session.step.blocksDemolish) return false
        return site.team == session.redTeam
    }
}
