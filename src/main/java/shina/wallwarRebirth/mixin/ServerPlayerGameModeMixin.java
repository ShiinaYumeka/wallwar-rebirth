package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shina.wallwarRebirth.building.BuildingMining;
import shina.wallwarRebirth.building.SiteCoreBlockEntity;
import shina.wallwarRebirth.match.Match;
import shina.wallwarRebirth.server.MiningLockAccess;
import shina.wallwarRebirth.tutorial.TutorialManager;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(value = ServerPlayerGameMode.class, priority = 900)
public abstract class ServerPlayerGameModeMixin implements MiningLockAccess {
    @Shadow
    @Final
    protected ServerPlayer player;
    @Shadow protected ServerLevel level;
    @Shadow private boolean isDestroyingBlock;
    @Shadow private boolean hasDelayedDestroy;
    @Shadow private BlockPos destroyPos;
    @Shadow private int lastSentState;
    @Shadow private int gameTicks;

    // Expire a session if the client stops swinging without sending an abort.
    @Unique private static final int MINING_SWING_TIMEOUT = 12;
    @Unique private boolean wallwar$breakLocked;
    @Unique private double wallwar$buildingProgress;
    @Unique private SiteCoreBlockEntity wallwar$minedCore;
    @Unique private BlockPos wallwar$lastBuildingPos;
    @Unique private int wallwar$crackStage = -1;
    @Unique private int wallwar$lastMiningSwing;

