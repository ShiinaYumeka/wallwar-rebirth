package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.animal.bee.Bee
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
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
        customName = Component.literal("守卫蜂")
    }

    // Defenders can be counterattacked, but do not join the commandable summon roster.
    internal val defenderTeam: String get() = home?.team.orEmpty()

    internal fun hostileTo(team: String): Boolean =
        isAlive && defenderTeam.isNotEmpty() && Targeting.hostile(team, defenderTeam)

    // No scoreboard entries for attempted spawns or bees returning to storage.
    override fun getTeam() = home?.let { level().scoreboard.getPlayerTeam(it.team) }

    override fun canBeLeashed() = false
    override fun mobInteract(player: Player, hand: InteractionHand) = InteractionResult.PASS
    override fun getBaseExperienceReward(level: ServerLevel) = 0
    override fun removeWhenFarAway(distance: Double) = false

    internal fun restTicks() = if (health < maxHealth || withdrawn) MatchRules.HIVE_RECOVERY_TICKS else 0

    override fun customServerAiStep(level: ServerLevel) {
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
        if (cooldown > 0) cooldown--
        val nest = Vec3.atCenterOf(site.blockPos)
        val leash = BuildingCombat.attackRange(site) + MatchRules.HIVE_LEASH_EXTRA
        val actor = hive.intruder
        val building = hive.structure
        val distance = position().distanceToSqr(nest)
        if (distance > leash * leash || health <= MatchRules.HIVE_RETREAT_HP) withdrawn = true
        if (returning == 0 && !withdrawn) {
            // Do not commit to a round trip just because the previous target died
            // between two colony scans. A new order arrives within half a second.
            if ((actor != null && !hive.enemy(site, actor)) ||
                (building != null && (building.isRemoved || building.health <= 0))) {
                hover(nest)
                return
            }
            if (actor != null && actor.position().distanceToSqr(nest) <= leash * leash) {
                val aim = actor.boundingBox.center
                val visible = sensing.hasLineOfSight(actor)
                if (visible && actor.boundingBox.distanceToSqr(eyePosition) <= 1.6 * 1.6) {
                    if (cooldown == 0) {
                        actor.hurtServer(level, damageSources().mobAttack(this), MatchRules.HIVE_STING)
                        hive.contact(site)
                        sting()
                    }
                    hover(aim)
                } else pursue(level, site, actor, aim, visible)
                return
            }
            if (building != null && !building.isRemoved && building.health > 0 && building.team.isNotEmpty() &&
                Targeting.hostile(site.team, building.team) && building.canBeTargetedBySummons(level.gameTime)) {
                val aim = Vec3.atCenterOf(building.blockPos)
                val hit = level.clip(ClipContext(eyePosition, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
                val pos = hit.blockPos
                val exposed = hit.type == HitResult.Type.BLOCK &&
                    (pos == building.blockPos || pos in building.partPositions && !BuildingStyles.monsterIgnoresPart(building, pos))
                if (exposed && hit.location.distanceToSqr(eyePosition) <= 1.6 * 1.6) {
                    if (cooldown == 0) {
                        building.damageFromMonster(this, site.team, MatchRules.HIVE_SIEGE, pos, "守卫蜂")
                        hive.contact(site)
                        sting()
                    }
                    hover(aim)
                } else pursue(level, site, building, aim, exposed)
                return
            }
        }
        // Latched until docked. An isolated bee cannot chase again while retreating.
        if (returning == 0) {
            navigation.stop()
            nextSearch = 0
            pursuing = null
            checkLedgeAt = 0
            climbY = Double.NEGATIVE_INFINITY
        }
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

    private fun pursue(level: ServerLevel, site: SiteCoreBlockEntity, target: Any, aim: Vec3, clear: Boolean) {
        val distance = position().distanceToSqr(aim)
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
        if (stalled >= 70) site.colony?.stalled(site)
        // A clear ray can still graze a corner too narrow for the bee's body.
        fly(level, site, aim, clear && (!horizontalCollision || stalled < 16))
    }

    private fun fly(level: ServerLevel, site: SiteCoreBlockEntity, aim: Vec3, clear: Boolean) {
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
        if (climbY > y && tickCount < checkLedgeAt && !verticalCollision) {
            moveControl.setWantedPosition(aim.x, climbY, aim.z, 1.2)
            deltaMovement = Vec3(deltaMovement.x, 0.2, deltaMovement.z)
            return
        }
        climbY = Double.NEGATIVE_INFINITY
        if (clear) {
            navigation.stop()
            moveControl.setWantedPosition(aim.x, aim.y, aim.z, if (returning > 0) 1.65 else 1.15)
            return
        }
        if (tickCount < nextSearch || !navigation.isDone) return
        if (site.colony?.navigate(this, level, site, BlockPos.containing(aim)) == true) {
            nextSearch = tickCount + 20
        }
    }
}
