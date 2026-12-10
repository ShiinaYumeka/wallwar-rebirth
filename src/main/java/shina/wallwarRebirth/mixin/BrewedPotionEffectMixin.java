package shina.wallwarRebirth.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shina.wallwarRebirth.building.BrewedPotionEffects;

@Mixin(LivingEntity.class)
public abstract class BrewedPotionEffectMixin {
    @Inject(method = "canBeAffected", at = @At("HEAD"), cancellable = true)
    private void wallwar$allowBrewedEffect(MobEffectInstance effect, CallbackInfoReturnable<Boolean> callback) {
        if (BrewedPotionEffects.permits((LivingEntity) (Object) this, effect)) {
            callback.setReturnValue(true);
        }
    }
}