    @WrapOperation(method = "handleBlockBreakAction", at = @At(value = "INVOKE", ordinal = 0, target =
        "Lnet/minecraft/world/level/block/state/BlockState;getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
    private float wallwar$skipVanillaInstantMine(
        BlockState state, Player miner, BlockGetter getter, BlockPos pos, Operation<Float> original
    ) {
        return BuildingMining.holds(this.player.level(), pos, state) ? 0f : original.call(state, miner, getter, pos);
    }

    @WrapOperation(method = "handleBlockBreakAction", at = @At(value = "INVOKE", ordinal = 0, target =
        "Lnet/minecraft/server/level/ServerPlayerGameMode;destroyAndAck(Lnet/minecraft/core/BlockPos;ILjava/lang/String;)V"))
    private void wallwar$creativeBuildingHit(
        ServerPlayerGameMode mode, BlockPos pos, int sequence, String reason, Operation<Void> original
    ) {
        ServerLevel level = this.player.level();
        BlockState state = level.getBlockState(pos);
        if (!BuildingMining.holds(level, pos, state)) {
            original.call(mode, pos, sequence, reason);
            return;
        }
        if (!Match.INSTANCE.frozen(level)) BuildingMining.hit(level, this.player, pos, state);
        BuildingMining.syncMiningView(this.player, pos, level.getBlockState(pos));
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void wallwar$handleBuildingBreakAction(
        BlockPos pos,
        ServerboundPlayerActionPacket.Action action,
        Direction direction,
        int worldHeight,
        int sequence,
        CallbackInfo ci
    ) {
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK ||
            (action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK && pos.equals(this.destroyPos))) {
            stopBuildingMining();
        }
        boolean usingItem = action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK && this.player.isUsingItem();
        if (!usingItem && action != ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) return;
        if (!this.player.isWithinBlockInteractionRange(pos, 1.0)) return;
        ServerLevel level = this.player.level();
        BlockState state = level.getBlockState(pos);
        if (usingItem) {
            if (!BuildingMining.holds(level, pos, state)) return;
            BuildingMining.syncMiningView(this.player, pos, state);
            ci.cancel();
            return;
        }
        // A late STOP for a destroyed building must not break the block it uncovered.
        if (!pos.equals(wallwar$lastBuildingPos) && !BuildingMining.holds(level, pos, state)) return;
        if (pos.equals(this.destroyPos)) stopBuildingMining();
        BuildingMining.syncMiningView(this.player, pos, state);
        ci.cancel();
    }

    @Inject(method = "handleBlockBreakAction", at = @At("RETURN"))
    private void wallwar$refreshBreakLock(
        BlockPos pos,
        ServerboundPlayerActionPacket.Action action,
        Direction direction,
        int worldHeight,
        int sequence,
        CallbackInfo ci
    ) {
        wallwar$syncBreakLock();
        if (action != ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK ||
            !this.isDestroyingBlock || !pos.equals(this.destroyPos)) return;
        if (!wallwar$breakLocked) {
            if (pos.equals(wallwar$lastBuildingPos)) wallwar$lastBuildingPos = null;
            return;
        }
        ServerLevel level = this.player.level();
        BlockState state = level.getBlockState(pos);
        wallwar$lastBuildingPos = pos.immutable();
        wallwar$buildingProgress = 0.0;
        wallwar$minedCore = BuildingMining.resolve(level, pos, state);
        wallwar$lastMiningSwing = this.gameTicks;
        this.hasDelayedDestroy = false;
        BuildingMining.syncMiningView(this.player, pos, state);
        wallwar$updateCracks(level, pos, 0);
    }

    @Inject(method = "incrementDestroyProgress", at = @At("HEAD"), cancellable = true)
    private void wallwar$advanceBuildingMining(BlockState state, BlockPos pos, int startTick, CallbackInfoReturnable<Float> cir) {
        ServerLevel level = this.player.level();
        boolean held = BuildingMining.holds(level, pos, state);
        if (this.hasDelayedDestroy) {
            if (held) {
                this.hasDelayedDestroy = false;
                level.destroyBlockProgress(this.player.getId(), pos, -1);
                this.lastSentState = -1;
                cir.setReturnValue(0f);
            }
            return;
        }
        if (!held && !wallwar$breakLocked) return;
        cir.setReturnValue(0f);
        if (!held || !wallwar$breakLocked || wallwar$minedCore != BuildingMining.resolve(level, pos, state) ||
            !this.isDestroyingBlock || !pos.equals(this.destroyPos) ||
            this.gameTicks - wallwar$lastMiningSwing > MINING_SWING_TIMEOUT ||
            Match.INSTANCE.frozen(level) || TutorialManager.INSTANCE.isSlotFrozen(level, pos) ||
            this.player.isUsingItem() || this.player.isSpectator() || !this.player.isAlive() ||
            this.player.getAbilities().instabuild ||
            !this.player.isWithinBlockInteractionRange(pos, 1.0)) {
            this.isDestroyingBlock = false;
            wallwar$updateCracks(level, pos, -1);
            return;
        }

        float step = state.getDestroyProgress(this.player, level, pos);
        if (step <= 0f) {
            wallwar$buildingProgress = 0.0;
            wallwar$updateCracks(level, pos, -1);
            return;
        }
        wallwar$buildingProgress += step;
        if (wallwar$buildingProgress < 1.0 - 1.0e-6) {
            wallwar$updateCracks(level, pos, (int) (wallwar$buildingProgress * 10));
            return;
        }

        wallwar$buildingProgress = 0.0;
        BuildingMining.hit(level, this.player, pos, state);
        if (wallwar$minedCore != BuildingMining.resolve(level, pos, level.getBlockState(pos))) {
            this.isDestroyingBlock = false;
        }
        wallwar$updateCracks(level, pos, -1);
    }

    @Unique
    private void wallwar$updateCracks(ServerLevel level, BlockPos pos, int stage) {
        if (stage != this.lastSentState) {
            this.lastSentState = stage;
            level.destroyBlockProgress(this.player.getId(), pos, stage);
        }
        if (stage == wallwar$crackStage) return;
        wallwar$crackStage = stage;
        // The local client reserves the player's own ID for its predicted cracks.
        this.player.connection.send(new ClientboundBlockDestructionPacket(-this.player.getId(), pos, stage));
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void wallwar$syncMiningTick(CallbackInfo ci) {
        wallwar$syncBreakLock();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void wallwar$releaseOnLevelChange(ServerLevel level, CallbackInfo ci) {
        wallwar$lastBuildingPos = null;
        if (this.level != level) stopBuildingMining();
    }

    @Override
    public boolean miningLocked() {
        return this.wallwar$breakLocked;
    }

    @Override
    public void noteMiningSwing() {
        if (miningLocked()) wallwar$lastMiningSwing = this.gameTicks;
    }

    @Inject(method = {"useItem", "useItemOn"}, at = @At("HEAD"), cancellable = true)
    private void wallwar$denyUseWhileMining(CallbackInfoReturnable<InteractionResult> cir) {
        if (miningLocked()) cir.setReturnValue(InteractionResult.FAIL);
    }

    @Override
    public void stopBuildingMining() {
        if (!this.wallwar$breakLocked) return;
        this.isDestroyingBlock = false;
        wallwar$syncBreakLock();
    }

    @Unique
    private void wallwar$syncBreakLock() {
        ServerLevel level = this.level;
        boolean locked = this.isDestroyingBlock && BuildingMining.holds(level, this.destroyPos, level.getBlockState(this.destroyPos));
        if (locked == wallwar$breakLocked) return;
        wallwar$breakLocked = locked;
        if (locked) BuildingMining.lockBreakSpeed(this.player);
        else {
            wallwar$updateCracks(level, this.destroyPos, -1);
            wallwar$buildingProgress = 0.0;
            wallwar$minedCore = null;
            BuildingMining.unlockBreakSpeed(this.player);
        }
    }
}
