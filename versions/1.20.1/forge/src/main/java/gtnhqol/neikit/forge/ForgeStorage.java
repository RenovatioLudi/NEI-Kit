package gtnhqol.neikit.forge;

import gtnhqol.neikit.NeiKit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;

/**
 * Reads machines through Forge's capabilities: item slots that would take what they hold, and tanks that would take
 * their fluid. One handler can show on several sides, so sides are never summed.
 */
final class ForgeStorage implements NeiKit.Storage {

    /** Items are matched with their tags, so the same stack on two sides is one entry. */
    private record Key(ItemStack stack) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && ItemStack.isSameItemSameTags(stack, key.stack);
        }

        @Override
        public int hashCode() {
            return 31 * stack.getItem().hashCode() + (stack.getTag() == null ? 0 : stack.getTag().hashCode());
        }
    }

    @Override
    public List<ItemStack> insertableItems(BlockEntity block) {
        Map<Key, Long> most = new HashMap<>();
        boolean found = false;
        for (Direction side : Direction.values()) {
            IItemHandler handler = block.getCapability(ForgeCapabilities.ITEM_HANDLER, side).resolve().orElse(null);
            if (handler == null) continue;
            found = true;
            Map<Key, Long> here = new HashMap<>();
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (!stack.isEmpty() && handler.isItemValid(slot, stack)) {
                    here.merge(new Key(stack.copyWithCount(1)), (long) stack.getCount(), Long::sum);
                }
            }
            here.forEach((key, amount) -> most.merge(key, amount, Math::max));
        }
        if (!found) return null;
        List<ItemStack> items = new ArrayList<>();
        most.forEach((key, amount) ->
                items.add(key.stack().copyWithCount((int) Math.min(amount, Integer.MAX_VALUE))));
        return items;
    }

    @Override
    public Map<Fluid, Long> fluids(BlockEntity block) {
        Map<Fluid, Long> most = new HashMap<>();
        boolean found = false;
        for (Direction side : Direction.values()) {
            IFluidHandler handler = block.getCapability(ForgeCapabilities.FLUID_HANDLER, side).resolve().orElse(null);
            if (handler == null) continue;
            found = true;
            Map<Fluid, Long> here = new HashMap<>();
            for (int tank = 0; tank < handler.getTanks(); tank++) {
                FluidStack stack = handler.getFluidInTank(tank);
                if (!stack.isEmpty() && handler.isFluidValid(tank, stack)) {
                    here.merge(stack.getFluid(), (long) stack.getAmount(), Long::sum);
                }
            }
            here.forEach((fluid, amount) -> most.merge(fluid, amount, Math::max));
        }
        return found ? most : null;
    }

    static boolean drainsInParts(ItemStack stack) {
        return FluidUtil.getFluidHandler(stack.copyWithCount(1))
                .map(handler -> handler.drain(1, IFluidHandler.FluidAction.SIMULATE).getAmount() == 1).orElse(false);
    }

    static NeiKit.Contents contentsOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        FluidStack fluid = FluidUtil.getFluidContained(stack).orElse(FluidStack.EMPTY);
        return fluid.isEmpty() ? null : new NeiKit.Contents(fluid.getFluid(), fluid.getAmount());
    }
}
