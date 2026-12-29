package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.animal.bee.Bee
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import shina.wallwarRebirth.building.BrewedPotionEffects
import shina.wallwarRebirth.building.HiveBudget
import shina.wallwarRebirth.building.BuildingCombat
import shina.wallwarRebirth.building.BuildingStyles
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import xyz.nucleoid.packettweaker.PacketContext

/** A building defender, independent of barracks orders and vanilla pollination. */
class HiveBee(type: EntityType<out HiveBee>, level: Level) : Bee(type, level), PolymerEntity {
    private var home: SiteCoreBlockEntity? = null
    private var expedition: BeeExpedition? = null
    private var expeditionLevel = 1
    private var returning = 0
    private var withdrawn = false
    private var cooldown = 0
    private var nextSearch = 0
    private var pursuing: Any? = null
    private var bestDistance = Double.MAX_VALUE
    private var climbY = Double.NEGATIVE_INFINITY
    private var checkLedgeAt = 0
    private var pathIndex = 0
    private var lastProgress = 0

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.BEE

    override fun registerGoals() {
        // Bee initializes internal goal references used by its damage handler.
        super.registerGoals()
        goalSelector.removeAllGoals { true }
        targetSelector.removeAllGoals { true }
    }

    internal fun bind(site: SiteCoreBlockEntity) {
        home = site
        setPersistenceRequired()
    }

    // Defenders can be counterattacked, but do not join the commandable summon roster.
    internal val defenderTeam: String get() = home?.team ?: expedition?.team.orEmpty()

    internal fun depart(team: String, hiveLevel: Int) {
        expeditionLevel = hiveLevel.coerceIn(1, MatchRules.HIVE_STING.size)
        home = null
        expedition = BeeExpedition(team)
        returning = 0
        resetFlight()
        setPersistenceRequired()
    }

