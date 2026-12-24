package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shina.wallwarRebirth.building.BuildingBlast;
import shina.wallwarRebirth.world.ArenaRuntime;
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
    @Inject(method = "explode", at = @At("HEAD"))
    private void wallwar$terrainDamage(CallbackInfoReturnable<Integer> ci) {
        ServerExplosion blast = (ServerExplosion) (Object) this;
        BuildingBlast.vanilla(blast);
        ArenaRuntime.INSTANCE.blast(blast.level(), blast.center(), blast.radius(), Math.round(blast.radius()));
    }

    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private void wallwar$protectTerrain(List<BlockPos> positions, CallbackInfo ci) {
        ServerExplosion blast = (ServerExplosion) (Object) this;
        BuildingBlast.protect(blast.level(), positions);
        if (ArenaRuntime.INSTANCE.active(blast.level())) {
            positions.removeIf(p -> ArenaRuntime.INSTANCE.protectedBlock(blast.level(), p));
        }
    }

    @Inject(method = "interactWithBlocks", at = @At("RETURN"))
    private void wallwar$discardDestroyedScenery(List<BlockPos> positions, CallbackInfo ci) {
        ServerExplosion blast = (ServerExplosion) (Object) this;
        var plan = ArenaRuntime.INSTANCE.constructionTerrain(blast.level());
        if (plan != null) plan.getDecorations().afterExplosion(blast.level(), positions);
    }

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
