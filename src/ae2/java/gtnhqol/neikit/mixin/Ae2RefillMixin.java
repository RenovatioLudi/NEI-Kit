package gtnhqol.neikit.mixin;

import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.util.prioritylist.IPartitionList;
import gtnhqol.neikit.ae2.Ae2Crafting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//#if 1.20.1
import appeng.api.config.Actionable;
import net.minecraft.world.inventory.CraftingContainer;
//#else
import java.util.List;
import net.minecraft.world.item.crafting.CraftingInput;
//#endif

/** A crafting terminal restocks its grid from the Preparation Area before the network. */
@Pseudo
//#if 1.20.1
@Mixin(targets = "appeng.util.Platform", remap = false)
//#else
@Mixin(targets = "appeng.menu.slot.CraftingTermSlot", remap = false)
//#endif
abstract class Ae2RefillMixin {

    //#if 1.20.1
    @Inject(method = "extractItemsByRecipe", at = @At("HEAD"), cancellable = true, expect = 1)
    private static void neikit$useStaged(IEnergySource energy, IActionSource source, MEStorage storage, Level level,
            Recipe<CraftingContainer> recipe, ItemStack output, CraftingContainer grid, ItemStack template, int slot,
            KeyCounter items, Actionable mode, IPartitionList filter, CallbackInfoReturnable<ItemStack> ci) {
        if (mode != Actionable.MODULATE) return;
        ItemStack staged = Ae2Crafting.refill(source, level, recipe, output, grid, template, slot);
        if (!staged.isEmpty()) ci.setReturnValue(staged);
    }
    //#else
    @Inject(method = "extractItemsByRecipe", at = @At("HEAD"), cancellable = true, expect = 1)
    private static void neikit$useStaged(IEnergySource energy, IActionSource source, MEStorage storage, Level level,
            Recipe<CraftingInput> recipe, ItemStack output, int width, int height, List<ItemStack> grid,
            ItemStack template, int slot, KeyCounter items, IPartitionList filter,
            CallbackInfoReturnable<ItemStack> ci) {
        ItemStack staged = Ae2Crafting.refill(source, level, recipe, output, grid, template, slot);
        if (!staged.isEmpty()) ci.setReturnValue(staged);
    }
    //#endif
}
