package gtnhqol.neikit.mixin;

import gtnhqol.neikit.ae2.Ae2Crafting;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Putting a recipe into a terminal's grid uses the Preparation Area before the network. */
@Pseudo
//#if 1.20.1
@Mixin(targets = "appeng.core.sync.packets.FillCraftingGridFromRecipePacket", remap = false)
//#else
@Mixin(targets = "appeng.core.network.serverbound.FillCraftingGridFromRecipePacket", remap = false)
//#endif
abstract class Ae2FillMixin {

    // Not WrapMethod: NeoForge 21.1.0 to 21.1.21 ship a MixinExtras that does not know it. A packet that throws
    // leaves only a weak reference behind, which the next one overwrites before anything reads it.
    //#if 1.20.1
    @Inject(method = "serverPacketData", at = @At("HEAD"), expect = 1)
    //#else
    @Inject(method = "handleOnServer", at = @At("HEAD"), expect = 1)
    //#endif
    private void neikit$startFilling(ServerPlayer player, CallbackInfo ci) {
        Ae2Crafting.filling(player);
    }

    //#if 1.20.1
    @Inject(method = "serverPacketData", at = @At("RETURN"), expect = 1)
    //#else
    @Inject(method = "handleOnServer", at = @At("RETURN"), expect = 1)
    //#endif
    private void neikit$stopFilling(ServerPlayer player, CallbackInfo ci) {
        Ae2Crafting.filling(null);
    }

    // Asked for each empty slot, after the grid's own items and before the network's.
    @Inject(method = "takeIngredientFromDisplacedItems", at = @At("RETURN"), cancellable = true, expect = 1)
    private static void neikit$useStaged(List<?> displaced, Ingredient ingredient,
            CallbackInfoReturnable<ItemStack> ci) {
        if (!ci.getReturnValue().isEmpty()) return;
        ItemStack staged = Ae2Crafting.fill(ingredient);
        if (!staged.isEmpty()) ci.setReturnValue(staged);
    }
}
