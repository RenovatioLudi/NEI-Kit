package gtnhqol.neikit;

import gtnhqol.neikit.core.ProbeSchedule;
import gtnhqol.neikit.preparation.Preparation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;

/** Reads machines for the markers, at most once per player every few ticks, only near the player. */
public final class ProbeServer {

    private static final int MAX_DISTANCE = 64;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private ProbeServer() {
    }

    public static void forget(UUID player) {
        LAST.remove(player);
    }

    public static void clear() {
        LAST.clear();
    }

    static void request(ServerPlayer player, Packets.ProbeRequest request) {
        //#if >=26.1.2
        Level level = player.level();
        String dimension = level.dimension().identifier().toString();
        //#else
        Level level = player.level();
        String dimension = level.dimension().location().toString();
        //#endif
        if (!dimension.equals(request.dimension())) return;
        long tick = level.getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && tick >= last && tick - last < ProbeSchedule.INTERVAL - 2) return;
        LAST.put(player.getUUID(), tick);
        for (BlockPos pos : request.positions()) {
            NeiKit.toPlayer.accept(player, read(level, player, request, pos));
        }
    }

    private static Packets.ProbeReply read(Level level, ServerPlayer player, Packets.ProbeRequest request, BlockPos pos) {
        Packets.ProbeReply none = new Packets.ProbeReply(request.sequence(), request.dimension(), pos, false, List.of(), List.of());
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)
                || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_DISTANCE * MAX_DISTANCE) {
            return none;
        }
        BlockEntity block = level.getBlockEntity(pos);
        if (block == null || block.isRemoved()) return none;
        try {
            List<ItemStack> items = new ArrayList<>();
            List<Packets.FluidAmount> fluids = new ArrayList<>();
            boolean readable = false;
            if (block instanceof AbstractFurnaceBlockEntity furnace) {
                if (!furnace.getItem(0).isEmpty()) items.add(furnace.getItem(0).copy());
                return new Packets.ProbeReply(request.sequence(), request.dimension(), pos, true,
                        Preparation.fitting(items, player), fluids);
            }
            boolean near = player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
            if (block instanceof WorldlyContainer container) {
                // As in the original, a machine the player couldn't open from here is not read.
                if (!container.stillValid(player)) return none;
                readable = true;
                boolean[] added = new boolean[container.getContainerSize()];
                for (Direction side : Direction.values()) {
                    for (int slot : container.getSlotsForFace(side)) {
                        if (slot < 0 || slot >= added.length || added[slot] || items.size() >= Packets.MAX_STACKS) continue;
                        ItemStack stack = container.getItem(slot);
                        if (!stack.isEmpty() && container.canPlaceItemThroughFace(slot, stack, side)) {
                            items.add(stack.copy());
                            added[slot] = true;
                        }
                    }
                }
            } else if (!(block instanceof net.minecraft.world.Container)
                    // A modded machine can't say who may open it, so it is read only from as near as a container opens.
                    && near) {
                List<ItemStack> handled = NeiKit.storage.insertableItems(block);
                if (handled != null) {
                    readable = true;
                    handled.stream().limit(Packets.MAX_STACKS).forEach(items::add);
                }
            }
            if (block instanceof WorldlyContainer || near) {
                Map<Fluid, Long> tanks = NeiKit.storage.fluids(block);
                if (tanks != null) {
                    readable = true;
                    tanks.entrySet().stream().limit(Packets.MAX_STACKS).forEach(tank -> fluids.add(
                            new Packets.FluidAmount(BuiltInRegistries.FLUID.getKey(tank.getKey()).toString(), tank.getValue())));
                }
            }
            return readable ? new Packets.ProbeReply(request.sequence(), request.dimension(), pos, true,
                    Preparation.fitting(items, player), fluids) : none;
        } catch (RuntimeException | LinkageError e) {
            // Another mod's container misbehaving must not take the server down.
            NeiKit.LOGGER.debug("Could not read the machine at {}", pos, e);
            return none;
        }
    }
}
