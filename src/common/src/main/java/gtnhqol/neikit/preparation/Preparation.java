package gtnhqol.neikit.preparation;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.preparation.logic.Moves;
import gtnhqol.neikit.preparation.logic.Slots;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The server side of the Preparation Area. Every request is checked against what the server holds; the client's packets
 * only name slots and amounts.
 */
public final class Preparation {

    /** Where a player's stored data lives; each loader fills this in. */
    public interface PlayerData {
        CompoundTag read(ServerPlayer player);

        void write(ServerPlayer player, CompoundTag data);
    }

    public static PlayerData playerData;

    /** Storage network terminals; the AE2 module replaces this when AE2 is installed. */
    public static Terminals terminals = Terminals.NONE;

    /** Client: the stored stacks, for marks drawn by code shared with the server. */
    public static Supplier<List<ItemStack>> shownStaged = List::of;

    private Preparation() {
    }

    public static void clear() {
        Stock.clear();
    }

    private static boolean enabled() {
        return playerData != null && NeiKit.settings.preparationEnabled;
    }

    static void handle(ServerPlayer player, PrepPackets.Action action) {
        if (player == null) return;
        int[] args = action.args();
        if (!enabled()) {
            if (action.op() == PrepPackets.SUBSCRIBE) {
                NeiKit.toPlayer.accept(player, new PrepPackets.Contents(false, 0, true, true, List.of()));
            } else if (action.op() == PrepPackets.PULL && args.length >= 2 && args.length % 2 == 0
                    && player.isAlive() && !player.isSpectator()) {
                // An ME terminal can still be pulled from, into the inventory.
                AbstractContainerMenu menu = window(player, args[0]);
                if (menu != null && terminals.is(menu)) pullTerminal(player, menu, null, Moves.Priority.PLAYER_ONLY, args);
            }
            return;
        }
        // Answered even for a dead or watching player: the client asks only once.
        if (action.op() == PrepPackets.SUBSCRIBE) {
            Stock stock = Stock.of(player);
            // Sending everything is costly, so not more than once a second.
            if (stock.subscribed >= 0 && player.tickCount - stock.subscribed < 20) return;
            stock.subscribed = player.tickCount;
            stock.synced = true;
            stock.resend();
            stock.commit(player);
            return;
        }
        if (!player.isAlive() || player.isSpectator()) return;
        switch (action.op()) {
            case PrepPackets.OPEN -> open(player);
            case PrepPackets.TAKE -> {
                if (args.length == 7) take(player, args);
            }
            case PrepPackets.PULL -> {
                if (args.length >= 2 && args.length % 2 == 0) pull(player, args);
            }
            case PrepPackets.FILL -> {
                if (args.length == 20) fill(player, args);
            }
            case PrepPackets.TRANSFER -> {
                if (args.length == 2) transfer(player, args);
            }
            case PrepPackets.SYNC -> {
                if (args.length == 1 && window(player, args[0]) instanceof PrepMenu menu) menu.sendAllDataToRemote();
            }
            default -> {
            }
        }
    }

    private static void open(ServerPlayer player) {
        // Puts back what the cursor and the old menu's grid hold. Closing here sends no close packet, which could
        // reach the client after the new screen and shut it.
        if (player.containerMenu == player.inventoryMenu) player.inventoryMenu.removed(player);
        else player.doCloseContainer();
        int[] id = {-1};
        // openMenu takes the next window number, then gives up because we return no menu. It cannot open a menu that
        // has no registered type.
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("neikit.preparation.title");
            }