    // The colony saves its own defenders. Detached bees persist independently.
    override fun shouldBeSaved() = expedition != null && super.shouldBeSaved()

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        expedition?.let {
            output.putString("ExpeditionTeam", it.team)
            output.putInt("HiveLevel", expeditionLevel)
        }
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        val team = input.getStringOr("ExpeditionTeam", "")
        if (team.isNotEmpty()) depart(team, input.getIntOr("HiveLevel", 1))
    }

    internal fun hostileTo(team: String): Boolean =
        isAlive && defenderTeam.isNotEmpty() && Targeting.hostile(team, defenderTeam)

    internal fun showTeam() {
        SummonedGear.applyIdentity(this, defenderTeam, NAME)
    }

    private companion object {
        const val NAME = "唤灵·蜜蜂"
    }

    override fun canBeLeashed() = false
    override fun mobInteract(player: Player, hand: InteractionHand) = InteractionResult.PASS
    override fun getBaseExperienceReward(level: ServerLevel) = 0
    override fun removeWhenFarAway(distance: Double) = false

    internal fun restTicks() = if (health < maxHealth || withdrawn) MatchRules.HIVE_RECOVERY_TICKS else 0

    override fun customServerAiStep(level: ServerLevel) {
        if (cooldown > 0) cooldown--
        val orders = expedition
        if (orders != null) {
            if (Match.frozen(level) || Ports.buildingRules.isFrozen(level, blockPosition())) {
                discard()
                return
            }
            orders.update(this, level)
            val actor = orders.actor
            val unit = actor as? SummonedUnit
            val building = orders.building
            when {
                actor != null && unit != null && actor.level() === level && unit.summonedTeam.isNotEmpty() &&
                    Targeting.hostile(orders.team, unit.summonedTeam) && Targeting.canSeek(actor) ->
                    attackActor(level, null, actor)
                building != null && validBuilding(level, building) -> attackBuilding(level, null, building)
                else -> navigation.stop()
            }
            return
        }
        val site = home
        val hive = site?.colony
        if (site == null || hive == null || site.isRemoved || site.health <= 0 || site.level !== level) {
            discard()
            return
        }
        if (Match.frozen(level) || Ports.buildingRules.isFrozen(level, site.blockPos)) {
            hive.land(this, site)
            return
        }
        val nest = Vec3.atCenterOf(site.blockPos)
        val leash = BuildingCombat.attackRange(site) + MatchRules.HIVE_LEASH_EXTRA
        val actor = hive.intruder
        val building = hive.structure
        val distance = position().distanceToSqr(nest)
        if (distance > leash * leash || health < maxHealth * MatchRules.HIVE_RETREAT_FRACTION) withdrawn = true
        if (returning == 0 && !withdrawn) {
            // Do not commit to a round trip just because the previous target died
            // between two colony scans. A new order arrives within half a second.
            if ((actor != null && !hive.enemy(site, actor)) ||
                (building != null && (building.isRemoved || building.health <= 0))) {
                hover(nest)
                return
            }
            if (actor != null && actor.position().distanceToSqr(nest) <= leash * leash) {
                attackActor(level, site, actor)
                return
            }
            if (building != null && validBuilding(level, building)) {
                attackBuilding(level, site, building)
                return
            }
        }
        // Latched until docked. An isolated bee cannot chase again while retreating.
        if (returning == 0) resetFlight()
        if (distance <= 3.0 * 3.0 || ++returning >= 120) {
            hive.land(this, site)
        } else {
            // Approach the outside of the nest. A path to the solid core can
            // stop several blocks short and never cross the docking radius.
            val hit = level.clip(ClipContext(eyePosition, nest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
            val clear = hit.type == HitResult.Type.MISS || hit.blockPos == site.blockPos || hit.blockPos in site.partPositions
            val approach = nest.add(position().subtract(nest).normalize().scale(2.6))
            fly(level, site, approach, clear)
        }
    }

    private fun resetFlight() {
        navigation.stop()
        nextSearch = 0
        pursuing = null
        checkLedgeAt = 0
        climbY = Double.NEGATIVE_INFINITY
    }

    private fun validBuilding(level: ServerLevel, site: SiteCoreBlockEntity) =
        !site.isRemoved && site.health > 0 && site.level === level && site.team.isNotEmpty() &&
            Targeting.hostile(defenderTeam, site.team) && site.canBeTargetedBySummons(level.gameTime)

    private fun attackActor(level: ServerLevel, site: SiteCoreBlockEntity?, actor: LivingEntity) {
        val aim = actor.boundingBox.center
        if (cruise(level, site, actor, aim)) return
        val visible = sensing.hasLineOfSight(actor)
        if (visible && actor.boundingBox.distanceToSqr(eyePosition) <= 1.6 * 1.6) {
            if (cooldown == 0) {
                val rank = (site?.buildingLevel ?: expeditionLevel) - 1
                if (actor.hurtServer(level, damageSources().mobAttack(this), MatchRules.HIVE_STING[rank].toFloat()) && actor.isAlive) {
                    BrewedPotionEffects.apply(actor, MobEffectInstance(MobEffects.POISON, MatchRules.HIVE_POISON_SECONDS[rank] * MatchRules.TICKS_PER_SECOND, 0), this)
                }
                site?.colony?.contact(site)
                sting()
            }
            hover(aim)
        } else pursue(level, site, actor, aim, visible)
    }

    private fun attackBuilding(level: ServerLevel, site: SiteCoreBlockEntity?, building: SiteCoreBlockEntity) {
        val aim = Vec3.atCenterOf(building.blockPos)
        if (cruise(level, site, building, aim)) return
        val hit = level.clip(ClipContext(eyePosition, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        val pos = hit.blockPos
        val exposed = hit.type == HitResult.Type.BLOCK &&
            (pos == building.blockPos || pos in building.partPositions && !BuildingStyles.monsterIgnoresPart(building, pos))
        if (exposed && hit.location.distanceToSqr(eyePosition) <= 1.6 * 1.6) {
            if (cooldown == 0) {
                building.damageFromMonster(this, defenderTeam, MatchRules.HIVE_SIEGE, pos, NAME)
                site?.colony?.contact(site)
                sting()
            }
            hover(aim)
        } else pursue(level, site, building, aim, exposed)
    }

    // Bound ray length and path requests even when crossing a 300-block arena.
    private fun cruise(level: ServerLevel, site: SiteCoreBlockEntity?, target: Any, aim: Vec3): Boolean {
        if (site != null || position().distanceToSqr(aim) <= 16.0 * 16.0) return false
        val step = position().add(aim.add(0.0, 5.0, 0.0).subtract(position()).normalize().scale(10.0))
        val hit = level.clip(ClipContext(eyePosition, step, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        pursue(level, null, target, step, hit.type == HitResult.Type.MISS, aim)
        return true
    }

    private fun sting() {
        lastProgress = tickCount
        cooldown = MatchRules.HIVE_ATTACK_TICKS
        playSound(net.minecraft.sounds.SoundEvents.BEE_STING, 0.6f, 1.1f)
    }

    private fun hover(aim: Vec3) {
        navigation.stop()
        moveControl.setWantedPosition(x, y, z, 1.0)
        lookControl.setLookAt(aim.x, aim.y, aim.z)
    }

    private fun pursue(level: ServerLevel, site: SiteCoreBlockEntity?, target: Any, aim: Vec3, clear: Boolean, goal: Vec3 = aim) {
        val distance = position().distanceToSqr(goal)
        if (pursuing !== target) {
            pursuing = target
            checkLedgeAt = 0
            climbY = Double.NEGATIVE_INFINITY
            bestDistance = Double.MAX_VALUE
            navigation.stop()
        }
        if (distance + 0.5 < bestDistance) {
            bestDistance = distance
            lastProgress = tickCount
        }
        // Climbing a cliff can initially increase straight-line distance.
        val node = navigation.path?.nextNodeIndex ?: 0
        if (node > pathIndex) lastProgress = tickCount
        pathIndex = node
        val stalled = tickCount - lastProgress
        if (stalled >= 70) {
            if (site != null) site.colony?.stalled(site)
            else {
                expedition?.stalled(tickCount)
                resetFlight()
                return
            }
        }
        // A clear ray can still graze a corner too narrow for the bee's body.
        fly(level, site, aim, clear && (!horizontalCollision || stalled < 16))
    }

    private fun fly(level: ServerLevel, site: SiteCoreBlockEntity?, aim: Vec3, clear: Boolean) {
        // A short wall needs only a climb and a straight crossing. The vanilla
        // flyer can otherwise keep steering into a diagonal node inside the lip.
        if (!clear && tickCount >= checkLedgeAt && navigation.isDone) {
            checkLedgeAt = tickCount + 30
            val hit = level.clip(ClipContext(eyePosition, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
            if (hit.type == HitResult.Type.BLOCK && hit.location.distanceToSqr(eyePosition) < 36.0) {
                val face = hit.blockPos
                for (height in 1..5) {
                    val top = face.above(height)
                    if (top.y > blockY + 5) break
                    if (level.getBlockState(top).isAir) {
                        climbY = top.y + 0.45
                        break
                    }
                }
            }
        }
        // Stay level across the lip until the downward ray clears the wall.
        if (climbY.isFinite() && tickCount < checkLedgeAt && !verticalCollision && (climbY > y || !clear)) {
            moveControl.setWantedPosition(aim.x, climbY, aim.z, 1.2)
            deltaMovement = Vec3(deltaMovement.x, if (climbY > y) 0.2 else 0.0, deltaMovement.z)
            return
        }
        climbY = Double.NEGATIVE_INFINITY
        if (clear) {
            navigation.stop()
            moveControl.setWantedPosition(aim.x, aim.y, aim.z, if (returning > 0) 2.1 else 1.15)
            return
        }
        if (tickCount < nextSearch || !navigation.isDone) return
        if (site == null) {
            if (!HiveBudget.forLevel(level).search()) return
            navigation.createPath(BlockPos.containing(aim), 1)?.let { navigation.moveTo(it, 1.1) }
            nextSearch = tickCount + 20
        } else if (site.colony?.navigate(this, level, site, BlockPos.containing(aim)) == true) {
            nextSearch = tickCount + 20
        }
    }
}
