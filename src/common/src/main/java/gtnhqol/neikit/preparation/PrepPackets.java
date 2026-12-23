package gtnhqol.neikit.preparation;

import gtnhqol.neikit.Packets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;
import net.minecraft.world.item.ItemStack;
//#if >=1.21.1
import net.minecraft.network.RegistryFriendlyByteBuf;
//#else
import net.minecraft.network.FriendlyByteBuf;
//#endif

/**
 * The Preparation Area's three packets. The client only ever sends numbers: it names items by the slot they are in, so
 * the server never takes an item's data from the client.
 */
public final class PrepPackets {

    /** Ask the server to open the area. */
    public static final int OPEN = 0;
    /** Ask for the whole stored contents. */
    public static final int SUBSCRIBE = 1;
    /** window, request, slot, slot version, amount, mode, button */
    public static final int TAKE = 2;
    /** window, priority, then slot and amount pairs */
    public static final int PULL = 3;
    /** window, crafts, then a source and index pair for each of the nine grid slots */
    public static final int FILL = 4;
    /** window, 1 to drop what does not fit */
    public static final int TRANSFER = 5;
    /** {window}: send the whole menu again; the client has just made its copy of it. */
    public static final int SYNC = 6;

    /** Notices from the server: window. */
    public static final int OPENED = 0;
    /** request, count */
    public static final int TAKEN = 1;
    /** window: the server does not move items for this kind of container; the client's own way has to. */
    public static final int REFUSED = 2;

    /** Where a FILL source index points. */
    public static final int NONE = 0;
    public static final int STORED = 1;
    public static final int GRID = 2;
    public static final int INVENTORY = 3;

    private static final int MAX_ARGS = 2 + 2 * 256;
    private static final int BATCH = 16;

    /** Set by the client. */
    static Consumer<Notice> onNotice = notice -> {};
    static Consumer<Contents> onContents = contents -> {};

    public static final Packets.Kind<Action> ACTION = new Packets.Kind<>("preparation_action", true, Action::read,
            (action, player) -> Preparation.handle(player, action));
    public static final Packets.Kind<Notice> NOTICE = new Packets.Kind<>("preparation_notice", false, Notice::read,
            (notice, player) -> onNotice.accept(notice));
    public static final Packets.Kind<Contents> CONTENTS = new Packets.Kind<>("preparation_contents", false,
            Contents::read, (contents, player) -> onContents.accept(contents));

    private PrepPackets() {
    }

    public static void clientHandlers(Consumer<Notice> notices, Consumer<Contents> contents) {
        onNotice = notices;
        onContents = contents;
    }

    public static List<Packets.Kind<?>> all() {
        return List.of(ACTION, NOTICE, CONTENTS);
    }

    public record Action(int op, int[] args) implements Packets.Payload {
        @Override
        public Packets.Kind<?> kind() {
            return ACTION;
        }

        @Override
        //#if >=1.21.1
        public void write(RegistryFriendlyByteBuf buf) {
        //#else
        public void write(FriendlyByteBuf buf) {
        //#endif
            buf.writeByte(op);
            buf.writeVarIntArray(args);
        }

        //#if >=1.21.1
        static Action read(RegistryFriendlyByteBuf buf) {
        //#else
        static Action read(FriendlyByteBuf buf) {
        //#endif
            return new Action(buf.readByte(), buf.readVarIntArray(MAX_ARGS));
        }
    }

    public record Notice(int op, int first, int second) implements Packets.Payload {
        @Override
        public Packets.Kind<?> kind() {
            return NOTICE;
        }

        @Override
        //#if >=1.21.1
        public void write(RegistryFriendlyByteBuf buf) {
        //#else
        public void write(FriendlyByteBuf buf) {
        //#endif
            buf.writeByte(op);
            buf.writeVarInt(first);
            buf.writeVarInt(second);
        }

        //#if >=1.21.1
        static Notice read(RegistryFriendlyByteBuf buf) {
        //#else
        static Notice read(FriendlyByteBuf buf) {
        //#endif
            return new Notice(buf.readByte(), buf.readVarInt(), buf.readVarInt());
        }
    }

    /** One stored slot as it is now. */
    public record Entry(int slot, int version, ItemStack stack) {}

    /**
     * Stored slots that changed. {@code enabled} is false when the server has the area switched off; {@code reset}
     * clears the client's copy first and {@code last} ends one update.
     */
    public record Contents(boolean enabled, int capacity, boolean reset, boolean last, List<Entry> entries)
            implements Packets.Payload {
        @Override
        public Packets.Kind<?> kind() {
            return CONTENTS;
        }

        @Override
        //#if >=1.21.1
        public void write(RegistryFriendlyByteBuf buf) {
        //#else
        public void write(FriendlyByteBuf buf) {
        //#endif
            buf.writeBoolean(enabled);
            buf.writeVarInt(capacity);
            buf.writeBoolean(reset);
            buf.writeBoolean(last);
            buf.writeVarInt(entries.size());
            for (Entry entry : entries) {
                buf.writeVarInt(entry.slot());
                buf.writeVarInt(entry.version());
                // The count goes separately: 1.20.1 writes it as one byte.
                buf.writeVarInt(entry.stack().getCount());
                if (entry.stack().isEmpty()) continue;
                //#if >=1.21.1
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, entry.stack().copyWithCount(1));
                //#else
                buf.writeItem(entry.stack().copyWithCount(1));
                //#endif
            }
        }

        //#if >=1.21.1
        static Contents read(RegistryFriendlyByteBuf buf) {
        //#else
        static Contents read(FriendlyByteBuf buf) {
        //#endif
            boolean enabled = buf.readBoolean();
            int capacity = buf.readVarInt();
            boolean reset = buf.readBoolean();
            boolean last = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > BATCH) throw new IllegalArgumentException("Invalid Preparation Area packet");
            List<Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int slot = buf.readVarInt();
                int version = buf.readVarInt();
                int amount = buf.readVarInt();
                ItemStack stack = ItemStack.EMPTY;
                if (amount > 0) {
                    //#if >=1.21.1
                    stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                    //#else
                    stack = buf.readItem();
                    //#endif
                    if (!stack.isEmpty()) stack = stack.copyWithCount(amount);
                }
                if (slot >= 0 && slot < Stock.SIZE) entries.add(new Entry(slot, version, stack));
            }
            return new Contents(enabled, capacity, reset, last, entries);
        }

        /** The changes split into packets of at most 16 stacks and about {@link Stock#STACK_BYTES}. */
        static List<Contents> batches(boolean enabled, int capacity, boolean reset, List<Entry> changes,
                ToIntFunction<ItemStack> size) {
            List<Contents> packets = new ArrayList<>();
            int start = 0;
            do {
                int end = start;
                long bytes = 0;
                while (end < changes.size() && end - start < BATCH) {
                    ItemStack stack = changes.get(end).stack();
                    bytes += stack.isEmpty() ? 0 : size.applyAsInt(stack);
                    if (end > start && bytes > Stock.STACK_BYTES) break;
                    end++;
                }
                packets.add(new Contents(enabled, capacity, reset && start == 0, end == changes.size(),
                        List.copyOf(changes.subList(start, end))));
                start = end;
            } while (start < changes.size());
            return packets;
        }
    }
}
