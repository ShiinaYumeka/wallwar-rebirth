package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shina.wallwarRebirth.building.TowerArrow;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(AbstractArrow.class)
public class AbstractArrowCollisionMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/level/Level;clipIncludingBorder(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult wallwar$skipTowerOrigin(Level level, ClipContext clip, Operation<BlockHitResult> original) {
        if ((Object) this instanceof TowerArrow arrow) clip = arrow.flightClip(clip);
        return original.call(level, clip);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape wallwar$skipTowerOriginContainment(BlockState state, BlockGetter level, BlockPos pos, Operation<VoxelShape> original) {
        if ((Object) this instanceof TowerArrow arrow && arrow.ignoresOriginBlock(level, pos)) return Shapes.empty();
        return original.call(state, level, pos);
    }
}
