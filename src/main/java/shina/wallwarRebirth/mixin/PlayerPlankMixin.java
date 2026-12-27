package shina.wallwarRebirth.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shina.wallwarRebirth.world.ArenaRuntime;

@Mixin(Block.class)
abstract class PlayerPlankMixin {
    @Inject(method = "setPlacedBy", at = @At("TAIL"))
    private void wallwar$playerPlank(Level level, BlockPos pos, BlockState state, LivingEntity placer,
                                     ItemStack stack, CallbackInfo ci) {
        if (placer instanceof ServerPlayer && level instanceof ServerLevel server && state.is(BlockTags.PLANKS)) {
            ArenaRuntime.INSTANCE.placePlank(server, pos);
        }
    }
}
