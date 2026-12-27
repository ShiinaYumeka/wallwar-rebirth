package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shina.wallwarRebirth.monster.SummonedUnit;
import shina.wallwarRebirth.world.ArenaRuntime;

@Mixin(WalkNodeEvaluator.class)
abstract class SummonedWalkMixin {
    // Apply before vanilla caches the result for this mob. Never change the
    // shared terrain cache or reject an entire path after the search.
    @ModifyReturnValue(method = "getPathTypeOfMob", at = @At("RETURN"))
    private PathType wallwar$avoidPlayerPlanks(PathType type, PathfindingContext context,
                                               int x, int y, int z, Mob mob) {
        if (mob instanceof SummonedUnit && ArenaRuntime.INSTANCE.playerPlank(mob.level(), x, y - 1, z)) {
            return PathType.BLOCKED;
        }
        return type;
    }
}
