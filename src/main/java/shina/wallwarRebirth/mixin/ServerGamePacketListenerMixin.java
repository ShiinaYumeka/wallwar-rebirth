package shina.wallwarRebirth.mixin;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shina.wallwarRebirth.building.SuperWeaponAim;
import shina.wallwarRebirth.building.BuildingMining;
import shina.wallwarRebirth.item.CommandItem;
import shina.wallwarRebirth.item.ReturnLobbyItem;
import shina.wallwarRebirth.match.BoundItems;
import shina.wallwarRebirth.match.Match;
import shina.wallwarRebirth.server.MiningLockAccess;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(ServerGamePacketListenerImpl.class)
public class ServerGamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleAnimate", at = @At("RETURN"))
    private void wallwar$noteMiningSwing(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (packet.getHand() == InteractionHand.MAIN_HAND) wallwar$mining().noteMiningSwing();
    }

    @Inject(method = "handleUseItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;ackBlockChangesUpTo(I)V",
        shift = At.Shift.AFTER), cancellable = true)
    private void wallwar$denyItemUseWhileMining(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (SuperWeaponAim.INSTANCE.reconActive(player)) {
            if (packet.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) SuperWeaponAim.reconUse(player);
            ci.cancel();
            return;
        }
        if (!wallwar$mining().miningLocked()) return;
        BuildingMining.syncRejectedUse(player);
        ci.cancel();
    }

    @Inject(method = "handleUseItemOn", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;ackBlockChangesUpTo(I)V",
        shift = At.Shift.AFTER), cancellable = true)
    private void wallwar$denyBlockUseWhileMining(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (SuperWeaponAim.INSTANCE.reconActive(player)) {
            if (packet.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) SuperWeaponAim.reconUse(player);
            ci.cancel();
            return;
        }
        if (!wallwar$mining().miningLocked()) return;
        var hit = packet.getHitResult();
        var level = player.level();
        BlockPos pos = hit.getBlockPos();
        if (player.isWithinBlockInteractionRange(pos, 1.0) && level.isLoaded(pos)) {
            BuildingMining.syncMiningView(player, pos, level.getBlockState(pos));
            BlockPos adjacent = pos.relative(hit.getDirection());
            if (level.isLoaded(adjacent)) BuildingMining.syncMiningView(player, adjacent, level.getBlockState(adjacent));
        }
        BuildingMining.syncRejectedUse(player);
        ci.cancel();
    }

    @Inject(method = "handleSetCarriedItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
        shift = At.Shift.AFTER))
    private void wallwar$endMiningOnToolChange(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (Inventory.isHotbarSlot(packet.getSlot()) && packet.getSlot() != player.getInventory().getSelectedSlot()) {
            wallwar$mining().stopBuildingMining();
        }
    }

    @Inject(
        method = "handlePlayerAction",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER
        ),
        cancellable = true
    )
    private void wallwar$swapOffhand(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ITEM ||
            packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS) {
            wallwar$mining().stopBuildingMining();
        }
        if (packet.getAction() != ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) return;
        wallwar$mining().stopBuildingMining();
        ItemStack selected = player.getInventory().getSelectedItem();
        if (CommandItem.isCommand(selected)) {
            CommandItem.toggle(selected);
            ci.cancel();
            return;
        }
        if (BoundItems.isBound(selected) || BoundItems.isBound(player.getOffhandItem())) {
            ci.cancel();
        }
    }

    @Inject(
        method = "handleContainerClick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isSpectator()Z"),
        cancellable = true
    )
    private void wallwar$spectatorReturnToLobby(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (!player.isSpectator() || player.containerMenu != player.inventoryMenu || !Match.canReturnToLobby(player)) return;
        ClickType click = packet.clickType();
        if (click != ClickType.PICKUP && click != ClickType.QUICK_MOVE) return;
        int slot = packet.slotNum();
        if (slot < 0 || slot >= player.inventoryMenu.slots.size()) return;
        if (!ReturnLobbyItem.Companion.isReturn(player.inventoryMenu.getSlot(slot).getItem())) return;
        ci.cancel();
        ReturnLobbyItem.Companion.activate(player);
    }

    @Unique
    private MiningLockAccess wallwar$mining() {
        return (MiningLockAccess) player.gameMode;
    }
}
