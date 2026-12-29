package shina.wallwarRebirth.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shina.wallwarRebirth.match.BoundItems;
import shina.wallwarRebirth.match.MatchMenu;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(ServerPlayer.class)
public class ServerPlayerDropMixin {
    @Inject(method = "drop(Z)V", at = @At("HEAD"), cancellable = true)
    private void wallwar$blockHotbarDrop(boolean entireStack, CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        Inventory inventory = player.getInventory();
        if (!MatchMenu.isBound(inventory.getSelectedItem())) return;
        ci.cancel();
        wallwar$resyncSelected(player, inventory);
    }

    @Inject(
        method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void wallwar$blockStackDrop(
        ItemStack stack,
        boolean throwRandomly,
        boolean retainOwnership,
        CallbackInfoReturnable<ItemEntity> cir
    ) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!MatchMenu.isBound(stack)) return;
        BoundItems.returnDropped(player, stack);
        cir.setReturnValue(null);
        player.inventoryMenu.broadcastFullState();
    }

    @Unique
    private static void wallwar$resyncSelected(ServerPlayer player, Inventory inventory) {
        var menu = player.containerMenu;
        var slot = menu.findSlot(inventory, inventory.getSelectedSlot());
        if (slot.isPresent()) {
            menu.setRemoteSlot(slot.getAsInt(), ItemStack.EMPTY);
            menu.broadcastChanges();
            return;
        }
        player.inventoryMenu.broadcastFullState();
    }
}
