package gtnhqol.neikit.fabric;

import gtnhqol.neikit.NeiKit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleVariantStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;

/** Reads machines through Fabric's transfer API. One storage can show on several sides, so sides are never summed. */
final class FabricStorage implements NeiKit.Storage {
    private static final long DROPLETS_PER_MB = FluidConstants.BUCKET / 1000;

    @Override
    public List<ItemStack> insertableItems(BlockEntity block) {
        Map<ItemVariant, Long> most = new HashMap<>();
        boolean found = false;
        for (Direction side : Direction.values()) {
            Storage<ItemVariant> storage = ItemStorage.SIDED.find(block.getLevel(), block.getBlockPos(),
                    block.getBlockState(), block, side);
            if (storage == null) continue;
            found = true;
            if (!storage.supportsInsertion()) continue;
            Map<ItemVariant, Long> here = new HashMap<>();
            for (StorageView<ItemVariant> view : storage) {
                if (!view.isResourceBlank()) here.merge(view.getResource(), view.getAmount(), Long::sum);
            }
            here.forEach((variant, amount) -> most.merge(variant, amount, Math::max));
        }
        if (!found) return null;
        List<ItemStack> items = new ArrayList<>();
        most.forEach((variant, amount) -> {
            ItemStack stack = variant.toStack();
            stack.setCount((int) Math.min(amount, Integer.MAX_VALUE));
            items.add(stack);
        });
        return items;
    }

    @Override
    public Map<Fluid, Long> fluids(BlockEntity block) {
        Map<Fluid, Long> most = new HashMap<>();
        boolean found = false;
        for (Direction side : Direction.values()) {
            Storage<FluidVariant> storage = FluidStorage.SIDED.find(block.getLevel(), block.getBlockPos(),
                    block.getBlockState(), block, side);
            if (storage == null) continue;
            found = true;
            if (!storage.supportsInsertion()) continue;
            Map<Fluid, Long> here = new HashMap<>();
            for (StorageView<FluidVariant> view : storage) {
                if (!view.isResourceBlank() && view.getAmount() > 0) {
                    here.merge(view.getResource().getFluid(), view.getAmount(), Long::sum);
                }
            }
            here.forEach((fluid, amount) -> most.merge(fluid, amount / DROPLETS_PER_MB, Math::max));
        }
        return found ? most : null;
    }

    static boolean drainsInParts(ItemStack stack) {
        // A slot of its own to hold the item, so that the container can change into the emptier one.
        SingleVariantStorage<ItemVariant> slot = new SingleVariantStorage<>() {
            @Override
            protected ItemVariant getBlankVariant() {
                return ItemVariant.blank();
            }

            @Override
            protected long getCapacity(ItemVariant variant) {
                return 1;
            }
        };
        slot.variant = ItemVariant.of(stack);
        slot.amount = 1;
        Storage<FluidVariant> storage = FluidStorage.ITEM.find(stack.copyWithCount(1), ContainerItemContext.ofSingleSlot(slot));
        if (storage == null) return false;
        for (StorageView<FluidVariant> view : storage) {
            if (view.isResourceBlank()) continue;
            try (Transaction transaction = Transaction.openOuter()) {
                // Never committed: the container stays as it is.
                return storage.extract(view.getResource(), DROPLETS_PER_MB, transaction) == DROPLETS_PER_MB;
            }
        }
        return false;
    }

    static NeiKit.Contents contentsOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Storage<FluidVariant> storage = FluidStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
        if (storage == null) return null;
        for (StorageView<FluidVariant> view : storage) {
            if (!view.isResourceBlank() && view.getAmount() > 0) {
                return new NeiKit.Contents(view.getResource().getFluid(), view.getAmount() / DROPLETS_PER_MB);
            }
        }
        return null;
    }
}
