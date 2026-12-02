package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shina.wallwarRebirth.match.Match;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(ServerExplosion.class)
public class ServerExplosionMixin {
    @WrapOperation(method = "hurtEntities", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/level/ExplosionDamageCalculator;getEntityDamageAmount(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;F)F"))
    private float wallwar$tntPlayerDamage(ExplosionDamageCalculator calculator, Explosion explosion,
                                         Entity entity, float exposure, Operation<Float> original) {
        Entity source = explosion.getDirectSourceEntity();
        if (entity instanceof ServerPlayer && Match.INSTANCE.isArena(explosion.level()) &&
            (source instanceof PrimedTnt || source instanceof MinecartTNT)) exposure = 1.0F;
        return original.call(calculator, explosion, entity, exposure);
    }
}
