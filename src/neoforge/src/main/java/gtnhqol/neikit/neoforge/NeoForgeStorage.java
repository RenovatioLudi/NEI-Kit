package gtnhqol.neikit.neoforge;

import gtnhqol.neikit.NeiKit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
//#if >=26.1.2
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.fluid.FluidUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
//#else
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
//#endif

/**
 * Reads machines through NeoForge's capabilities: item slots that would take what they hold, and tanks that would take
 * their fluid. One handler can show on several sides, so sides are never summed.
 */
final class NeoForgeStorage implements NeiKit.Storage {

    /** Items are matched with their components, so the same stack on two sides is one entry. */
    private record Key(ItemStack stack) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && ItemStack.isSameItemSameComponents(stack, key.stack);
        }

        @Override
        public int hashCode() {
            return ItemStack.hashItemAndComponents(stack);
        }
    }

    @Override
    public List<ItemStack> insertableItems(BlockEntity block) {
        Map<Key, Long> most = new HashMap<>();
        boolean found = false;
        for (Direction side : Direction.values()) {
            Map<Key, Long> here = new HashMap<>();
            //#if >=26.1.2
            ResourceHandler<ItemResource> handler = block.getLevel().getCapability(Capabilities.Item.BLOCK,
                    block.getBlockPos(), block.getBlockState(), block, side);
            if (handler == null) continue;
            found = true;
            for (int slot = 0; slot < handler.size(); slot++) {
                ItemResource resource = handler.getResource(slot);
                if (!resource.isEmpty() && handler.isValid(slot, resource)) {
                    here.merge(new Key(resource.toStack()), handler.getAmountAsLong(slot), Long::sum);
                }
            }
            //#else
            IItemHandler handler = block.getLevel().getCapability(Capabilities.ItemHandler.BLOCK,
                    block.getBlockPos(), block.getBlockState(), block, side);
            if (handler == null) continue;
            found = true;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (!stack.isEmpty() && handler.isItemValid(slot, stack)) {
                    here.merge(new Key(stack.copyWithCount(1)), (long) stack.getCount(), Long::sum);
                }
            }
            //#endif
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
            Map<Fluid, Long> here = new HashMap<>();
            //#if >=26.1.2
            ResourceHandler<FluidResource> handler = block.getLevel().getCapability(Capabilities.Fluid.BLOCK,
                    block.getBlockPos(), block.getBlockState(), block, side);
            if (handler == null) continue;
            found = true;
            for (int tank = 0; tank < handler.size(); tank++) {
                FluidResource resource = handler.getResource(tank);
                long amount = handler.getAmountAsLong(tank);
                if (!resource.isEmpty() && amount > 0 && handler.isValid(tank, resource)) {
                    here.merge(resource.getFluid(), amount, Long::sum);
                }
            }
            //#else
            IFluidHandler handler = block.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    block.getBlockPos(), block.getBlockState(), block, side);
            if (handler == null) continue;
            found = true;
            for (int tank = 0; tank < handler.getTanks(); tank++) {
                FluidStack stack = handler.getFluidInTank(tank);
                if (!stack.isEmpty() && handler.isFluidValid(tank, stack)) {
                    here.merge(stack.getFluid(), (long) stack.getAmount(), Long::sum);
                }
            }
            //#endif
            here.forEach((fluid, amount) -> most.merge(fluid, amount, Math::max));
        }
        return found ? most : null;
    }

    static boolean drainsInParts(ItemStack stack) {
        //#if >=26.1.2
        NeiKit.Contents contents = contentsOf(stack);
        ResourceHandler<FluidResource> handler = contents == null ? null
                : ItemAccess.forStack(stack.copyWithCount(1)).getCapability(Capabilities.Fluid.ITEM);
        if (handler == null) return false;
        try (Transaction transaction = Transaction.openRoot()) {
            // Never committed: the container stays as it is.
            return handler.extract(FluidResource.of(contents.fluid()), 1, transaction) == 1;
        }
        //#else
        return FluidUtil.getFluidHandler(stack.copyWithCount(1))
                .map(handler -> handler.drain(1, IFluidHandler.FluidAction.SIMULATE).getAmount() == 1).orElse(false);
        //#endif
    }

    static NeiKit.Contents contentsOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        //#if >=26.1.2
        FluidStack fluid = FluidUtil.getFirstStackContained(stack);
        //#else
        FluidStack fluid = FluidUtil.getFluidContained(stack).orElse(FluidStack.EMPTY);
        //#endif
        return fluid.isEmpty() ? null : new NeiKit.Contents(fluid.getFluid(), fluid.getAmount());
    }
}
