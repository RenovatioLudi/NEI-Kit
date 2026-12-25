package gtnhqol.neikit.preparation;

import gtnhqol.neikit.NeiKit;
import com.mojang.serialization.Dynamic;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * One player's Preparation Area on the server: up to 32 chests and the items in them, 27 slots a chest. It is written
 * into the player's own data after every change, so it is saved and restored together with the inventory.
 */
final class Stock {
    static final int CHESTS = 32;
    static final int CHEST_SIZE = 27;
    static final int SIZE = CHESTS * CHEST_SIZE;
    /** The most one stored stack may take when saved. A packet holds a megabyte. */
    static final int STACK_BYTES = 500_000;

    // By id, not by entity: a respawned player is a new object with the old one's entity number, and must load the
    // data that was copied to it.
    private static final Map<UUID, Stock> LOADED = new HashMap<>();

    final ItemStack[] items = new ItemStack[SIZE];
    final int[] versions = new int[SIZE];
    final SimpleContainer chest = new SimpleContainer(1) {
        @Override
        public int getMaxStackSize() {
            return CHESTS;
        }
    };
    /** Saved entries this game could not read, for example of a removed mod. Kept so that they are not lost. */
    private final List<CompoundTag> unreadable = new ArrayList<>();
    private ItemStack savedChest = ItemStack.EMPTY;
    private boolean dirty;
    private final boolean[] unsent = new boolean[SIZE];
    private int sentCapacity = -1;
    private boolean resend = true;
    private final WeakReference<ServerPlayer> owner;
    /** The server tick count of the player at the last full send. */
    int subscribed = -1;
    /** The player's game has asked for the area, so it shows what is stored. */
    boolean synced;
    /** Stays the same through a respawn, unlike the player. Weak, because it holds on to the player. */
    private final WeakReference<Object> connection;
    /** Each slot as last saved, so that saving after a change doesn't write out every stack again. */
    private final CompoundTag[] written = new CompoundTag[SIZE];

    private Stock(ServerPlayer player) {
        owner = new WeakReference<>(player);
        connection = new WeakReference<>(player.connection);
        Arrays.fill(items, ItemStack.EMPTY);
    }

    static Stock of(ServerPlayer player) {
        Stock stock = LOADED.get(player.getUUID());
        if (stock == null || stock.owner.get() != player) {
            // After a respawn the same game is still connected and still shows the area.
            boolean synced = stock != null && stock.synced && stock.connection.get() == player.connection;
            LOADED.values().removeIf(old -> old.owner.get() == null);
            stock = new Stock(player);
            stock.synced = synced;
            stock.load(Preparation.playerData.read(player), player);
            LOADED.put(player.getUUID(), stock);
        }
        return stock;
    }

    static void clear() {
        LOADED.clear();
    }

    static boolean isChest(ItemStack stack) {
        return stack.is(Items.CHEST);
    }

    int capacity() {
        ItemStack stack = chest.getItem(0);
        return isChest(stack) ? Math.min(CHESTS, stack.getCount()) * CHEST_SIZE : 0;
    }

