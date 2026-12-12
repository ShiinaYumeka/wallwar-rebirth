package shina.wallwarRebirth.monster.ai

import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.ai.util.DefaultRandomPos
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.FarmlandWork
import shina.wallwarRebirth.building.LibraryWork
import shina.wallwarRebirth.building.MineralReactorCapture
import shina.wallwarRebirth.monster.SummonedEscape
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonPathBudget
import shina.wallwarRebirth.rules.MatchRules

object VillagerAi {
    private enum class Work { CALL, HARVEST, DEPOSIT, NEAR_FARM, WANDER }

    private const val WANDER_HORIZONTAL = 10
    private const val WANDER_VERTICAL = 7
    private const val CALL_MAX_STALLS = 8
    private const val WORK_MAX_STALLS = 4
    private const val CALL_EVADE_RANGE = 6.5

    fun tick(mob: SummonedVillager, level: ServerLevel) {
        if (!mob.isAlive) return
        if (MineralReactorCapture.redirect(mob, level) || mob.mind.tickVillagerCommand(level)) {
            mob.longTravel.reset()
            return
        }
        SummonedUnits.add(mob)
        mob.target = null
        mob.forgetPanic()
        if (tickEscape(mob, level)) return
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
        if (LibrarianAi.tryEvadeThreat(mob, level, CALL_EVADE_RANGE)) return
        val idle = FarmlandWork.nearestIdle(level, mob.summonedTeam, mob.position(), mob)
        if (idle != null) {
            mob.mind.acceptCall(idle.blockPos)
            tickCall(mob, level, idle.blockPos)
            return
        }
        wander(mob)
    }

    private fun tickEscape(mob: SummonedVillager, level: ServerLevel): Boolean {
        val step = StandingTargets.nextStep(mob)
        val goal = step ?: mob.workMovement.destination
        val trying = step != null || (goal != null && mob.position().distanceToSqr(goal) > 1.0)
        SummonedEscape.tick(mob, level, goal, trying, mob.escape)
        if (mob.escape.acted) {
            SummonPathBudget.pause(mob)
            return true
        }
        return false
    }

    private fun tickCall(mob: SummonedVillager, level: ServerLevel, destination: BlockPos) {
        val library = LibraryWork.live(level, destination, mob.summonedTeam)
        if (library != null) {
            LibrarianAi.tickCallToLibrary(mob, level, library)
            return
        }
        val site = FarmlandWork.live(level, destination, mob.summonedTeam)
        if (site == null) {
            mob.mind.finishCall()
            mob.callRequester = null
            mob.longTravel.reset()
            mob.navigation.stop()
            return
        }
        if (LibrarianAi.tryEvadeThreat(mob, level, CALL_EVADE_RANGE)) return
        if (mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE + 0.75) {
            mob.longTravel.reset()
            mob.navigation.stop()
            mob.mind.finishCall()
            mob.callRequester = null
            if (mob.unemployed()) mob.becomeFarmer()
            mob.assignedFarm = site.blockPos.immutable()
            return
        }
        val action = Work.CALL to destination
        if (mob.longTravel.isStalled(action, CALL_MAX_STALLS)) {
            notifyCallFailed(mob, level, "道路受阻，唤灵·村民未能抵达目标农田")
            mob.deferWorkSite(destination)
            mob.mind.finishCall()
            mob.callRequester = null
            mob.longTravel.reset()
            mob.navigation.stop()
            return
        }
        mob.longTravel.travelTo(
            action = action,
            level = level,
            goal = site.blockPos,
            reach = MatchRules.FARMLAND_CALL_RANGE + 0.5,
            speed = MatchRules.VILLAGER_WALK_SPEED,
            urgent = true,
            partialFloor = true,
        ) { mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE + 0.75 }
    }

    internal fun notifyCallFailed(mob: SummonedVillager, level: ServerLevel, text: String) {
        val id = mob.callRequester ?: return
        level.server.playerList.getPlayer(id)?.sendSystemMessage(Component.literal(text))
    }

    private fun tickFarmer(mob: SummonedVillager, level: ServerLevel) {
        if (mob.workAge > 0) mob.workAge--
        if (LibrarianAi.tryEvadeThreat(mob, level, CALL_EVADE_RANGE)) return
        val boundSite = mob.assignedFarm?.let { pos ->
            FarmlandWork.live(level, pos, mob.summonedTeam).also { live ->
                if (live == null) mob.assignedFarm = null
            }
        }
        if (mob.wheatFull()) {
            tickDeposit(mob, level, boundSite)
            return
        }
        val origin = mob.position()
        val remembered = mob.workCrop?.takeUnless { deferIfBlocked(mob, Work.HARVEST, it) }
        val target = remembered?.let { FarmlandWork.matureWheat(level, mob.summonedTeam, it) }
            ?: boundSite?.let { FarmlandWork.nearestWheatInSite(level, it, origin) { pos -> !mob.workSiteDeferred(pos) } }
            ?: if (boundSite == null) {
                FarmlandWork.nearestWheat(level, mob.summonedTeam, origin, accept = { !mob.workSiteDeferred(it) })
            } else {
                null
            }
        mob.workCrop = target?.pos
        if (target != null) {
            if (origin.distanceTo(Vec3.atCenterOf(target.pos)) <= MatchRules.FARMER_WORK_RANGE) {
                mob.longTravel.reset()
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
            tickDeposit(mob, level, boundSite)
            return
        }
        wanderNearFarm(mob, level, boundSite)
    }

    private fun tickDeposit(mob: SummonedVillager, level: ServerLevel, boundSite: shina.wallwarRebirth.building.SiteCoreBlockEntity?) {
        val site = boundSite?.takeUnless { mob.workSiteDeferred(it.blockPos) || deferIfBlocked(mob, Work.DEPOSIT, it.blockPos) }
            ?: FarmlandWork.nearestFriendly(level, mob.summonedTeam, mob.position()) {
                !mob.workSiteDeferred(it) && !deferIfBlocked(mob, Work.DEPOSIT, it)
            }
        if (site == null) {
            wander(mob)
            return
        }
        if (mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE + 0.5) {
            mob.longTravel.reset()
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

    private fun wanderNearFarm(mob: SummonedVillager, level: ServerLevel, boundSite: shina.wallwarRebirth.building.SiteCoreBlockEntity?) {
        val site = boundSite?.takeUnless { mob.workSiteDeferred(it.blockPos) || deferIfBlocked(mob, Work.NEAR_FARM, it.blockPos) }
            ?: FarmlandWork.nearestFriendly(level, mob.summonedTeam, mob.position()) {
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
        mob.longTravel.travelTo(
            action = work to pos,
            level = level,
            goal = pos,
            reach = reach,
            speed = MatchRules.VILLAGER_WALK_SPEED,
            urgent = false,
            partialFloor = true,
        ) { mob.position().distanceToSqr(Vec3.atCenterOf(pos)) <= reach * reach }
    }

    private fun deferIfBlocked(mob: SummonedVillager, work: Work, pos: BlockPos): Boolean {
        if (!mob.longTravel.isStalled(work to pos, WORK_MAX_STALLS)) return false
        mob.deferWorkSite(pos)
        return true
    }
}
