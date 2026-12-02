package shina.wallwarRebirth.mixin;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shina.wallwarRebirth.item.CommandItem;
import shina.wallwarRebirth.item.ReturnLobbyItem;
import shina.wallwarRebirth.match.BoundItems;
import shina.wallwarRebirth.match.Match;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(ServerGamePacketListenerImpl.class)
public class ServerGamePacketListenerMixin {
    @Shadow
    public ServerPlayer player;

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
        if (packet.getAction() != ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) return;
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
}
