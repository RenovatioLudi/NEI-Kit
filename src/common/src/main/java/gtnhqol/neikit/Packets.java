package gtnhqol.neikit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
//#if >=1.21.1
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
//#else
import net.minecraft.network.FriendlyByteBuf;
//#endif
//#if >=26.1.2
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif

/**
 * Every packet of the mod. A server without the mod never gets one, and a client without it is never sent one, so the
 * mod stays optional on both sides.
 */
public final class Packets {

    public static final int MAX_STACKS = 256;

    private Packets() {
    }

    //#if >=1.21.1
    public interface Payload extends CustomPacketPayload {
        Kind<?> kind();

        void write(RegistryFriendlyByteBuf buf);

        @Override
        default Type<? extends CustomPacketPayload> type() {
            return kind().type;
        }
    }
    //#else
    public interface Payload {
        Kind<?> kind();

        void write(FriendlyByteBuf buf);
    }
    //#endif

    /** One packet type: its channel, how to read it and what handles it. */
    public static final class Kind<T extends Payload> {
        public final boolean toServer;
        /** The player is the sender for packets to the server and null on the client. */
        public final BiConsumer<T, ServerPlayer> handler;
        //#if >=26.1.2
        public final Identifier id;
        //#else
        public final ResourceLocation id;
        //#endif
        //#if >=1.21.1
        public final CustomPacketPayload.Type<T> type;
        public final StreamCodec<RegistryFriendlyByteBuf, T> codec;

        public Kind(String name, boolean toServer, Function<RegistryFriendlyByteBuf, T> reader,
                BiConsumer<T, ServerPlayer> handler) {
            this.id = NeiKit.id(name);
            this.toServer = toServer;
            this.handler = handler;
            this.type = new CustomPacketPayload.Type<>(id);
            this.codec = StreamCodec.of((buf, payload) -> payload.write(buf), reader::apply);
        }
        //#else
        public final Function<FriendlyByteBuf, T> reader;

        public Kind(String name, boolean toServer, Function<FriendlyByteBuf, T> reader,
                BiConsumer<T, ServerPlayer> handler) {
            this.id = NeiKit.id(name);
            this.toServer = toServer;
            this.handler = handler;
            this.reader = reader;
        }
        //#endif
    }

    /** Set by the client; packets from the server go here. */
    public static Consumer<ProbeReply> onProbeReply = reply -> {};

    public static final Kind<ProbeRequest> PROBE_REQUEST =
            new Kind<>("probe_request", true, ProbeRequest::read, (request, player) -> ProbeServer.request(player, request));
    public static final Kind<ProbeReply> PROBE_REPLY =
            new Kind<>("probe_reply", false, ProbeReply::read, (reply, player) -> onProbeReply.accept(reply));

    public static List<Kind<?>> all() {
        List<Kind<?>> kinds = new ArrayList<>(List.of(PROBE_REQUEST, PROBE_REPLY));
        kinds.addAll(gtnhqol.neikit.preparation.PrepPackets.all());
        return kinds;
    }

    /** The client asks what is inside up to 12 machines. */
    public record ProbeRequest(int sequence, String dimension, List<BlockPos> positions) implements Payload {
        @Override
        public Kind<?> kind() {
            return PROBE_REQUEST;
        }

        @Override
        //#if >=1.21.1
        public void write(RegistryFriendlyByteBuf buf) {
        //#else
        public void write(FriendlyByteBuf buf) {
        //#endif
            buf.writeVarInt(sequence);
            buf.writeUtf(dimension);
            buf.writeVarInt(positions.size());
            for (BlockPos pos : positions) buf.writeBlockPos(pos);
        }

        //#if >=1.21.1
        static ProbeRequest read(RegistryFriendlyByteBuf buf) {
        //#else
        static ProbeRequest read(FriendlyByteBuf buf) {
        //#endif
            int sequence = buf.readVarInt();
            String dimension = buf.readUtf(256);
            int count = checked(buf.readVarInt(), gtnhqol.neikit.core.ProbeSchedule.BATCH);
            List<BlockPos> positions = new ArrayList<>(count);
            for (int i = 0; i < count; i++) positions.add(buf.readBlockPos());
            return new ProbeRequest(sequence, dimension, positions);
        }
    }

    public record FluidAmount(String fluid, long amount) {}

    /** What one machine takes as input right now. {@code present} is false when there is nothing to read there. */
    public record ProbeReply(int sequence, String dimension, BlockPos pos, boolean present, List<ItemStack> items,
            List<FluidAmount> fluids) implements Payload {
        @Override
        public Kind<?> kind() {
            return PROBE_REPLY;
        }

        @Override
        //#if >=1.21.1
        public void write(RegistryFriendlyByteBuf buf) {
        //#else
        public void write(FriendlyByteBuf buf) {
        //#endif
            buf.writeVarInt(sequence);
            buf.writeUtf(dimension);
            buf.writeBlockPos(pos);
            buf.writeBoolean(present);
            buf.writeVarInt(items.size());
            for (ItemStack stack : items) {
                // The count goes separately: 1.20.1 writes it as one byte.
                buf.writeVarInt(stack.getCount());
                //#if >=1.21.1
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack.copyWithCount(1));
                //#else
                buf.writeItem(stack.copyWithCount(1));
                //#endif
            }
            buf.writeVarInt(fluids.size());
            for (FluidAmount fluid : fluids) {
                buf.writeUtf(fluid.fluid());
                buf.writeVarLong(fluid.amount());
            }
        }

        //#if >=1.21.1
        static ProbeReply read(RegistryFriendlyByteBuf buf) {
        //#else
        static ProbeReply read(FriendlyByteBuf buf) {
        //#endif
            int sequence = buf.readVarInt();
            String dimension = buf.readUtf(256);
            BlockPos pos = buf.readBlockPos();
            boolean present = buf.readBoolean();
            int count = checked(buf.readVarInt(), MAX_STACKS);
            List<ItemStack> items = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int amount = buf.readVarInt();
                //#if >=1.21.1
                ItemStack stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                //#else
                ItemStack stack = buf.readItem();
                //#endif
                if (!stack.isEmpty() && amount > 0) items.add(stack.copyWithCount(amount));
            }
            count = checked(buf.readVarInt(), MAX_STACKS);
            List<FluidAmount> fluids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) fluids.add(new FluidAmount(buf.readUtf(256), buf.readVarLong()));
            return new ProbeReply(sequence, dimension, pos, present, items, fluids);
        }
    }

    private static int checked(int size, int limit) {
        if (size < 0 || size > limit) throw new IllegalArgumentException("Invalid NEI Kit packet size " + size);
        return size;
    }
}
