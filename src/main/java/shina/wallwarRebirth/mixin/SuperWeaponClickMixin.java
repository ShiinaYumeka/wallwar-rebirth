package shina.wallwarRebirth.mixin;

import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shina.wallwarRebirth.building.SuperWeaponAim;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(ServerGamePacketListenerImpl.class)
public class SuperWeaponClickMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void wallwar$keepAimFlightHeight(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (packet.hasPosition()) SuperWeaponAim.keepFlightHeight(player);
    }

    @Inject(
        method = "handleAnimate",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER
        ),
        cancellable = true
    )
    private void wallwar$leftClickAim(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (packet.getHand() != InteractionHand.MAIN_HAND) return;
        if (SuperWeaponAim.handleClick(player)) ci.cancel();
    }

    @Inject(
        method = {"handleUseItem", "handleUseItemOn"},
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER
        )
    )
    private void wallwar$ignoreUseSwing(CallbackInfo ci) {
        SuperWeaponAim.reconUse(player);
    }

    @Inject(method = "handleClientTickEnd", at = @At("RETURN"))
    private void wallwar$resetUseSwing(CallbackInfo ci) {
        SuperWeaponAim.endClientTick(player);
    }

    @Inject(method = "handlePlayerInput", at = @At("RETURN"))
    private void wallwar$cancelReconOnShift(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        SuperWeaponAim.reconInput(player, packet.input().shift());
    }
}
