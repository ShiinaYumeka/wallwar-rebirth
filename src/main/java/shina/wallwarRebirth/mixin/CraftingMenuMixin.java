package shina.wallwarRebirth.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shina.wallwarRebirth.match.MatchHooks;

@SuppressWarnings("unused") // Registered in wallwar-rebirth.mixins.json and applied at runtime.
@Mixin(CraftingMenu.class)
public class CraftingMenuMixin {
    @WrapOperation(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack wallwar$filterCraftingResult(CraftingRecipe recipe, RecipeInput input, HolderLookup.Provider registries,
                                                         Operation<ItemStack> assemble, @Local(argsOnly = true) ServerLevel level) {
        ItemStack result = assemble.call(recipe, input, registries);
        return MatchHooks.blocksCraftingTable(level, result) ? ItemStack.EMPTY : result;
    }
}
