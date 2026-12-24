package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.EntityHitResult
import shina.wallwarRebirth.targeting.Targeting
import xyz.nucleoid.packettweaker.PacketContext

class SummonArrow(type: EntityType<out SummonArrow>, level: Level) : Arrow(type, level), PolymerEntity {
    var attackDamage: Float = 4f
    var ownerTeam: String = ""
    private var weapon = ItemStack.EMPTY
    private val hitEntities = HashSet<Int>()

    init {
        pickup = Pickup.DISALLOWED
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.ARROW

    override fun getTypeName(): Component = EntityType.ARROW.description

    override fun canHitEntity(target: Entity): Boolean {
        if (target.id in hitEntities) return false
        if (!super.canHitEntity(target)) return false
        if (target is Player && !Targeting.canTargetPlayer(target)) return false
        val ownerEntity = getOwner()
        if (ownerEntity != null && ownerEntity.isAlliedTo(target)) return false
        if (target is HiveBee) return target.hostileTo(ownerTeam)
        val other = when (target) {
            is Player -> target.team?.name ?: ""
            is SummonedUnit -> target.summonedTeam
            else -> return false
        }
        return Targeting.hostile(ownerTeam, other)
    }

    internal fun loadWeapon(level: ServerLevel, stack: ItemStack) {
        if (stack.isEmpty || !stack.isEnchanted) return
        weapon = stack.copy()
        val piercing = EnchantmentHelper.getPiercingCount(level, weapon, Items.ARROW.defaultInstance)
        setPierceLevel(piercing.coerceIn(0, 127).toByte())
        EnchantmentHelper.onProjectileSpawned(level, weapon, this) { }
    }

    override fun onHitEntity(result: EntityHitResult) {
        val target = result.entity as? LivingEntity
        val world = level() as? ServerLevel
        if (target != null && world != null) {
            val attacker = getOwner() as? LivingEntity
            val source = damageSources().arrow(this, getOwner())
            val damage = if (weapon.isEmpty) attackDamage
                else EnchantmentHelper.modifyDamage(world, weapon, target, source, attackDamage)
            if (target.hurtServer(world, source, damage)) {
                (attacker as? SummonedUnit)?.mind?.noteExchange()
                if (isOnFire) target.igniteForTicks(100)
                if (!weapon.isEmpty) {
                    val strength = EnchantmentHelper.modifyKnockback(world, weapon, target, source, 0f)
                    if (strength > 0f) target.knockback(strength * 0.6, -deltaMovement.x, -deltaMovement.z)
                }
            }
            if (pierceLevel > 0) {
                hitEntities.add(target.id)
                if (hitEntities.size <= pierceLevel) return
            }
        }
        discard()
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putFloat("AttackDamage", attackDamage)
        output.putString("OwnerTeam", ownerTeam)
        if (!weapon.isEmpty) output.store("SummonWeapon", ItemStack.OPTIONAL_CODEC, weapon)
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        attackDamage = input.getFloatOr("AttackDamage", 4f)
        ownerTeam = input.getStringOr("OwnerTeam", "")
        weapon = input.read("SummonWeapon", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY)
        pickup = Pickup.DISALLOWED
    }
}
