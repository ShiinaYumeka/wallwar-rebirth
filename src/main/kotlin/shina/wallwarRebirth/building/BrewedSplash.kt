package shina.wallwarRebirth.building

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.monster.ModMonsters
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.targeting.Targeting
import xyz.nucleoid.packettweaker.PacketContext

internal class BrewedSplash(type: EntityType<out BrewedSplash>, level: Level) :
    ThrownSplashPotion(type, level), PolymerEntity {
    private var team = ""

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.SPLASH_POTION

    override fun onHitAsPotion(level: ServerLevel, item: ItemStack, hit: HitResult) {
        if (team.isEmpty() || !AgricultureWork.active(level, blockPosition())) return
        val thrower = getOwner()
        val recipe = BrewRecipe.byName(item.get(DataComponents.POTION_CONTENTS)?.customName?.orElse(null)) ?: return
        for (target in level.getEntitiesOfClass(LivingEntity::class.java, boundingBox.inflate(4.0, 2.0, 4.0))) {
            if (!target.isAlive || distanceToSqr(target) > 16.0) continue
            val targetTeam = actorTeam(target)
            if (targetTeam.isEmpty() || (target is Player && !Targeting.canTargetPlayer(target))) continue
            if (recipe.friendly) {
                if (targetTeam != team) continue
            } else if (!WallwarTeams.hostile(team, targetTeam)) continue
            when (recipe) {
                BrewRecipe.HEALING -> target.heal(8f)
                BrewRecipe.HARMING -> target.hurtServer(level, damageSources().indirectMagic(this, thrower), 8f)
                else -> BrewedPotionEffects.apply(target, recipe.instance(), thrower)
            }
        }
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putString("WallwarTeam", team)
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        team = input.getStringOr("WallwarTeam", "")
    }

    companion object {
        internal fun actorTeam(entity: LivingEntity): String = when (entity) {
            is SummonedUnit -> entity.summonedTeam
            is Player -> entity.team?.name.orEmpty()
            else -> ""
        }

        private fun create(level: ServerLevel, thrower: LivingEntity, stack: ItemStack): BrewedSplash =
            BrewedSplash(ModMonsters.BREWED_SPLASH, level).apply {
                setOwner(thrower)
                team = actorTeam(thrower)
                setPos(thrower.x, thrower.eyeY - 0.1, thrower.z)
                setItem(stack.copyWithCount(1))
            }

        fun throwFromHand(level: ServerLevel, player: Player, stack: ItemStack) {
            Projectile.spawnProjectileFromRotation(::create, level, stack, player, -20f, 0.5f, 1f)
        }

        fun throwAt(level: ServerLevel, thrower: LivingEntity, position: Vec3, recipe: BrewRecipe) {
            val stack = recipe.stack()
            val potion = create(level, thrower, stack)
            val delta = position.subtract(thrower.position())
            val lift = delta.horizontalDistance() * 0.2
            Projectile.spawnProjectileUsingShoot(potion, level, stack, delta.x, delta.y + lift, delta.z, 0.75f, 1f)
        }
    }
}