            @Override
            public AbstractContainerMenu createMenu(int window, Inventory inventory, Player who) {
                id[0] = window;
                return null;
            }
        });
        if (id[0] < 0) return;
        Stock stock = Stock.of(player);
        PrepMenu menu = new PrepMenu(id[0], player.getInventory(), stock);
        player.containerMenu = menu;
        // The client answers with SYNC: the slots sent from here can arrive before it has the menu.
        NeiKit.toPlayer.accept(player, new PrepPackets.Notice(PrepPackets.OPENED, id[0], 0));
        menu.setSynchronizer(new Sync(player));
    }

    /** The open menu if it is the one the packet was sent from. */
    private static AbstractContainerMenu window(ServerPlayer player, int window) {
        AbstractContainerMenu menu = player.containerMenu;
        return menu.containerId == window && menu.stillValid(player) ? menu : null;
    }

    private static List<ItemStack> inventory(ServerPlayer player) {
        List<ItemStack> stacks = new ArrayList<>(36);
        for (int i = 0; i < 36; i++) stacks.add(player.getInventory().getItem(i));
        return stacks;
    }

    private static void writeInventory(ServerPlayer player, Items items, Slots slots) {
        for (int i = 0; i < 36; i++) {
            ItemStack next = items.changed(slots, i, player.getInventory().getItem(i));
            if (next != null) player.getInventory().setItem(i, next);
        }
        player.getInventory().setChanged();
    }

    private static void writeStock(Stock stock, Items items, Slots slots) {
        for (int i = 0; i < Stock.SIZE; i++) {
            ItemStack next = items.changed(slots, i, stock.items[i]);
            if (next != null) stock.set(i, next);
        }
    }

    private static void take(ServerPlayer player, int[] args) {
        int request = args[1];
        int slot = args[2];
        Stock stock = Stock.of(player);
        int moved = 0;
        if (window(player, args[0]) instanceof PrepMenu menu && slot >= 0 && slot < Stock.SIZE
                && stock.versions[slot] == args[3]) {
            Items items = new Items();
            Slots storage = items.read(List.of(stock.items));
            Slots cursor = items.read(List.of(menu.getCarried()));
            Slots held = items.read(inventory(player));
            int kind = storage.kind[slot];
            Moves.Taken taken = Moves.take(storage, slot, args[4], args[5], args[6], cursor, held, items.limit);
            moved = taken.count();
            if (moved > 0) {
                writeStock(stock, items, storage);
                ItemStack carried = items.changed(cursor, 0, menu.getCarried());
                if (carried != null) menu.setCarried(carried);
                writeInventory(player, items, held);
                if (taken.dropped() > 0) PrepMenu.drop(player, items.stack(kind, taken.dropped()));
                menu.broadcastChanges();
            }
        }
        stock.commit(player);
        NeiKit.toPlayer.accept(player, new PrepPackets.Notice(PrepPackets.TAKEN, request, moved));
    }

    private static void pull(ServerPlayer player, int[] args) {
        AbstractContainerMenu menu = window(player, args[0]);
        if (menu == null || args[1] < 0 || args[1] >= Moves.Priority.values().length) return;
        Stock stock = Stock.of(player);
        if (menu instanceof PrepMenu) {
            pullStored(player, stock, args);
        } else if (menu.getClass() == ChestMenu.class || menu.getClass() == ShulkerBoxMenu.class) {
            // Only vanilla's own classes: a subclass may be a server menu that must not be emptied behind its back.
            pullContainer(player, menu, stock, Moves.Priority.values()[args[1]], args);
        } else if (terminals.is(menu)) {
            pullTerminal(player, menu, stock, Moves.Priority.values()[args[1]], args);
        } else {
            NeiKit.toPlayer.accept(player, new PrepPackets.Notice(PrepPackets.REFUSED, args[0], 0));
            return;
        }
        menu.broadcastChanges();
        stock.commit(player);
    }

    /** Out of the area into the inventory; the pairs name stored slots. */
    private static void pullStored(ServerPlayer player, Stock stock, int[] args) {
        Items items = new Items();
        Slots storage = items.read(List.of(stock.items));
        Slots held = items.read(inventory(player));
        for (int i = 2; i + 1 < args.length; i += 2) {
            int slot = args[i];
            if (slot < 0 || slot >= Stock.SIZE || stock.items[slot].isEmpty()) continue;
            int kind = items.kind(stock.items[slot]);
            Moves.pull(storage, new Slots(0), 0, held, Moves.Priority.PLAYER_ONLY, kind, args[i + 1],
                    items.limit.applyAsInt(kind));
        }
        writeStock(stock, items, storage);
        writeInventory(player, items, held);
    }

    /** Out of an open chest; the pairs name menu slots of the chest. */
    private static void pullContainer(ServerPlayer player, AbstractContainerMenu menu, Stock stock,
            Moves.Priority priority, int[] args) {
        List<Slot> slots = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory() && slot.mayPickup(player)) slots.add(slot);
        }
        Items items = new Items();
        List<ItemStack> contents = new ArrayList<>(slots.size());
        for (Slot slot : slots) contents.add(slot.getItem().copy());
        Slots source = items.read(contents);
        Slots storage = items.read(List.of(stock.items));
        Slots held = items.read(inventory(player));
        int staged = 0;
        // Measuring a stack means writing it out, and one packet can name the same stack many times.
        Map<Integer, Boolean> tooBig = new HashMap<>();
        for (int i = 2; i + 1 < args.length; i += 2) {
            int named = args[i];
            if (named < 0 || named >= menu.slots.size()) continue;
            ItemStack wanted = menu.slots.get(named).getItem();
            if (wanted.isEmpty()) continue;
            int kind = items.kind(wanted);
            // A stack too big to be sent to the client is never stored.
            boolean big = tooBig.computeIfAbsent(kind, key -> Stock.size(wanted, player) > Stock.STACK_BYTES);
            Moves.Priority route = big ? Moves.Priority.PLAYER_ONLY : priority;
            staged += Moves.pull(source, storage, stock.capacity(), held, route, kind, args[i + 1],
                    items.limit.applyAsInt(kind));
        }
        for (int i = 0; i < slots.size(); i++) {
            ItemStack next = items.changed(source, i, contents.get(i));
            if (next != null) slots.get(i).setByPlayer(next);
        }
        writeStock(stock, items, storage);
        writeInventory(player, items, held);
        announce(player, staged);
    }

    private static void announce(ServerPlayer player, int staged) {
        if (staged > 0) {
            player.sendSystemMessage(staged == 1 ? Component.translatable("neikit.preparation.added.one")
                    : Component.translatable("neikit.preparation.added", staged));
        }
    }

    /** Out of a storage network; the pairs name entries by the terminal's numbers. No stock while the area is off. */
    private static void pullTerminal(ServerPlayer player, AbstractContainerMenu menu, Stock stock,
            Moves.Priority priority, int[] args) {
        Items items = new Items();
        Slots storage = stock == null ? new Slots(0) : items.read(List.of(stock.items));
        int capacity = stock == null ? 0 : stock.capacity();
        Slots held = items.read(inventory(player));
        Slots before = held.copy();
        int staged = 0;
        Map<Integer, Boolean> tooBig = new HashMap<>();
        for (int i = 2; i + 1 < args.length; i += 2) {
            ItemStack wanted = terminals.item(menu, args[i]);
            if (wanted.isEmpty()) continue;
            int kind = items.kind(wanted);
            int limit = items.limit.applyAsInt(kind);
            boolean big = tooBig.computeIfAbsent(kind, key -> Stock.size(wanted, player) > Stock.STACK_BYTES);
            Moves.Priority route = big ? Moves.Priority.PLAYER_ONLY : priority;
            long room = Moves.room(held, kind, limit)
                    + (route == Moves.Priority.PLAYER_ONLY ? 0 : Moves.room(storage, capacity, kind, limit));
            // Never more out of the network than there is a place for.
            int taken = (int) terminals.extract(menu, wanted, Math.min(args[i + 1], room));
            if (taken <= 0) continue;
            Slots source = new Slots(1);
            source.set(0, kind, taken);
            staged += Moves.pull(source, storage, capacity, held, route, kind, taken, limit);
        }
        if (stock != null) writeStock(stock, items, storage);
        // Taking from the network changes the terminal carried in the inventory: a portable cell's contents, a
        // wireless terminal's charge. So only the slots the move changed are written, never one as it was before.
        for (int i = 0; i < 36; i++) {
            if (held.kind[i] == before.kind[i] && held.count[i] == before.count[i]) continue;
            player.getInventory().setItem(i, items.stack(held.kind[i], held.count[i]));
        }
        player.getInventory().setChanged();
        announce(player, staged);
    }

    /** The stacks from the front that one packet can carry. */
    public static List<ItemStack> fitting(List<ItemStack> stacks, ServerPlayer player) {
        long bytes = 0;
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            // A stack without data of its own is tiny, so only the others are measured.
            //#if >=1.21.1
            if (stack.getComponentsPatch().isEmpty()) continue;
            //#else
            if (!stack.hasTag()) continue;
            //#endif
            bytes += Stock.size(stack.copyWithCount(1), player);
            if (bytes > Stock.STACK_BYTES) return new ArrayList<>(stacks.subList(0, i));
        }
        return stacks;
    }

    /**
     * One stored item for an ME crafting grid: from the first stored stack {@code same} accepts, else the first
     * {@code other} accepts. Empty when there is none, or when the player's game has never been sent the area.
     */
    public static ItemStack takeStaged(ServerPlayer player, Predicate<ItemStack> same, Predicate<ItemStack> other) {
        if (!enabled() || !player.isAlive()) return ItemStack.EMPTY;
        Stock stock = Stock.of(player);
        if (!stock.synced) return ItemStack.EMPTY;
        int slot = find(stock, same);
        if (slot < 0) slot = find(stock, other);
        if (slot < 0) return ItemStack.EMPTY;
        ItemStack left = stock.items[slot].copy();
        ItemStack one = left.split(1);
        stock.set(slot, left.isEmpty() ? ItemStack.EMPTY : left);
        stock.commit(player);
        return one;
    }

    private static int find(Stock stock, Predicate<ItemStack> accepts) {
        // Asking about a recipe is costly, so each kind of item is asked about once.
        List<ItemStack> refused = new ArrayList<>();
        for (int i = 0; i < Stock.SIZE; i++) {
            ItemStack stack = stock.items[i];
            if (stack.isEmpty() || refused.stream().anyMatch(seen -> Items.same(seen, stack))) continue;
            if (accepts.test(stack)) return i;
            refused.add(stack);
        }
        return -1;
    }

    /** The "Fill" and "Empty" buttons. */
    private static void transfer(ServerPlayer player, int[] args) {
        if (!(window(player, args[0]) instanceof PrepMenu menu)) return;
        Stock stock = Stock.of(player);
        Items items = new Items();
        Slots storage = items.read(List.of(stock.items));
        Slots held = items.read(inventory(player));
        for (int i = 0; i < Stock.SIZE; i++) Moves.toPlayer(storage, i, held, Integer.MAX_VALUE, items.limit);
        List<ItemStack> overflow = new ArrayList<>();
        if (args[1] == 1) {
            for (int i = 0; i < Stock.SIZE; i++) {
                if (storage.kind[i] == Slots.EMPTY) continue;
                overflow.add(items.stack(storage.kind[i], storage.count[i]));
                storage.set(i, Slots.EMPTY, 0);
            }
        }
        writeStock(stock, items, storage);
        writeInventory(player, items, held);
        overflow.forEach(stack -> PrepMenu.drop(player, stack));
        menu.broadcastChanges();
        stock.commit(player);
    }

    /** NEI's crafting button in the area: fills the grid from storage and inventory. */
    private static void fill(ServerPlayer player, int[] args) {
        if (!(window(player, args[0]) instanceof PrepMenu menu) || !menu.getCarried().isEmpty()) return;
        int crafts = Math.min(64, args[1]);
        if (crafts <= 0) return;
        Stock stock = Stock.of(player);
        List<ItemStack> gridStacks = new ArrayList<>(PrepMenu.stacks(menu.grid));
        List<ItemStack> wanted = new ArrayList<>(9);
        Items items = new Items();
        int[] template = new int[9];
        for (int cell = 0; cell < 9; cell++) {
            int from = args[2 + cell * 2];
            int index = args[3 + cell * 2];
            ItemStack stack = ItemStack.EMPTY;
            if (from == PrepPackets.STORED && index >= 0 && index < Stock.SIZE) stack = stock.items[index];
            else if (from == PrepPackets.GRID && index >= 0 && index < 9) stack = gridStacks.get(index);
            else if (from == PrepPackets.INVENTORY && index >= 0 && index < 36) stack = player.getInventory().getItem(index);
            if (from != PrepPackets.NONE && stack.isEmpty()) return;
            wanted.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
            template[cell] = items.kind(stack);
        }
        if (menu.craft(player, wanted).isEmpty()) {
            // Leave the grid as it is and show its own result again.
            menu.slotsChanged(menu.grid);
            return;
        }
        Slots storage = items.read(List.of(stock.items));
        Slots grid = items.read(gridStacks);
        Slots held = items.read(inventory(player));
        Moves.Assembly assembly = Moves.most(storage, grid, held, template, crafts, items.limit);
        if (assembly == null) {
            menu.slotsChanged(menu.grid);
            return;
        }
        writeStock(stock, items, assembly.storage());
        writeInventory(player, items, assembly.player());
        for (int i = 0; i < 9; i++) menu.grid.setItem(i, items.stack(assembly.grid().kind[i], assembly.grid().count[i]));
        menu.slotsChanged(menu.grid);
        stock.commit(player);
    }
}
