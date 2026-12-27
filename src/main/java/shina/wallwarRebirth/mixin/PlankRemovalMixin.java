package shina.wallwarRebirth.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shina.wallwarRebirth.world.ArenaRuntime;

@Mixin(ServerLevel.class)
abstract class PlankRemovalMixin {
    // Level.setBlock reports completed replacements here, including explosions
    // and replacements that suppress neighbor notifications.
    @Inject(method = "updatePOIOnBlockStateChange", at = @At("HEAD"))
    private void wallwar$forgetPlank(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        if (oldState.getBlock() != newState.getBlock() && oldState.is(BlockTags.PLANKS)) {
            ArenaRuntime.INSTANCE.removePlank((ServerLevel) (Object) this, pos);
        }
    }
}
