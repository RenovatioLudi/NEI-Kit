package gtnhqol.neikit.preparation;

import gtnhqol.neikit.NeiKit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
//#if >=1.21.1
import net.minecraft.nbt.NbtOps;
//#endif

/**
 * One player's Preparation Area on the server: up to 32 chests and the items in them, 27 slots a chest. It is written
 * into the player's own data after every change, so it is saved and restored together with the inventory.
 */
final class Stock {
    static final int CHESTS = 32;
    static final int CHEST_SIZE = 27;
    static final int SIZE = CHESTS * CHEST_SIZE;

    // A player entity is replaced on death; the new one loads the copied data.
    private static final Map<ServerPlayer, Stock> LOADED = new WeakHashMap<>();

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

    private Stock() {
        Arrays.fill(items, ItemStack.EMPTY);
    }

    static Stock of(ServerPlayer player) {
        return LOADED.computeIfAbsent(player, key -> {
            Stock stock = new Stock();
            stock.load(Preparation.playerData.read(key), key);
            return stock;
        });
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
        for (PrepPackets.Contents packet : PrepPackets.Contents.batches(true, capacity, resend, changes)) {
            NeiKit.toPlayer.accept(player, packet);
        }
        Arrays.fill(unsent, false);
        sentCapacity = capacity;
        resend = false;
    }

    private CompoundTag save(ServerPlayer player) {
        CompoundTag root = new CompoundTag();
        ItemStack stack = chest.getItem(0);
        if (!stack.isEmpty()) root.put("Chests", write(stack, player));
        ListTag list = new ListTag();
        for (int i = 0; i < SIZE; i++) {
            if (items[i].isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("Slot", i);
            entry.put("Item", write(items[i], player));
            list.add(entry);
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
            ItemStack stack = read(chests, player);
            if (isChest(stack)) chest.setItem(0, stack);
        }
        savedChest = chest.getItem(0).copy();
        List<CompoundTag> entries = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) entries.add(compound(list, i));
        for (int i = 0; i < kept.size(); i++) entries.add(compound(kept, i));
        for (CompoundTag entry : entries) {
            //#if >=26.1.2
            int slot = entry.getIntOr("Slot", -1);
            ItemStack stack = read(entry.getCompoundOrEmpty("Item"), player);
            //#else
            int slot = entry.getInt("Slot");
            ItemStack stack = read(entry.getCompound("Item"), player);
            //#endif
            if (slot >= 0 && slot < SIZE && items[slot].isEmpty() && !stack.isEmpty()) items[slot] = stack;
            else unreadable.add(entry);
        }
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
