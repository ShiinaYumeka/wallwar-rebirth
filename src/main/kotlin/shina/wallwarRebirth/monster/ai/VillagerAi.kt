package shina.wallwarRebirth.monster.ai

import shina.wallwarRebirth.world.BridgeRepair
import net.minecraft.core.BlockPos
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
    private const val UNATTENDED_HELP_RANGE = 40.0

    fun tick(mob: SummonedVillager, level: ServerLevel) {
        if (!mob.isAlive) return
        SummonedUnits.prepareMovement(mob)
        mob.target = null
        mob.forgetPanic()
        val escaped = tickEscape(mob, level)
        if (mob.mind.tickVillagerRetreat(level, canMove = !escaped)) {
            BridgeRepair.pauseWhileRetreating(mob)
            MineralReactorCapture.pauseWhileRetreating(mob)
            mob.longTravel.reset()
            mob.librarianRecordTicks = 0
            mob.resetLibrarianBatch()
            if (mob.isLibrarian()) mob.librarianState = "躲避敌军中"
            return
        }
        if (escaped || BridgeRepair.redirect(mob, level)) return
        if (MineralReactorCapture.redirect(mob, level) || mob.mind.tickVillagerCommand(level)) {
            mob.longTravel.reset()
            return
        }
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

    private fun tickEscape(mob: SummonedVillager, level: ServerLevel): Boolean {
        val step = StandingTargets.nextStep(mob)
        val goal = step ?: mob.mind.villagerRetreatGoal() ?: mob.workMovement.destination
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
            mob.longTravel.reset()
            mob.navigation.stop()
            return
        }
        if (mob.mind.distanceToCenter(site.blockPos) <= MatchRules.FARMLAND_CALL_RANGE + 0.75) {
            mob.longTravel.reset()
            mob.navigation.stop()
            mob.mind.finishCall()
            if (mob.unemployed()) mob.becomeFarmer()
            mob.assignedFarm = site.blockPos.immutable()
            mob.workCrop = null
            return
        }
        val action = Work.CALL to destination
        if (mob.longTravel.isStalled(action, CALL_MAX_STALLS)) {
            mob.mind.failCall(level, "道路受阻，唤灵·村民未能抵达目标农田")
            mob.deferWorkSite(destination)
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

    private fun tickFarmer(mob: SummonedVillager, level: ServerLevel) {
        if (mob.workAge > 0) mob.workAge--
        val origin = mob.position()
        var boundSite = mob.assignedFarm?.let { pos ->
            FarmlandWork.live(level, pos, mob.summonedTeam).also { live ->
                if (live == null) mob.assignedFarm = null
            }
        }
        if (boundSite == null) {
            val adopted = FarmlandWork.nearestUnattendedFarmland(level, mob.summonedTeam, origin, mob) {
                !mob.workSiteDeferred(it)
            }
            if (adopted != null) {
                mob.assignedFarm = adopted.blockPos.immutable()
                boundSite = adopted
            }
        }
        if (mob.wheatFull()) {
            tickDeposit(mob, level, boundSite)
            return
        }
        val remembered = mob.workCrop?.takeUnless { deferIfBlocked(mob, Work.HARVEST, it) }
            ?.let { FarmlandWork.matureWheat(level, mob.summonedTeam, it) }
            ?.takeIf { plot ->
                plot.core.blockPos == boundSite?.blockPos ||
                    !FarmlandWork.hasCaretaker(level, plot.core, except = mob)
            }
        val target = remembered
            ?: boundSite?.let { FarmlandWork.nearestWheatInSite(level, it, origin) { pos -> !mob.workSiteDeferred(pos) } }
            ?: FarmlandWork.nearestUnattendedWheat(
                level,
                mob.summonedTeam,
                origin,
                seeker = mob,
                range = UNATTENDED_HELP_RANGE,
            ) { pos -> !mob.workSiteDeferred(pos) }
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
