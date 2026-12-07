package shina.wallwarRebirth.monster.ai

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.ai.util.DefaultRandomPos
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.FarmlandWork
import shina.wallwarRebirth.building.LibraryWork
import shina.wallwarRebirth.building.MineralReactorCapture
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.rules.MatchRules

object VillagerAi {
    private enum class Work { CALL, HARVEST, DEPOSIT, NEAR_FARM, WANDER }

    private const val WANDER_HORIZONTAL = 10
    private const val WANDER_VERTICAL = 7

    fun tick(mob: SummonedVillager, level: ServerLevel) {
        if (!mob.isAlive) return
        if (MineralReactorCapture.redirect(mob, level) || mob.mind.tickVillagerCommand(level)) {
            mob.workMovement.stop()
            return
        }
        SummonedUnits.add(mob)
        mob.target = null
        mob.forgetPanic()
        val destination = mob.mind.callDestination()
        if (destination != null) {
            tickCall(mob, level, destination)
            return
        }
        if (mob.isLibrarian()) {
            LibrarianAi.tick(mob, level)
            return
        }
        if (mob.isFarmer()) {
            tickFarmer(mob, level)
            return
        }
        val idle = FarmlandWork.nearestIdle(level, mob.summonedTeam, mob.position(), mob)
        if (idle != null) {
            mob.mind.acceptCall(idle.blockPos)
            tickCall(mob, level, idle.blockPos)
            return
        }
        wander(mob)
    }

    private fun tickCall(mob: SummonedVillager, level: ServerLevel, destination: BlockPos) {
        val library = LibraryWork.live(level, destination, mob.summonedTeam)
        if (library != null) {
            LibrarianAi.tickCallToLibrary(mob, level, library)
            return
        }
        val site = FarmlandWork.live(level, destination, mob.summonedTeam)
        if (site == null || deferIfBlocked(mob, Work.CALL, destination)) {
            mob.mind.finishCall()
            mob.workMovement.stop()
            mob.navigation.stop()
            return
        }
        if (mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE) {
            mob.workMovement.stop()
            mob.navigation.stop()
            mob.mind.finishCall()
            mob.becomeFarmer()
            return
        }
        pathTo(mob, level, Work.CALL, site.blockPos, MatchRules.FARMLAND_CALL_RANGE)
    }

    private fun tickFarmer(mob: SummonedVillager, level: ServerLevel) {
        if (mob.workAge > 0) mob.workAge--
        if (mob.wheatFull()) {
            tickDeposit(mob, level)
            return
        }
        val origin = mob.position()
        val remembered = mob.workCrop?.takeUnless { deferIfBlocked(mob, Work.HARVEST, it) }
        val target = remembered?.let { FarmlandWork.matureWheat(level, mob.summonedTeam, it) }
            ?: FarmlandWork.nearestWheat(level, mob.summonedTeam, origin, accept = { !mob.workSiteDeferred(it) })
        mob.workCrop = target?.pos
        if (target != null) {
            if (origin.distanceTo(Vec3.atCenterOf(target.pos)) <= MatchRules.FARMER_WORK_RANGE) {
                mob.workMovement.stop()
                mob.navigation.stop()
                mob.lookControl.setLookAt(Vec3.atCenterOf(target.pos))
                if (mob.workAge > 0) return
                if (!FarmlandWork.harvestForFarmer(level, target, mob)) return
                mob.workCrop = null
                mob.swing(InteractionHand.MAIN_HAND)
                return
            }
            pathTo(mob, level, Work.HARVEST, target.pos, MatchRules.FARMER_WORK_RANGE)
            return
        }
        if (mob.wheatCount() > 0) {
            tickDeposit(mob, level)
            return
        }
        wanderNearFarm(mob, level)
    }

    private fun tickDeposit(mob: SummonedVillager, level: ServerLevel) {
        val site = FarmlandWork.nearestFriendly(level, mob.summonedTeam, mob.position()) {
            !mob.workSiteDeferred(it) && !deferIfBlocked(mob, Work.DEPOSIT, it)
        }
        if (site == null) {
            wander(mob)
            return
        }
        if (mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE) {
            mob.workMovement.stop()
            mob.navigation.stop()
            if (FarmlandWork.deposit(site, mob)) {
                mob.workAge = 0
            } else {
                mob.deferWorkSite(site.blockPos)
            }
            return
        }
        pathTo(mob, level, Work.DEPOSIT, site.blockPos, MatchRules.FARMLAND_CALL_RANGE)
    }

    private fun wanderNearFarm(mob: SummonedVillager, level: ServerLevel) {
        val site = FarmlandWork.nearestFriendly(level, mob.summonedTeam, mob.position()) {
            !mob.workSiteDeferred(it) && !deferIfBlocked(mob, Work.NEAR_FARM, it)
        }
        if (site == null) {
            wander(mob)
            return
        }
        if (mob.mind.distanceToCenter(site.blockPos) > MatchRules.FARMLAND_PRESENCE) {
            pathTo(mob, level, Work.NEAR_FARM, site.blockPos, MatchRules.FARMLAND_PRESENCE)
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

    private fun pathTo(mob: SummonedVillager, level: ServerLevel, work: Work, pos: BlockPos, reach: Double) {
        val goal = Vec3.atCenterOf(pos)
        mob.workMovement.move(
            work to pos,
            goal,
            MatchRules.VILLAGER_WALK_SPEED,
            accept = mob.workMovement::useful,
            arrived = { mob.position().distanceToSqr(goal) <= reach * reach },
        ) {
            StandingTargets.approach(level, mob, pos, reach, mob.workMovement.rejectedTarget, partialFloor = true)
        }
    }

    private fun deferIfBlocked(mob: SummonedVillager, work: Work, pos: BlockPos): Boolean {
        if (!mob.workMovement.failed(work to pos, 3)) return false
        mob.deferWorkSite(pos)
        return true
    }
}
