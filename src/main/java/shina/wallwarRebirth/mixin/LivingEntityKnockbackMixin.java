package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import shina.wallwarRebirth.combat.ArrowKnockback;
import shina.wallwarRebirth.combat.ChampionCombat;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(LivingEntity.class)
public class LivingEntityKnockbackMixin {
    @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float wallwar$championDamage(float amount, ServerLevel level, DamageSource source) {
        return ChampionCombat.adjust((LivingEntity) (Object) this, source, amount);
    }

    @WrapOperation(
        method = "hurtServer",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V")
    )
    private void wallwar$scaleArrowKnockback(
        LivingEntity target, double strength, double x, double z, Operation<Void> original,
        @Local(argsOnly = true) DamageSource source
    ) {
        original.call(target, ArrowKnockback.scale(strength, source), x, z);
    }
}