    int used() {
        int used = 0;
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) used++;
        }
        return used;
    }

    void set(int slot, ItemStack stack) {
        items[slot] = stack;
        written[slot] = null;
        versions[slot]++;
        unsent[slot] = true;
        dirty = true;
    }

    /** Sends everything with the next {@link #commit}, for a client that has just joined. */
    void resend() {
        resend = true;
    }

    /** Saves what changed into the player's data and tells the client. */
    void commit(ServerPlayer player) {
        ItemStack now = chest.getItem(0);
        if (!ItemStack.matches(now, savedChest)) {
            savedChest = now.copy();
            dirty = true;
        }
        if (dirty) {
            Preparation.playerData.write(player, save(player));
            dirty = false;
        }
        int capacity = capacity();
        List<PrepPackets.Entry> changes = new ArrayList<>();
        for (int i = 0; i < SIZE; i++) {
            if (resend ? !items[i].isEmpty() : unsent[i]) {
                changes.add(new PrepPackets.Entry(i, versions[i], items[i].copy()));
            }
        }
        if (!resend && changes.isEmpty() && capacity == sentCapacity) return;
        for (PrepPackets.Contents packet : PrepPackets.Contents.batches(true, capacity, resend, changes,
                stack -> size(stack, player))) {
            NeiKit.toPlayer.accept(player, packet);
        }
        Arrays.fill(unsent, false);
        sentCapacity = capacity;
        resend = false;
    }

    private CompoundTag save(ServerPlayer player) {
        CompoundTag root = new CompoundTag();
        ItemStack stack = chest.getItem(0);
        if (!stack.isEmpty()) {
            root.put("Chests", write(stack, player));
            root.putInt("DataVersion", dataVersion());
        }
        ListTag list = new ListTag();
        for (int i = 0; i < SIZE; i++) {
            if (items[i].isEmpty()) continue;
            if (written[i] == null) {
                CompoundTag entry = new CompoundTag();
                entry.putInt("Slot", i);
                entry.put("Item", write(items[i], player));
                entry.putInt("DataVersion", dataVersion());
                written[i] = entry;
            }
            list.add(written[i]);
        }
        root.put("Items", list);
        ListTag kept = new ListTag();
        for (CompoundTag entry : unreadable) kept.add(entry.copy());
        root.put("Unreadable", kept);
        return root;
    }

    private void load(CompoundTag root, ServerPlayer player) {
        //#if >=26.1.2
        CompoundTag chests = root.getCompoundOrEmpty("Chests");
        ListTag list = root.getListOrEmpty("Items");
        ListTag kept = root.getListOrEmpty("Unreadable");
        //#else
        CompoundTag chests = root.getCompound("Chests");
        ListTag list = root.getList("Items", 10);
        ListTag kept = root.getList("Unreadable", 10);
        //#endif
        if (!chests.isEmpty()) {
            ItemStack stack = read(upgrade(chests, version(root)), player);
            if (isChest(stack)) chest.setItem(0, stack);
        }
        savedChest = chest.getItem(0).copy();
        List<CompoundTag> entries = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) entries.add(compound(list, i));
        for (int i = 0; i < kept.size(); i++) entries.add(compound(kept, i));
        List<CompoundTag> homeless = new ArrayList<>();
        for (CompoundTag entry : entries) {
            //#if >=26.1.2
            int slot = entry.getIntOr("Slot", -1);
            CompoundTag tag = entry.getCompoundOrEmpty("Item");
            //#else
            int slot = entry.getInt("Slot");
            CompoundTag tag = entry.getCompound("Item");
            //#endif
            ItemStack stack = read(upgrade(tag, version(entry)), player);
            if (stack.isEmpty()) unreadable.add(entry);
            else if (slot >= 0 && slot < SIZE && items[slot].isEmpty()) items[slot] = stack;
            else homeless.add(entry);
        }
        // Something that could not be read before may find its old slot taken now.
        int free = 0;
        for (CompoundTag entry : homeless) {
            while (free < SIZE && !items[free].isEmpty()) free++;
            //#if >=26.1.2
            CompoundTag tag = entry.getCompoundOrEmpty("Item");
            //#else
            CompoundTag tag = entry.getCompound("Item");
            //#endif
            if (free < SIZE) items[free] = read(upgrade(tag, version(entry)), player);
            else unreadable.add(entry);
        }
    }

    private static int dataVersion() {
        //#if >=26.1.2
        return SharedConstants.getCurrentVersion().dataVersion().version();
        //#else
        return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        //#endif
    }

    private static int version(CompoundTag tag) {
        //#if >=26.1.2
        return tag.getIntOr("DataVersion", dataVersion());
        //#else
        return tag.contains("DataVersion") ? tag.getInt("DataVersion") : dataVersion();
        //#endif
    }

    /** The saved stack in this game's format. Vanilla upgrades the items it saves itself, but not ours. */
    private static CompoundTag upgrade(CompoundTag tag, int from) {
        if (from >= dataVersion()) return tag;
        Tag fixed = DataFixers.getDataFixer()
                .update(References.ITEM_STACK, new Dynamic<Tag>(NbtOps.INSTANCE, tag), from, dataVersion()).getValue();
        return fixed instanceof CompoundTag compound ? compound : tag;
    }

    /** How many bytes the stack takes when saved, which is about what it takes in a packet. */
    static int size(ItemStack stack, ServerPlayer player) {
        DataOutputStream out = new DataOutputStream(OutputStream.nullOutputStream());
        try {
            NbtIo.write(write(stack, player), out);
        } catch (IOException | RuntimeException e) {
            return Integer.MAX_VALUE;
        }
        return out.size();
    }

    private static CompoundTag compound(ListTag list, int index) {
        //#if >=26.1.2
        return list.getCompoundOrEmpty(index);
        //#else
        return list.getCompound(index);
        //#endif
    }

    private static CompoundTag write(ItemStack stack, ServerPlayer player) {
        //#if >=1.21.1
        return (CompoundTag) ItemStack.CODEC
                .encodeStart(player.registryAccess().createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow();
        //#else
        return stack.save(new CompoundTag());
        //#endif
    }

    /** The stack, or empty when this game cannot read it. */
    private static ItemStack read(CompoundTag tag, ServerPlayer player) {
        //#if >=1.21.1
        return ItemStack.CODEC.parse(player.registryAccess().createSerializationContext(NbtOps.INSTANCE), tag)
                .result().orElse(ItemStack.EMPTY);
        //#else
        return ItemStack.of(tag);
        //#endif
    }
}
