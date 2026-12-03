package shina.wallwarRebirth.tutorial

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.PathfinderMob
import net.minecraft.world.entity.ai.attributes.AttributeSupplier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import xyz.nucleoid.packettweaker.PacketContext

/**
 * Tutorial scripted enemy player entity rendered as a Mannequin via Polymer.
 * Exposed in LiveTargetWorld.players so Tesla towers treat it identically to a real enemy player.
 */
class TutorialRaiderEntity(type: EntityType<out TutorialRaiderEntity>, level: Level) :
    PathfinderMob(type, level),
    PolymerEntity {
    var raiderTeam: String = ""
    var slotIndex: Int = -1
    var targetPos: BlockPos? = null
    var healthFloor: Float = 8f
    var digMinHealth: Int = 15
    var digIntervalTicks: Int = 26
    private var digTimer: Int = 0
    private var repathTimer: Int = 0

    init {
        setPersistenceRequired()
        isCustomNameVisible = true
        customName = Component.literal("敌方玩家（训练AI）").withStyle(ChatFormatting.BLUE)
        equipGear()
    }

    fun equipGear() {
        fun unbreakable(item: net.minecraft.world.item.Item): ItemStack =
            ItemStack(item).also { it.set(DataComponents.UNBREAKABLE, net.minecraft.util.Unit.INSTANCE) }
        setItemSlot(EquipmentSlot.HEAD, unbreakable(Items.IRON_HELMET))
        setItemSlot(EquipmentSlot.CHEST, unbreakable(Items.IRON_CHESTPLATE))
        setItemSlot(EquipmentSlot.LEGS, unbreakable(Items.IRON_LEGGINGS))
        setItemSlot(EquipmentSlot.FEET, unbreakable(Items.IRON_BOOTS))
        setItemSlot(EquipmentSlot.MAINHAND, unbreakable(Items.IRON_PICKAXE))
        for (slot in EquipmentSlot.entries) setDropChance(slot, 0f)
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.MANNEQUIN

    override fun registerGoals() {
        goalSelector.addGoal(0, FloatGoal(this))
    }

    override fun removeWhenFarAway(distance: Double): Boolean = false

    override fun getBaseExperienceReward(level: ServerLevel): Int = 0

    override fun dropCustomDeathLoot(level: ServerLevel, source: DamageSource, recentlyHit: Boolean) {}

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        val floor = healthFloor
        if (floor > 0f && amount > 0f) {
            val allowed = (health - floor).coerceAtLeast(0f)
            if (allowed <= 0.01f) {
                // Still show hurt flash/sound with minimal 0-damage feedback if floor reached.
                return super.hurtServer(level, source, 0f)
            }
            val hurt = super.hurtServer(level, source, minOf(amount, allowed))
            if (health < floor) health = floor
            return hurt
        }
        return super.hurtServer(level, source, amount)
    }

    override fun customServerAiStep(level: ServerLevel) {
        super.customServerAiStep(level)
        val goal = targetPos ?: return
        val site = SiteCores.find(level, goal)
        if (site == null || site.isRemoved || site.health <= 0) {
            navigation.stop()
            return
        }
        val hitBlock = nearestBlock(site)
        val center = Vec3.atCenterOf(hitBlock)
        val distSq = position().distanceToSqr(center)
        lookControl.setLookAt(center.x, center.y, center.z, 30f, 30f)
        if (distSq > 3.2 * 3.2) {
            if (--repathTimer <= 0) {
                repathTimer = 10
                navigation.moveTo(center.x, center.y, center.z, 1.0)
            }
            digTimer = 0
            return
        }
        navigation.stop()
        if (++digTimer < digIntervalTicks) return
        digTimer = 0
        swing(InteractionHand.MAIN_HAND)
        level.playSound(null, hitBlock, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.BLOCKS, 1f, 0.8f)
        if (site.health > digMinHealth) {
            site.damage(1, hitBlock, "敌方玩家", this)
        } else {
            val state = level.getBlockState(hitBlock)
            level.levelEvent(null, net.minecraft.world.level.block.LevelEvent.PARTICLES_DESTROY_BLOCK, hitBlock, net.minecraft.world.level.block.Block.getId(state))
        }
    }

    private fun nearestBlock(site: SiteCoreBlockEntity): BlockPos {
        var best = site.blockPos
        var bestDist = position().distanceToSqr(Vec3.atCenterOf(best))
        for (part in site.partPositions) {
            if (part.y < site.blockPos.y) continue
            val d = position().distanceToSqr(Vec3.atCenterOf(part))
            if (d < bestDist) {
                bestDist = d
                best = part
            }
        }
        return best
    }

    override fun addAdditionalSaveData(output: net.minecraft.world.level.storage.ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putString("RaiderTeam", raiderTeam)
        output.putInt("SlotIndex", slotIndex)
        output.putFloat("HealthFloor", healthFloor)
        output.putInt("DigMinHealth", digMinHealth)
    }

    override fun readAdditionalSaveData(input: net.minecraft.world.level.storage.ValueInput) {
        super.readAdditionalSaveData(input)
        raiderTeam = input.getStringOr("RaiderTeam", "")
        slotIndex = input.getIntOr("SlotIndex", -1)
        healthFloor = input.getFloatOr("HealthFloor", 8f)
        digMinHealth = input.getIntOr("DigMinHealth", 15)
        equipGear()
    }

    companion object {
        fun createAttributes(): AttributeSupplier.Builder =
            createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.FOLLOW_RANGE, 48.0)
    }
}
