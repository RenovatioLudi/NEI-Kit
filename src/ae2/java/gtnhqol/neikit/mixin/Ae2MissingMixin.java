package gtnhqol.neikit.mixin;

import appeng.menu.me.items.CraftingTermMenu;
import gtnhqol.neikit.ae2.Ae2Crafting;
import java.util.Map;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The terminal's missing marks count staged items. */
@Pseudo
@Mixin(targets = "appeng.menu.me.items.CraftingTermMenu", remap = false)
abstract class Ae2MissingMixin {

    @Inject(method = "findMissingIngredients", at = @At("RETURN"), expect = 1)
    private void neikit$countStaged(Map<Integer, Ingredient> ingredients,
            CallbackInfoReturnable<CraftingTermMenu.MissingIngredientSlots> ci) {
        CraftingTermMenu.MissingIngredientSlots slots = ci.getReturnValue();
        Ae2Crafting.countStaged(ingredients, slots.missingSlots(), slots.craftableSlots());
    }
}
