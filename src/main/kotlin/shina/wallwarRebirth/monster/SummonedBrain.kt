package shina.wallwarRebirth.monster

import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.ScarecrowWork
import shina.wallwarRebirth.targeting.CounterTargeting
import shina.wallwarRebirth.targeting.HoldTargeting
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.targeting.TargetWorlds
import shina.wallwarRebirth.monster.ai.PillagerAi
import shina.wallwarRebirth.monster.navigation.SiegeRoutes
import shina.wallwarRebirth.monster.navigation.StandingTargets
import shina.wallwarRebirth.monster.navigation.SummonMovement
import shina.wallwarRebirth.monster.navigation.SummonPathBudget
import shina.wallwarRebirth.building.SiteCores
import java.util.UUID
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class SummonedBrain(private val mob: Mob, private val unit: SummonedUnit) {
    var chaseRadius: Double = stats.chaseRadiusStart
    private var phase = Phase.PATH
    private var focusId: UUID? = null
    private var counterSourceId: UUID? = null
    private var corePos: BlockPos? = null
    private var meleeCooldown = 0
    private var buildingCooldown = stats.buildingIntervalTicks
    private var ticksSinceExchange = 0
    private var radiusClock = 0
    private var coreTimer = MonsterRules.CORE_RETARGET_TICKS
    private var distantTimer = 0
    internal var nextGranaryHeal = 0L
    private var siegeInRange = false
    private var fangId: UUID? = null
    private val unreachableCores = HashMap<BlockPos, DeferredSiege>()
    private val targets = SummonedTargets(mob, unit, unreachableCores.keys)
    private val siegeTargets = SiegeTargets(mob, unit, targets)
    private val movement = SummonMovement(mob)
    private val siegeRoutes = SiegeRoutes(mob, movement)
    private var travelBank: BlockPos? = null
    private var travelKind: Travel? = null
    private var travelFailures = 0
    private val escape = SummonedEscape.Memory()
    private val mining = SummonedMining(mob, unit)
    private val minerRetreat = if (mob is SummonedMiner) {
        SummonedRetreat(mob, unit, MatchRules.MINER_RETREAT_NOTICE_RANGE, MatchRules.MINER_RETREAT_LOSE_RANGE)
    } else null
    private val villagerRetreat = if (mob is SummonedVillager) {
        SummonedRetreat(mob, unit, MatchRules.MINER_RETREAT_NOTICE_RANGE, MatchRules.MINER_RETREAT_LOSE_RANGE)
    } else null
    private val witchRetreat = if (mob is SummonedWitch) {
        SummonedRetreat(mob, unit, MatchRules.WITCH_RETREAT_NOTICE_RANGE, MatchRules.WITCH_RETREAT_LOSE_RANGE)
    } else null
    private var summonPos: BlockPos? = null
    private var callRequesterId: UUID? = null
    private var homePos: BlockPos? = null
    private var commandMode = CommandMode.EXPEDITION
    private var followOwnerId: UUID? = null
    private var returningToOwner = false
    private var holdEpochSeen = 0
    private var returningHome = false
    private var fuseLive = false
    private var fuseBuilding: SiteCoreBlockEntity? = null
    var enchantedByTable: Boolean = false
    private val travelSpeed = when (mob) {
        is SummonedIllusioner -> MatchRules.ILLUSIONER_WALK_SPEED
        is SummonedVillager -> MatchRules.VILLAGER_WALK_SPEED
        else -> 1.0
    }

    fun following(): Boolean = commandMode == CommandMode.FOLLOW

    fun follows(player: ServerPlayer): Boolean =
        commandMode == CommandMode.FOLLOW && followOwnerId == player.uuid

    fun carriedOre(): Int = mining.carriedOre()

    fun assignedMinerAnchor(): BlockPos? = mining.assignedAnchor()

    fun assignMinerAnchor(pos: BlockPos?, requester: UUID? = null) {
        mining.assignAnchor(pos)
        if (pos != null) {
            acceptCall(pos, requester)
        } else {
            finishCall()
        }
    }

    fun requestMinerDeliverNow(): Boolean = mining.requestDeliverNow()

    fun minerStatusSummary(level: ServerLevel): String {
        if (minerRetreat?.active == true) return "撤离避险中"
        if (following()) return "跟随玩家中"
        val dest = summonPos
        if (dest != null) {
            val site = level.getBlockEntity(dest) as? SiteCoreBlockEntity
            return when (site?.buildingId) {
                Buildings.BASE.id -> "赶往己方基地中"
                Buildings.RELAY.id -> "赶往传输装置中"
                else -> "赶往目标点中"
            }
        }
        return mining.statusText(level)
    }

    fun called(): Boolean = summonPos != null

    fun callDestination(): BlockPos? = summonPos

    fun finishCall() {
        summonPos = null
        callRequesterId = null
    }

    fun failCall(level: ServerLevel, text: String) {
        val id = callRequesterId
        finishCall()
        if (id != null) {
            level.server.playerList.getPlayer(id)?.sendSystemMessage(net.minecraft.network.chat.Component.literal(text))
        }
    }

    fun distanceToCenter(pos: BlockPos): Double = distanceToCore(pos)

    fun acceptCall(pos: BlockPos, requester: UUID? = null) {
        if (following()) becomeExpedition(leaveHold = false)
        summonPos = pos.immutable()
        callRequesterId = requester
        mining.redirect()
        phase = Phase.PATH
        focusId = null
        counterSourceId = null
        ticksSinceExchange = 0
        mob.target = null
        movement.stop()
        mob.navigation.stop()
    }

    internal fun ignoreWalls() {
        targets.ignoresWalls = true
    }

    fun bindHome(pos: BlockPos?) {
        homePos = pos?.immutable()
        val world = mob.level() as? ServerLevel
        holdEpochSeen = if (world != null) homeSite(world)?.holdEpoch ?: 0 else 0
    }

    fun homePos(): BlockPos? = homePos

    fun homeSite(level: ServerLevel): SiteCoreBlockEntity? {
        val pos = homePos ?: return null
        val site = level.getBlockEntity(pos) as? SiteCoreBlockEntity ?: return null
        if (site.isRemoved || site.buildingId != Buildings.PILLAGER.id || site.health <= 0) return null
        return site
    }

    fun rebindBuilding(from: BlockPos, site: SiteCoreBlockEntity) {
        if (homePos == from) homePos = site.blockPos.immutable()
        if (site.team != unit.summonedTeam) return
        if (stats.miner && (site.buildingId == Buildings.RELAY.id || site.buildingId == Buildings.BASE.id)) {
            if (summonPos == from) {
                summonPos = site.blockPos.immutable()
                mining.redirect()
            }
            if (mining.assignedAnchor() == from) {
                mining.assignAnchor(site.blockPos)
            }
        }
        val villager = mob as? SummonedVillager
        if (villager != null) {
            if ((site.buildingId == Buildings.FARMLAND.id || site.buildingId == Buildings.LIBRARY.id) && summonPos == from) {
                summonPos = site.blockPos.immutable()
                villager.longTravel.reset()
            }
            if (site.buildingId == Buildings.FARMLAND.id && villager.assignedFarm == from) {
                villager.assignedFarm = site.blockPos.immutable()
            }
            if (site.buildingId == Buildings.LIBRARY.id && villager.librarianLibrary == from) {
                villager.librarianLibrary = site.blockPos.immutable()
            }
            if (villager.librarianLastRecordPos == from) {
                villager.librarianLastRecordPos = site.blockPos.immutable()
            }
            villager.librarianCooldowns.remove(from)?.let { until ->
                villager.librarianCooldowns[site.blockPos.immutable()] = until
            }
        }
    }

    fun reassertIfHome(pos: BlockPos) {
        if (homePos != pos) return
        if (commandMode == CommandMode.FOLLOW) return
        enterPath()
        returningHome = false
    }

    fun holdingActive(level: ServerLevel): Boolean {
        if (commandMode == CommandMode.FOLLOW) return false
        val site = homeSite(level) ?: return false
        return site.holding && holdEpochSeen == site.holdEpoch
    }

    fun siegingTeam(team: String): Boolean {
        if (team.isEmpty() || phase != Phase.PATH) return false
        val hit = siegeTargets.nearest(stats.attackRange) ?: return false
        return hit.core.team == team
    }

    internal fun tickCombat(level: ServerLevel) {
        if (!prepare(level)) return
        refreshCommand(level)
        witchRetreat?.detect(level)
        if (witchRetreat?.active == true) {
            if (phase != Phase.PATH) enterPath()
            stopTravel()
            mob.target = null
            witchRetreat.tick(level, canMove = !escape.acted)
            return
        }
        if (commandMode == CommandMode.FOLLOW) {
            tickFollow(level)
            return
        }
        if (stats.buildingsOnly && !holdingActive(level) && (phase == Phase.COUNTER || phase == Phase.CHASE)) {
            enterPath()
        }
        if (aboveHalfCalm() && (phase == Phase.COUNTER || phase == Phase.CHASE)) enterPath()
        if (holdingActive(level)) {
            tickHold(level)
            return
        }
        returningHome = false
        when (phase) {
            Phase.COUNTER -> tickCounter(level)
            else -> if (!tryTaunt(level) && (!stats.fangs || !kiteIfThreatened(level))) tickSeek(level)
        }
    }

    internal fun witchRetreatTarget(): LivingEntity? = witchRetreat?.pursuer

    internal fun tickMinerWork(level: ServerLevel) {
        if (!prepare(level)) return
        refreshCommand(level)
        minerRetreat?.detect(level)
        if (minerRetreat?.active == true) {
            if (phase != Phase.PATH) enterPath()
            movement.stop()
            mob.target = null
            mining.pause()
            minerRetreat.tick(level, canMove = !escape.acted)
            return
        }
        if (commandMode == CommandMode.FOLLOW) {
            if (ownerAiming()) return
            val owner = followOwner(level)
            if (owner != null) {
                if (phase != Phase.PATH) enterPath()
                mob.target = null
                mining.pause()
                followMovement(level, owner)
                return
            }
            becomeExpedition(leaveHold = true)
        }
        if (phase != Phase.PATH) enterPath()
        recoverRadius()
        movement.stop()
        mob.target = null
        val destination = summonPos
        if (destination == null) mining.tick(level)
        else if (mining.advanceCall(level, destination)) finishCall()
    }

    internal fun refreshMinerRetreatPath() {
        minerRetreat?.restartPath()
    }

    internal fun evadeMinerArrow(away: Vec3) {
        minerRetreat?.evadeArrow(away)
    }

    internal fun tickVexCombat(level: ServerLevel) {
        if (!prepare(level)) return
        refreshCommand(level)
        if (commandMode == CommandMode.FOLLOW) {
            tickFollow(level)
            return
        }
        returningHome = false
        if (phase == Phase.COUNTER) {
            tickCounter(level)
            return
        }
        if (tryTaunt(level)) return
        val ordered = ownerEvokerBuilding(level)
        if (ordered != null) {
            if (phase != Phase.PATH) enterPath()
            corePos = ordered.blockPos
            flySiege(ordered)
            return
        }
        tickSeek(level)
    }

    private fun ownerEvokerBuilding(level: ServerLevel): SiteCoreBlockEntity? {
        val owner = (mob as? net.minecraft.world.entity.monster.Vex)?.owner as? SummonedEvoker ?: return null
        if (!owner.isAlive || owner.isRemoved || owner.level() !== level) return null
        return owner.mind.currentCoreIntent(level)
    }

    private fun kiteIfThreatened(level: ServerLevel): Boolean {
        val threat = nearestFangThreat(level) ?: return false
        refreshCore(level)
        if (phase != Phase.CHASE || focusId != threat.uuid) enterChase(threat)
        else mob.target = threat
        fleeFrom(threat)
        (unit as? SummonedEvoker)?.offerFangTarget(threat)
        return true
    }

    private fun fleeFrom(threat: LivingEntity, anchor: Vec3? = null, leash: Double? = null) {
        val level = mob.level() as? ServerLevel ?: return
        val away = mob.position().subtract(threat.position()).multiply(1.0, 0.0, 1.0).normalize()
        val direction = if (away.lengthSqr() > 0.01) away else Vec3(1.0, 0.0, 0.0)
        val threatPos = threat.position()
        val goal = mob.position().add(direction.scale(6.0))
        movement.move(Travel.RETREAT to threat.uuid, goal, MatchRules.EVOKER_RETREAT_SPEED, urgent = true, refreshDistance = 4.0, validate = { path ->
            val farther = Vec3.atBottomCenterOf(path.target).distanceToSqr(threatPos) > mob.position().distanceToSqr(threatPos)
            path.canReach() && farther && (anchor == null || leash == null ||
                (path.nextNodeIndex until path.nodeCount).all {
                    Vec3.atBottomCenterOf(path.getNodePos(it)).distanceToSqr(anchor) <= leash * leash
                })
        }) {
            val origin = mob.position()
            val stands = listOf(0f, 0.65f, -0.65f, 1.15f, -1.15f).mapNotNull { angle ->
                val goal = origin.add(direction.yRot(angle).scale(6.0))
                val feet = StandingTargets.at(level, mob, BlockPos.containing(goal)) ?: return@mapNotNull null
                val point = Vec3.atBottomCenterOf(feet)
                if (feet == movement.rejectedTarget || point.distanceToSqr(threatPos) <= origin.distanceToSqr(threatPos)) return@mapNotNull null
                feet.takeIf { anchor == null || leash == null || point.distanceToSqr(anchor) <= leash * leash }
            }.toSet()
            StandingTargets.path(mob, stands)
        }
        mob.lookControl.setLookAt(threat)
    }

    private fun nearestFangThreat(level: ServerLevel): LivingEntity? {
        if (!stats.fangs) return null
        val range = MatchRules.EVOKER_FANG_RANGE
        val kept = living(level, fangId)
        if (kept != null && fangEnemy(kept) && distanceToEntity(kept) <= range && !livingScanDue()) return kept
        if (!livingScanDue()) {
            fangId = null
            return null
        }
        var best: LivingEntity? = null
        var bestDist = range
        fun consider(entity: LivingEntity) {
            val dist = distanceToEntity(entity)
            if (dist > range) return
            val chosen = best
            if (chosen == null || dist < bestDist || (dist == bestDist && entity.id < chosen.id)) {
                best = entity
                bestDist = dist
            }
        }
        for ((entity) in TargetWorlds.world.players(level)) {
            val player = entity as? ServerPlayer ?: continue
            if (Targeting.canSeek(player) && targets.isHostilePlayer(player)) consider(player)
        }
        for ((living, team) in TargetWorlds.world.summons(level)) {
            if (living === mob || !Targeting.canSeek(living)) continue
            if (unit.summonedTeam != team) consider(living)
        }
        fangId = best?.uuid
        return best
    }

    private fun fangEnemy(entity: LivingEntity): Boolean =
        Targeting.canSeek(entity) && targets.isHostileActor(entity)

    private fun livingScanDue(): Boolean {
        val spread = mob.id and Int.MAX_VALUE
        return (mob.tickCount + spread) % MonsterRules.REPATH_TICKS == 0
    }

    internal fun currentCoreIntent(level: ServerLevel): SiteCoreBlockEntity? {
        val pos = corePos ?: return null
        val core = SiteCores.find(level, pos) ?: return null
        return core.takeIf { it.health > 0 && targets.isHostileCore(it) }
    }

    internal fun tickVillagerCommand(level: ServerLevel): Boolean {
        if (!mob.isAlive) return true
        refreshCommand(level)
        if (commandMode != CommandMode.FOLLOW) return false
        if (!prepare(level)) return true
        tickFollow(level)
        return true
    }

    internal fun isVillagerRetreating(): Boolean = villagerRetreat?.active == true

    internal fun villagerRetreatGoal(): Vec3? = villagerRetreat?.escapeGoal()

    internal fun tickVillagerRetreat(level: ServerLevel, canMove: Boolean): Boolean {
        val retreat = villagerRetreat ?: return false
        retreat.detect(level)
        if (!retreat.active) return false
        retreat.tick(level, canMove = canMove)
        return true
    }

    internal fun armCreeper() {
        (mob as? SummonedCreeper)?.arm(fuseLive, fuseBuilding)
    }

    private fun prepare(level: ServerLevel): Boolean {
        if (!mob.isAlive) return false
        fuseLive = false
        fuseBuilding = null
        // Villagers also run this step while following, after their work AI has prepared movement.
        if (mob !is SummonedVillager) SummonedUnits.prepareMovement(unit)
        if (meleeCooldown > 0) meleeCooldown--
        ticksSinceExchange++
        if (unreachableCores.isNotEmpty()) {
            val checkTerrain = livingScanDue()
            unreachableCores.values.removeIf { it.retry(mob.tickCount, level, checkTerrain) }
        }
        val lockedCore = corePos?.let { SiteCores.find(level, it) }
        if (lockedCore?.canBeTargetedBySummons(level.gameTime) == false) {
            corePos = null
            coreTimer = MonsterRules.CORE_RETARGET_TICKS
            distantTimer = 0
            siegeTargets.invalidate()
            siegeRoutes.stop()
        }
        if (unit.kindId != SummonedVex.VEX_ID) tickEscape(level)
        siegeInRange = false
        return true
    }

    fun dropHiddenTarget() {
        val target = mob.target ?: return
        if (canKeepFocus(target)) return
        if (phase == Phase.COUNTER) {
            focusId = null
            mob.target = null
            mob.navigation.stop()
        } else {
            enterPath()
        }
    }

    internal fun canKeepFocus(entity: LivingEntity): Boolean =
        Targeting.canSeek(entity) || (phase == Phase.COUNTER && entity.uuid == counterSourceId)

    private fun tickEscape(level: ServerLevel) {
        val step = StandingTargets.nextStep(mob)
        val goal = step ?: travelGoal(level)
        val trying = step != null || (!siegeInRange && goal != null && mob.position().distanceToSqr(goal) > 1.0)
        SummonedEscape.tick(mob, level, goal, trying, escape)
        if (escape.acted) SummonPathBudget.pause(mob)
    }

    private fun travelGoal(level: ServerLevel): Vec3? {
        if (minerRetreat?.active == true) return minerRetreat.escapeGoal()
        if (witchRetreat?.active == true) return witchRetreat.escapeGoal()
        mining.travelDestination()?.let { return it }
        movement.destination?.let { return it }
        val focus = mob.target
        if (focus != null && focus.isAlive && distanceToEntity(focus) > stats.attackRange + 0.5) {
            return focus.position()
        }
        if (phase != Phase.PATH || holdingActive(level) || following()) return null
        val core = currentCoreIntent(level)
        if (core != null) return Vec3.atCenterOf(core.blockPos)
        return null
    }

    fun onDamaged(level: ServerLevel, source: DamageSource) {
        if (source.`is`(DamageTypes.THORNS) || witchRetreat?.active == true) return
        val sourceEntity = source.entity as? LivingEntity
        if (minerRetreat != null) {
            val dangerPos = sourceEntity?.position() ?: source.sourcePosition ?: mob.position()
            mining.markDanger(dangerPos)
            if (sourceEntity != null && (sourceEntity is ServerPlayer || sourceEntity is SummonedUnit)) {
                minerRetreat.hurtBy(sourceEntity)
            } else {
                minerRetreat.evadeDanger(dangerPos)
            }
            return
        }
        if (villagerRetreat != null) {
            val dangerPos = sourceEntity?.position() ?: source.sourcePosition ?: mob.position()
            if (sourceEntity != null && (sourceEntity is ServerPlayer || sourceEntity is SummonedUnit)) {
                villagerRetreat.hurtBy(sourceEntity)
            } else {
                villagerRetreat.evadeDanger(dangerPos)
            }
            return
        }
        if (stats.buildingsOnly && !holdingActive(level)) return
        if (aboveHalfCalm()) return
        if (commandMode == CommandMode.FOLLOW && suppressesFollowCounter(level)) return
        if (holdingActive(level)) {
            onHoldDamaged(level, source)
            return
        }
        val attacker = sourceEntity?.let(targets::redirectActor)
        if (attacker != null && Targeting.canSeek(attacker) && shouldKeepCurrentTarget(level, attacker)) return
        val chosen = CounterTargeting.select(
            TargetWorlds.world,
            level,
            mob.position(),
            unit.summonedTeam,
            chaseRadius,
            mob,
            attacker,
            targets::redirectActor,
        ) ?: return
        phase = Phase.COUNTER
        counterSourceId = attacker?.uuid
        focusId = chosen.uuid
        ticksSinceExchange = 0
        mob.target = chosen
    }

    fun noteExchange() {
        ticksSinceExchange = 0
    }

    fun save(output: net.minecraft.world.level.storage.ValueOutput) {
        output.putString("Kind", unit.kindId)
        if (unit.summonedTeam.isNotEmpty()) {
            output.putString("Team", unit.summonedTeam)
        }
        output.putString("Phase", phase.name)
        output.putDouble("ChaseRadius", chaseRadius)
        output.putInt("MeleeCooldown", meleeCooldown)
        output.putInt("BuildingCooldown", buildingCooldown)
        output.putInt("TicksSinceExchange", ticksSinceExchange)
        output.putInt("RadiusClock", radiusClock)
        output.putInt("CoreTimer", coreTimer)
        val pos = corePos
        output.putBoolean("HasCore", pos != null)
        if (pos != null) {
            output.putInt("CoreX", pos.x)
            output.putInt("CoreY", pos.y)
            output.putInt("CoreZ", pos.z)
        }
        output.putString("Focus", focusId?.toString() ?: "")
        output.putString("CounterSource", counterSourceId?.toString() ?: "")
        mining.save(output)
        writeBrainPos(output, "Summon", summonPos)
        writeBrainPos(output, "Home", homePos)
        output.putString("CommandMode", commandMode.name)
        output.putString("FollowOwner", followOwnerId?.toString() ?: "")
        output.putBoolean("ReturningToOwner", returningToOwner)
        output.putInt("HoldEpochSeen", holdEpochSeen)
        if (enchantedByTable) output.putBoolean("EnchantedByTable", true)
        if (nextGranaryHeal > 0) output.putLong("NextGranaryHeal", nextGranaryHeal)
    }

    fun load(input: net.minecraft.world.level.storage.ValueInput) {
        unit.kindId = input.getStringOr("Kind", unit.kindId)
        if (Monsters.byId(unit.kindId) == null) unit.kindId = Monsters.ZOMBIE.id
        val storedTeam = input.getStringOr("Team", "")
        unit.summonedTeam = storedTeam.ifEmpty { "" }
        nextGranaryHeal = input.getLongOr("NextGranaryHeal", 0L)
        phase = runCatching { Phase.valueOf(input.getStringOr("Phase", Phase.PATH.name)) }.getOrDefault(Phase.PATH)
        chaseRadius = input.getDoubleOr("ChaseRadius", stats.chaseRadiusStart)
        if (unit.kindId == SummonedVex.VEX_ID) chaseRadius = stats.chaseRadiusMax
        meleeCooldown = input.getIntOr("MeleeCooldown", 0)
        buildingCooldown = input.getIntOr("BuildingCooldown", stats.buildingIntervalTicks)
        ticksSinceExchange = input.getIntOr("TicksSinceExchange", 0)
        radiusClock = input.getIntOr("RadiusClock", 0)
        coreTimer = input.getIntOr("CoreTimer", MonsterRules.CORE_RETARGET_TICKS)
        corePos = if (input.getBooleanOr("HasCore", false)) {
            BlockPos(
                input.getIntOr("CoreX", 0),
                input.getIntOr("CoreY", 0),
                input.getIntOr("CoreZ", 0),
            )
        } else {
            null
        }
        focusId = readId(input, "Focus")
        counterSourceId = readId(input, "CounterSource")
        mining.load(input)
        summonPos = readBrainPos(input, "Summon")
        homePos = readBrainPos(input, "Home")
        commandMode = runCatching {
            CommandMode.valueOf(input.getStringOr("CommandMode", CommandMode.EXPEDITION.name))
        }.getOrDefault(CommandMode.EXPEDITION)
        followOwnerId = readId(input, "FollowOwner")
        returningToOwner = input.getBooleanOr("ReturningToOwner", false)
        if (stats.miner && called() && following()) becomeExpedition(leaveHold = false)
        holdEpochSeen = input.getIntOr("HoldEpochSeen", 0)
        enchantedByTable = input.getBooleanOr("EnchantedByTable", false)
        SummonedGear.applyStats(mob, stats, fill = false)
    }

    private fun tickHold(level: ServerLevel) {
        val site = homeSite(level)
        if (site == null) {
            returningHome = false
            when (phase) {
                Phase.COUNTER -> tickCounter(level)
                else -> tickSeek(level)
            }
            return
        }
        val origin = Vec3.atCenterOf(site.holdOrigin())
        val range = MatchRules.PILLAGER_HOLD_RANGE
        val distance = Targeting.distanceToBox(origin, mob.boundingBox)
        if (distance > range) {
            returningHome = true
            phase = Phase.PATH
            focusId = null
            counterSourceId = null
            mob.target = null
            travelNear(level, Travel.HOLD_RETURN, origin, 4.0)
            return
        }
        returningHome = false
        if (phase == Phase.COUNTER) {
            tickHoldCounter(level, origin, range)
            return
        }
        if (tryTaunt(level, origin, range)) return
        val kept = living(level, focusId)
        val keptInRange = kept != null && Targeting.canSeek(kept) &&
            Targeting.distanceToBox(origin, kept.boundingBox) <= range
        if (kept != null && phase == Phase.CHASE && keptInRange && !livingScanDue()) {
            holdAttack(kept, origin, range)
            return
        }
        if (!livingScanDue()) {
            if (phase == Phase.CHASE) enterPath()
            patrolHold(level, origin, range)
            return
        }
        val target = HoldTargeting.select(TargetWorlds.world, level, origin, unit.summonedTeam, range, mob)
        if (target == null) {
            patrolHold(level, origin, range)
            return
        }
        if (phase != Phase.CHASE || focusId != target.uuid) enterChase(target)
        holdAttack(target, origin, range)
        if (Targeting.distanceToBox(origin, target.boundingBox) > range || !target.isAlive) {
            enterPath()
            patrolHold(level, origin, range)
        }
    }

    private fun holdAttack(target: LivingEntity, origin: Vec3, range: Double) {
        if (stats.fangs && distanceToEntity(target) <= MatchRules.EVOKER_FANG_RANGE) {
            fleeFrom(target, origin, range)
            (unit as? SummonedEvoker)?.offerFangTarget(target)
        } else {
            tryAttack(target)
        }
    }

    private fun tickHoldCounter(level: ServerLevel, origin: Vec3, range: Double) {
        val focus = living(level, focusId)
        if (focus == null || !canKeepFocus(focus) || Targeting.distanceToBox(origin, focus.boundingBox) > range) {
            enterPath()
            return
        }
        if (focus is ServerPlayer && !Targeting.canTargetPlayer(focus)) {
            enterPath()
            return
        }
        if (stats.fangs && distanceToEntity(focus) <= MatchRules.EVOKER_FANG_RANGE) {
            fleeFrom(focus, origin, range)
            (unit as? SummonedEvoker)?.offerFangTarget(focus)
        } else {
            tryAttack(focus)
        }
        if (ticksSinceExchange >= MonsterRules.COUNTER_END_TICKS) enterPath()
    }

    private fun onHoldDamaged(level: ServerLevel, source: DamageSource) {
        val site = homeSite(level) ?: return
        val origin = Vec3.atCenterOf(site.holdOrigin())
        val range = MatchRules.PILLAGER_HOLD_RANGE
        val attacker = source.entity as? LivingEntity ?: return
        if (!targets.isHostileActor(attacker)) return
        if (Targeting.distanceToBox(origin, attacker.boundingBox) > range) return
        val hiddenPlayer = attacker is ServerPlayer && attacker.isInvisible
        if (!hiddenPlayer && shouldKeepCurrentTarget(level, attacker)) return
        val chosen = if (hiddenPlayer) attacker
        else HoldTargeting.select(TargetWorlds.world, level, origin, unit.summonedTeam, range, mob) ?: attacker
        if (chosen is ServerPlayer && !Targeting.canTargetPlayer(chosen)) return
        if (Targeting.distanceToBox(origin, chosen.boundingBox) > range) return
        phase = Phase.COUNTER
        counterSourceId = attacker.uuid
        focusId = chosen.uuid
        ticksSinceExchange = 0
        mob.target = chosen
    }

    private fun patrolHold(level: ServerLevel, origin: Vec3, range: Double) {
        if (phase != Phase.PATH) enterPath()
        siegeRoutes.stop()
        mob.target = null
        movement.move(Travel.HOLD_PATROL, origin, travelSpeed, accept = { it.canReach() }) {
            val stands = LinkedHashSet<BlockPos>()
            repeat(6) {
                val angle = mob.random.nextDouble() * Math.PI * 2
                val dist = 2.0 + mob.random.nextDouble() * (range * 0.6 - 2.0)
                val column = BlockPos.containing(origin.x + cos(angle) * dist, mob.y, origin.z + sin(angle) * dist)
                val feet = StandingTargets.at(level, mob, column) ?: return@repeat
                if (mob.position().distanceToSqr(Vec3.atBottomCenterOf(feet)) > 4.0) stands.add(feet)
            }
            StandingTargets.path(mob, stands)
        }
    }

    private fun tryTaunt(level: ServerLevel, origin: Vec3? = null, leash: Double = 0.0): Boolean {
        val core = ScarecrowWork.target(level, mob, unit.summonedTeam, origin, leash) ?: return false
        if (phase != Phase.PATH) enterPath()
        mob.target = null
        focusCore(core)
        siege(core, forced = true)
        return true
    }

    private fun tickSeek(level: ServerLevel) {
        val core = refreshCore(level)
        if (core != null) {
            if (phase != Phase.PATH) {
                phase = Phase.PATH
                focusId = null
                counterSourceId = null
                mob.target = null
                ticksSinceExchange = 0
                radiusClock = 0
            }
            siege(core)
            return
        }
        if (!skipsLiving() && keepOrScanLiving(level)) return
        if (phase != Phase.PATH) enterPath()
        if (distantTimer > 0 && distantTimer < MonsterRules.CORE_RETARGET_TICKS) {
            distantTimer++
            val held = currentCoreIntent(level)
            if (held != null) siege(held) else {
                recoverRadius()
                siegeRoutes.stop()
                mob.navigation.stop()
            }
            return
        }
        distantTimer = 0
        val distant = targets.chooseCore(level, radius = null)
        if (distant != null) {
            focusCore(distant)
            distantTimer = 1
            siege(distant)
            return
        }
        distantTimer = 1
        recoverRadius()
        siegeRoutes.stop()
        mob.navigation.stop()
    }

    private fun siege(core: SiteCoreBlockEntity, forced: Boolean = false) {
        if (targets.skipsBuilding(core)) return
        val only = core.takeIf { forced }
        if (unit.kindId == SummonedVex.VEX_ID) {
            flySiege(core, only)
            return
        }
        if (escape.acted) return
        val level = mob.level() as? ServerLevel ?: return
        recoverRadius()
        if (stats.fangs) {
            if (siegeTargets.nearest(stats.attackRange, only) == null) {
                approachSiege(level, core)
                return
            }
            siegeInRange = true
            siegeRoutes.stop()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(core.blockPos))
            (unit as? SummonedEvoker)?.trySummonVex(level)
            return
        }
        val wall = if (!stats.ignoresDefensive) siegeRoutes.blockingWall(level, core, unit.summonedTeam, stats.attackRange) else null
        val hit = wall?.let { SiegeHit(it.core, it.pos) } ?: siegeTargets.nearest(stats.attackRange, only)
        if (stats.explodes) {
            if (hit != null) {
                siegeInRange = true
                siegeRoutes.stop()
                mob.navigation.stop()
                mob.lookControl.setLookAt(Vec3.atCenterOf(hit.pos))
                fuseLive = true
                fuseBuilding = hit.core
            } else {
                approachSiege(level, core)
            }
            return
        }
        if (wall != null || hit?.core === core || distanceToCore(core.blockPos) <= stats.attackRange) {
            siegeInRange = true
            siegeRoutes.stop()
            mob.navigation.stop()
            mob.lookControl.setLookAt(Vec3.atCenterOf(hit?.pos ?: core.blockPos))
        } else {
            approachSiege(level, core)
        }
        buildingCooldown--
        if (buildingCooldown <= 0 && hit != null) {
            buildingCooldown = stats.buildingIntervalTicks
            mob.lookControl.setLookAt(Vec3.atCenterOf(hit.pos))
            swingAtBuilding()
            val name = Monsters.byId(unit.kindId)?.displayName ?: unit.kindId
            hit.core.damageFromMonster(mob, unit.summonedTeam, stats.buildingDamage, hit.pos, name)
        }
    }

    private fun approachSiege(level: ServerLevel, core: SiteCoreBlockEntity) {
        if (siegeRoutes.isStalled(core)) {
            val blocked = siegeRoutes.obstruction(level, core)
            unreachableCores[core.blockPos.immutable()] = DeferredSiege(
                mob.tickCount + CORE_RETRY_TICKS + (mob.id and 15),
                blocked,
                blocked?.let(level::getBlockState),
            )
            corePos = null
            coreTimer = MonsterRules.CORE_RETARGET_TICKS
            distantTimer = 0
            enterPath()
            return
        }
        siegeRoutes.approach(level, core, stats.attackRange, travelSpeed)
    }

    internal var buildingSwing: (ServerLevel) -> Unit = { _ ->
        mob.swing(InteractionHand.MAIN_HAND)
    }

    private fun swingAtBuilding() {
        val world = mob.level() as? ServerLevel ?: return
        buildingSwing(world)
    }

    private fun flySiege(core: SiteCoreBlockEntity, only: SiteCoreBlockEntity? = null) {
        recoverRadius()
        movement.stop()
        mob.navigation.stop()
        val aim = Vec3.atCenterOf(core.blockPos)
        mob.lookControl.setLookAt(aim)
        mob.moveControl.setWantedPosition(aim.x, aim.y, aim.z, 1.0)
        val hit = siegeTargets.nearest(stats.attackRange, only)
        if (hit == null || hit.core.blockPos != core.blockPos) return
        buildingCooldown--
        if (buildingCooldown > 0) return
        buildingCooldown = stats.buildingIntervalTicks
        mob.lookControl.setLookAt(Vec3.atCenterOf(hit.pos))
        swingAtBuilding()
        val name = Monsters.byId(unit.kindId)?.displayName ?: unit.kindId
        hit.core.damageFromMonster(mob, unit.summonedTeam, stats.buildingDamage, hit.pos, name)
    }

    private fun recoverRadius() {
        radiusClock++
        if (radiusClock >= MonsterRules.SECOND_TICKS) {
            radiusClock = 0
            val cap = stats.chaseRadiusMax
            chaseRadius = min(cap, chaseRadius + MonsterRules.RADIUS_RECOVER_PER_SECOND)
        }
    }

    private fun tickChase(level: ServerLevel, stick: Boolean = false) {
        val target = living(level, focusId)?.let(targets::redirectActor)
        if (target == null || !Targeting.canSeek(target) ||
            (!stick && (!targets.inReach(target, chaseRadius) || !targets.canRouteLiving(level, target, chaseRadius)))
        ) {
            enterPath()
            return
        }
        focusId = target.uuid
        tryAttack(target)
        if (stats.explodes && mob.distanceTo(target) <= stats.attackRange) fuseLive = true
        if (unit.kindId != SummonedVex.VEX_ID) {
            if (ticksSinceExchange >= MonsterRules.CHASE_LOSE_INTEREST_TICKS) {
                radiusClock++
                if (radiusClock >= MonsterRules.SECOND_TICKS) {
                    radiusClock = 0
                    chaseRadius = (chaseRadius - MonsterRules.RADIUS_SHRINK_PER_SECOND).coerceAtLeast(0.0)
                }
            } else {
                radiusClock = 0
            }
        }
        if (!stick && !targets.inReach(target, chaseRadius)) enterPath()
    }

    private fun tickCounter(level: ServerLevel) {
        var focus = living(level, focusId)?.let(targets::redirectActor)
        val focusOk = focus != null && canKeepFocus(focus) && targets.inReach(focus, chaseRadius)
        val enemies = if (!focusOk || livingScanDue()) targets.enemiesInRadius(level, chaseRadius, ::canKeepFocus) else null
        if (!focusOk) {
            focus = enemies?.let(targets::nearestEnemy)
            focusId = focus?.uuid
            if (focus == null) mob.target = null
        }
        if (focus != null) {
            focusId = focus.uuid
            tryAttack(focus)
            if (stats.fangs && distanceToEntity(focus) <= MatchRules.EVOKER_FANG_RANGE) {
                fleeFrom(focus)
                (unit as? SummonedEvoker)?.offerFangTarget(focus)
            }
            if (stats.explodes && mob.distanceTo(focus) <= stats.attackRange) fuseLive = true
        }
        val source = living(level, counterSourceId)
        val sourceGone = source == null || !targets.inReach(source, chaseRadius)
        val timedOut = unit.kindId != SummonedVex.VEX_ID && ticksSinceExchange >= MonsterRules.COUNTER_END_TICKS
        if (timedOut || (sourceGone && enemies != null && enemies.isEmpty())) {
            enterPath()
        }
    }

    private fun enterChase(target: LivingEntity) {
        phase = Phase.CHASE
        focusId = target.uuid
        counterSourceId = null
        ticksSinceExchange = 0
        radiusClock = 0
        stopTravel()
        mob.target = target
    }

    private fun enterPath() {
        phase = Phase.PATH
        focusId = null
        counterSourceId = null
        ticksSinceExchange = 0
        radiusClock = 0
        stopTravel()
        mob.target = null
        mob.navigation.stop()
    }

    private fun tryAttack(target: LivingEntity) {
        siegeRoutes.stop()
        val level = mob.level() as? ServerLevel
        val isMeleeGround = unit.kindId != SummonedVex.VEX_ID &&
            stats.bowRange == null && !stats.fangs && !stats.usesCrossbow && mob !is SummonedWitch
        if (level != null && isMeleeGround && distanceToEntity(target) > stats.attackRange + 0.5) {
            val bank = shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), target.blockPosition())
            if (bank != null) {
                mob.target = null
                travelNear(level, Travel.CHASE, target.position(), stats.attackRange)
                return
            }
        }
        if (!stats.fangs) movement.stop()
        mob.target = target
        (unit as? SummonedPillager)?.crossbowAi?.engage(target)
    }

    internal fun combatArea(level: ServerLevel): PillagerAi.CombatArea? {
        val owner = followOwner(level)
        if (owner != null) return PillagerAi.CombatArea(owner.position(), MatchRules.FOLLOW_LEASH)
        val site = homeSite(level) ?: return null
        if (!site.holding || holdEpochSeen != site.holdEpoch) return null
        return PillagerAi.CombatArea(Vec3.atCenterOf(site.holdOrigin()), MatchRules.PILLAGER_HOLD_RANGE)
    }

    internal fun canMoveForCombat(): Boolean = !escape.acted

    fun shoot(level: ServerLevel, target: LivingEntity, speedMultiplier: Float = 1f): Boolean {
        if (!canKeepFocus(target)) return false
        val weapon = mob.mainHandItem
        val start = mob.eyePosition
        val dx = target.x - mob.x
        val dz = target.z - mob.z
        val horizontal = sqrt(dx * dx + dz * dz)
        val dy = target.getY(0.333) - start.y
        val spread = (14 - level.difficulty.id * 4).coerceAtLeast(0).toFloat()
        // Faster arrows spend less time falling before they reach the target.
        val dropCompensation = horizontal * 0.2 / (speedMultiplier * speedMultiplier)
        val shots = if (stats.usesCrossbow) weapon.get(DataComponents.CHARGED_PROJECTILES)?.items?.size ?: 1 else 1
        var fired = false
        for (index in 0 until shots.coerceAtLeast(1)) {
            val angle = Math.toRadians((index - (shots - 1) * 0.5) * 10).toFloat()
            val direction = Vec3(dx, dy + dropCompensation, dz).yRot(angle)
            val arrow = SummonArrow(ModMonsters.SUMMON_ARROW, level)
            arrow.attackDamage = stats.playerAttack.toFloat()
            arrow.ownerTeam = unit.summonedTeam
            arrow.owner = mob
            arrow.snapTo(start.x, start.y, start.z, mob.yRot, mob.xRot)
            arrow.shoot(direction.x, direction.y, direction.z, MonsterRules.SKELETON_BOW_SPEED * speedMultiplier, spread)
            arrow.loadWeapon(level, weapon)
            if (level.addFreshEntity(arrow)) fired = true
        }
        if (!fired) return false
        val pitch = 1f / (mob.random.nextFloat() * 0.4f + 0.8f)
        val sound = if (stats.usesCrossbow) SoundEvents.CROSSBOW_SHOOT else SoundEvents.SKELETON_SHOOT
        mob.playSound(sound, 1f, pitch)
        return true
    }

    private fun currentCore(level: ServerLevel): SiteCoreBlockEntity? {
        val pos = corePos ?: return null
        val core = SiteCores.find(level, pos) ?: return null
        return core.takeIf {
            targets.isHostileCore(it) &&
                distanceToCore(it.blockPos) <= chaseRadius &&
                targets.canRouteCore(level, it.blockPos, chaseRadius)
        }
    }

    private fun keepOrScanLiving(level: ServerLevel): Boolean {
        val kept = living(level, focusId)
        if (kept != null && phase == Phase.CHASE && Targeting.canSeek(kept) && targets.inReach(kept, chaseRadius) &&
            (kept is SummonedUnit || !livingScanDue())
        ) {
            tickChase(level)
            return true
        }
        if (!livingScanDue()) return false
        val monster = targets.preferredMonster(level, living(level, focusId) as? SummonedUnit, chaseRadius)
        if (monster != null) {
            if (phase != Phase.CHASE || focusId != monster.living().uuid) enterChase(monster.living())
            tickChase(level)
            return true
        }
        val player = targets.preferredPlayer(level, living(level, focusId) as? ServerPlayer, chaseRadius)
        if (player != null) {
            if (phase != Phase.CHASE || focusId != player.uuid) enterChase(player)
            tickChase(level)
            return true
        }
        return false
    }

    private fun refreshCore(level: ServerLevel): SiteCoreBlockEntity? {
        val current = currentCore(level)
        coreTimer++
        if (current != null && coreTimer < MonsterRules.CORE_RETARGET_TICKS) return current
        if (coreTimer < MonsterRules.CORE_RETARGET_TICKS) return null
        coreTimer = 0
        val near = targets.chooseCore(level, chaseRadius)
        if (near != null) {
            focusCore(near)
            return near
        }
        if (currentCoreIntent(level) == null) corePos = null
        return null
    }

    private fun focusCore(core: SiteCoreBlockEntity) {
        if (corePos == core.blockPos) return
        corePos = core.blockPos
        siegeRoutes.stop()
        mob.navigation.stop()
    }

    private fun living(level: ServerLevel, id: UUID?): LivingEntity? {
        val entity = id?.let { level.getEntity(it) } as? LivingEntity ?: return null
        if (!entity.isAlive || entity.isRemoved) return null
        return entity
    }

    private fun distanceToEntity(entity: Entity): Double = mob.position().distanceTo(entity.position())

    private fun distanceToCore(pos: BlockPos): Double = mob.position().distanceTo(Vec3.atCenterOf(pos))

    private fun attackReach(): Double = stats.bowRange ?: stats.attackRange

    private fun currentTargetDistance(level: ServerLevel): Double? {
        if (phase == Phase.CHASE || phase == Phase.COUNTER) {
            val focus = living(level, focusId)
            if (focus != null && canKeepFocus(focus)) return distanceToEntity(focus)
        }
        val core = currentCoreIntent(level)
        if (core != null) return distanceToCore(core.blockPos)
        return null
    }

    private fun shouldKeepCurrentTarget(level: ServerLevel, attacker: LivingEntity): Boolean {
        val current = currentTargetDistance(level) ?: return false
        val attackerDistance = distanceToEntity(attacker)
        return current < attackerDistance && attackerDistance > attackReach()
    }

    private fun aboveHalfCalm(): Boolean = stats.calmAboveHalf && mob.health > mob.maxHealth * 0.5f

    private fun skipsLiving(): Boolean = stats.buildingsOnly || aboveHalfCalm()

    private val stats: MonsterDefinition
        get() = Monsters.byId(unit.kindId) ?: Monsters.ZOMBIE

    private enum class Phase {
        PATH,
        CHASE,
        COUNTER,
    }

    fun applyCommand(player: ServerPlayer, follow: Boolean) {
        if (follow) {
            if (stats.miner && called()) {
                finishCall()
                mining.redirect()
            }
            commandMode = CommandMode.FOLLOW
            followOwnerId = player.uuid
            returningToOwner = false
        } else {
            becomeExpedition(leaveHold = true)
        }
        enterPath()
    }

    fun recallHold(site: SiteCoreBlockEntity) {
        if (homePos != site.blockPos) return
        if (commandMode == CommandMode.FOLLOW) return
        holdEpochSeen = site.holdEpoch
        enterPath()
        returningHome = false
    }

    private fun becomeExpedition(leaveHold: Boolean) {
        commandMode = CommandMode.EXPEDITION
        followOwnerId = null
        returningToOwner = false
        if (leaveHold) {
            val world = mob.level() as? ServerLevel
            val site = world?.let { homeSite(it) }
            holdEpochSeen = if (site != null) site.holdEpoch - 1 else -1
        }
    }

    private fun refreshCommand(level: ServerLevel) {
        if (commandMode != CommandMode.FOLLOW) return
        if (ownerAiming()) return
        if (followOwner(level) == null) becomeExpedition(leaveHold = true)
    }

    private fun ownerAiming(): Boolean {
        val id = followOwnerId ?: return false
        return Targeting.isAiming(id)
    }

    private fun followOwner(level: ServerLevel): ServerPlayer? {
        if (commandMode != CommandMode.FOLLOW) return null
        val id = followOwnerId ?: return null
        val player = level.server.playerList.getPlayer(id) ?: return null
        if (!player.isAlive || player.isSpectator) return null
        if (player.level() !== level) return null
        if (!Match.isFight()) return null
        val member = Match.member(id) ?: return null
        if (member.team.isEmpty() || member.team != unit.summonedTeam) return null
        return player
    }

    private fun suppressesFollowCounter(level: ServerLevel): Boolean {
        if (returningToOwner) return true
        val owner = followOwner(level) ?: return true
        return distanceToEntity(owner) > MatchRules.FOLLOW_LEASH
    }

    private fun tickFollow(level: ServerLevel) {
        if (ownerAiming()) return
        val owner = followOwner(level)
        if (owner == null) {
            becomeExpedition(leaveHold = true)
            if (stats.buildingsOnly && !holdingActive(level) && (phase == Phase.COUNTER || phase == Phase.CHASE)) {
                enterPath()
            }
            if (aboveHalfCalm() && (phase == Phase.COUNTER || phase == Phase.CHASE)) enterPath()
            if (holdingActive(level)) {
                tickHold(level)
                return
            }
            returningHome = false
            when (phase) {
                Phase.COUNTER -> tickCounter(level)
                else -> tickSeek(level)
            }
            return
        }
        val distance = distanceToEntity(owner)
        if (distance > MatchRules.FOLLOW_LEASH) returningToOwner = true
        else if (distance <= MatchRules.FOLLOW_RESUME) returningToOwner = false
        if (returningToOwner) {
            if (phase == Phase.COUNTER) enterPath()
            mob.target = null
            followMovement(level, owner)
            return
        }
        if (phase == Phase.COUNTER) {
            tickCounter(level)
            return
        }
        tickFollowSeek(level, owner)
    }

    private fun tickFollowSeek(level: ServerLevel, owner: ServerPlayer) {
        if (tryTaunt(level, owner.position(), MatchRules.FOLLOW_LEASH)) return
        if (!skipsLiving()) {
            val kept = living(level, focusId)
            if (kept != null && phase == Phase.CHASE && Targeting.canSeek(kept) && targets.inReach(kept, chaseRadius) && !livingScanDue()) {
                tickChase(level)
                return
            }
            if (livingScanDue()) {
                val player = targets.preferredPlayer(level, living(level, focusId) as? ServerPlayer, chaseRadius)
                if (player != null) {
                    if (phase != Phase.CHASE || focusId != player.uuid) enterChase(player)
                    tickChase(level)
                    return
                }
                val monster = targets.preferredMonster(level, living(level, focusId) as? SummonedUnit, chaseRadius)
                if (monster != null) {
                    if (phase != Phase.CHASE || focusId != monster.living().uuid) enterChase(monster.living())
                    tickChase(level)
                    return
                }
            }
        }
        val core = refreshCore(level)
        if (core != null) {
            siege(core)
            return
        }
        if (phase != Phase.PATH) enterPath()
        followMovement(level, owner)
    }

    private fun followMovement(level: ServerLevel, owner: ServerPlayer) {
        if (mob.distanceToSqr(owner) <= 4.0) {
            stopTravel()
            return
        }
        travelNear(level, Travel.FOLLOW, owner.position(), 3.0)
    }

    private fun travelNear(level: ServerLevel, travel: Travel, goal: Vec3, reach: Double) {
        siegeRoutes.stop()
        val goalPos = BlockPos.containing(goal)
        if (travelKind != travel) {
            travelKind = travel
            travelBank = shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), goalPos)
            travelFailures = movement.failures
        }
        val failedNow = movement.failures > travelFailures
        travelFailures = movement.failures
        val current = travelBank
        if (failedNow) {
            travelBank = shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), goalPos)
        } else if (current == null) {
            if (!movement.isMoving() || (mob.tickCount + mob.id) % 10 == 0) {
                travelBank = shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), goalPos)
            }
        } else if (mob.position().distanceToSqr(Vec3.atCenterOf(current)) <= 12.25) {
            travelBank = shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), goalPos)
        } else if ((mob.tickCount + mob.id) % 20 == 0 &&
            shina.wallwarRebirth.world.ArenaBridges.waypoint(level, mob.blockPosition(), goalPos) == null
        ) {
            travelBank = null
        }
        val bank = travelBank
        if (bank != null) {
            movement.move(
                travel,
                Vec3.atCenterOf(bank),
                travelSpeed,
                refreshDistance = 4.0,
                accept = movement::useful,
            ) {
                val stand = StandingTargets.at(level, mob, bank) ?: bank
                mob.navigation.createPath(stand, 1)
                    ?: StandingTargets.approach(level, mob, bank, 2.5, movement.rejectedTarget)
            }
            return
        }
        movement.move(travel, goal, travelSpeed, accept = movement::useful) {
            StandingTargets.approach(level, mob, goalPos, reach)
        }
    }

    private fun stopTravel() {
        siegeRoutes.stop()
        movement.stop()
        travelBank = null
        travelKind = null
        travelFailures = 0
    }

    private enum class Travel { FOLLOW, HOLD_RETURN, HOLD_PATROL, RETREAT, CHASE }

    private data class DeferredSiege(val until: Int, val obstruction: BlockPos?, val state: BlockState?) {
        fun retry(tick: Int, level: ServerLevel, checkTerrain: Boolean): Boolean =
            tick >= until || (checkTerrain && obstruction != null && StandingTargets.loaded(level, obstruction) &&
                level.getBlockState(obstruction) != state)
    }

    private enum class CommandMode {
        EXPEDITION,
        FOLLOW,
    }

    companion object {
        private const val CORE_RETRY_TICKS = 5 * MatchRules.TICKS_PER_SECOND
        private fun readId(input: net.minecraft.world.level.storage.ValueInput, key: String): UUID? {
            val text = input.getStringOr(key, "")
            if (text.isEmpty()) return null
            return runCatching { UUID.fromString(text) }.getOrNull()
        }
    }
}

internal fun writeBrainPos(output: net.minecraft.world.level.storage.ValueOutput, name: String, pos: BlockPos?) {
    output.putBoolean("Has$name", pos != null)
    if (pos == null) return
    output.putInt("${name}X", pos.x)
    output.putInt("${name}Y", pos.y)
    output.putInt("${name}Z", pos.z)
}

internal fun readBrainPos(input: net.minecraft.world.level.storage.ValueInput, name: String): BlockPos? {
    if (!input.getBooleanOr("Has$name", false)) return null
    return BlockPos(input.getIntOr("${name}X", 0), input.getIntOr("${name}Y", 0), input.getIntOr("${name}Z", 0))
}
