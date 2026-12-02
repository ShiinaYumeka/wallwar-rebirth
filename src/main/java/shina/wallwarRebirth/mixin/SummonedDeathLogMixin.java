package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shina.wallwarRebirth.monster.SummonedUnit;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(LivingEntity.class)
public class SummonedDeathLogMixin {
    @WrapWithCondition(
        method = "die",
        at = @At(
            value = "INVOKE",
            target = "Lorg/slf4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
            remap = false
        )
    )
    private boolean wallwar$shouldLogNamedDeath(Logger logger, String message, Object entity, Object deathMessage) {
        return !(entity instanceof SummonedUnit);
    }
}
