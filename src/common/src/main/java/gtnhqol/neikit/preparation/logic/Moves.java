package gtnhqol.neikit.preparation.logic;

import java.util.function.IntUnaryOperator;

/**
 * Every item move of the Preparation Area. Nothing here creates or destroys items: each method moves counts from one
 * row to another, or reports what has to be dropped in the world.
 *
 * <p>{@code limit} gives the largest stack of a kind, at most 64. {@code capacity} is how many storage slots may be
 * occupied, 27 for each chest.
 */
public final class Moves {
    /** The click types of a stored item, numbered as in the original. */
    public static final int CLICK = 0;
    public static final int SHIFT = 1;
    public static final int HOTBAR = 2;
    public static final int DROP = 4;
    public static final int COLLECT = 6;

    private Moves() {
    }

    /** How a pull is shared between the Preparation Area and the player's inventory. */
    public enum Priority {
        PREPARATION_FIRST, PLAYER_FIRST, PLAYER_ONLY
    }

    public record Taken(int count, int dropped) {
        static final Taken NOTHING = new Taken(0, 0);
    }

    /** Room for a kind in a player inventory. */
    public static long room(Slots player, int kind, int limit) {
        long room = 0;
        for (int i = 0; i < player.size(); i++) {
            if (player.kind[i] == Slots.EMPTY) room += limit;
            else if (player.kind[i] == kind) room += Math.max(0, limit - player.count[i]);
        }
        return room;
    }

    /** Puts up to {@code amount} onto matching stacks, then into empty slots. Returns how many went in. */
    public static int insert(Slots into, int kind, int amount, int limit) {
        return fill(into, kind, amount, limit, Integer.MAX_VALUE);
    }

    /** Room for a kind in the storage, where only {@code capacity} slots may be occupied. */
    public static long room(Slots storage, int capacity, int kind, int limit) {
        long room = (long) Math.max(0, capacity - storage.used()) * limit;
        for (int i = 0; i < storage.size(); i++) {
            if (storage.kind[i] == kind) room += Math.max(0, limit - storage.count[i]);
        }
        return room;
    }

    public static int store(Slots storage, int capacity, int kind, int amount, int limit) {
        return fill(storage, kind, amount, limit, Math.max(0, capacity - storage.used()));
    }

    private static int fill(Slots into, int kind, int amount, int limit, int freeSlots) {
        int left = amount;
        for (int i = 0; i < into.size() && left > 0; i++) {
            if (into.kind[i] == kind && into.count[i] < limit) {
                int moved = Math.min(limit - into.count[i], left);
                into.add(i, moved);
                left -= moved;
            }
        }
        for (int i = 0; i < into.size() && left > 0 && freeSlots > 0; i++) {
            if (into.kind[i] == Slots.EMPTY) {
                int moved = Math.min(limit, left);
                into.set(i, kind, moved);
                left -= moved;
                freeSlots--;
            }
        }
        return amount - left;
    }

    /** Removes up to {@code amount} of a kind. Returns how many came out. */
    public static int remove(Slots from, int kind, int amount) {
        int left = amount;
        for (int i = 0; i < from.size() && left > 0; i++) {
            if (from.kind[i] != kind) continue;
            int moved = Math.min(from.count[i], left);
            from.add(i, -moved);
            left -= moved;
        }
        return amount - left;
    }

    /**
     * One click on a stored item.
     *
     * @param index the storage slot the shown stack comes from
     * @param amount how many the shown stack has
     * @param cursor the one slot holding what the mouse carries
     */
    public static Taken take(Slots storage, int index, int amount, int mode, int button, Slots cursor, Slots player,
            IntUnaryOperator limit) {
        if (index < 0 || index >= storage.size()) return Taken.NOTHING;
        int kind = storage.kind[index];
        if (kind == Slots.EMPTY || amount <= 0 || amount > storage.count[index] || amount > limit.applyAsInt(kind)) {
            return Taken.NOTHING;
        }
        int max = limit.applyAsInt(kind);
        int held = cursor.kind[0];
        if (mode == CLICK) {
            if (button < 0 || button > 1) return Taken.NOTHING;
            if (held == Slots.EMPTY) {
                int count = button == 0 ? amount : (amount + 1) / 2;
                storage.add(index, -count);
                cursor.set(0, kind, count);
                return new Taken(count, 0);
            }
            if (held != kind || cursor.count[0] + amount > max) return Taken.NOTHING;
            storage.add(index, -amount);
            cursor.add(0, amount);
            return new Taken(amount, 0);
        }
        if (mode == COLLECT) {
            if (held != kind) return Taken.NOTHING;
            int count = Math.min(amount, max - cursor.count[0]);
            if (count <= 0) return Taken.NOTHING;
            storage.add(index, -count);
            cursor.add(0, count);
            return new Taken(count, 0);
        }
        if (held != Slots.EMPTY) return Taken.NOTHING;
        if (mode == SHIFT) {
            int count = insert(player, kind, amount, max);
            storage.add(index, -count);
            return new Taken(count, 0);
        }
        if (mode == HOTBAR) {
            if (button < 0 || button > 8) return Taken.NOTHING;
            if (player.kind[button] != Slots.EMPTY && player.kind[button] != kind) return Taken.NOTHING;
            int count = player.kind[button] == Slots.EMPTY ? amount : Math.min(amount, max - player.count[button]);
            if (count <= 0) return Taken.NOTHING;
            storage.add(index, -count);
            player.set(button, kind, player.count[button] + count);
            return new Taken(count, 0);
        }
        if (mode == DROP && (button == 0 || button == 1)) {
            int count = button == 0 ? 1 : amount;
            storage.add(index, -count);
            return new Taken(count, count);
        }
        return Taken.NOTHING;
    }

    /**
     * Moves up to {@code amount} of a kind out of a container into the Preparation Area and the player's inventory, in
     * the order the priority gives. Never takes more than both can hold.
     *
     * @return how many went into the Preparation Area
     */
    public static int pull(Slots source, Slots storage, int capacity, Slots player, Priority priority, int kind,
            int amount, int limit) {
        long stageRoom = priority == Priority.PLAYER_ONLY ? 0 : room(storage, capacity, kind, limit);
        long space = stageRoom + room(player, kind, limit);
        int wanted = (int) Math.min(amount, space);
        if (wanted <= 0) return 0;
        int left = remove(source, kind, wanted);
        if (priority == Priority.PLAYER_FIRST) left -= insert(player, kind, left, limit);
        int staged = 0;
        if (left > 0 && priority != Priority.PLAYER_ONLY) {
            staged = store(storage, capacity, kind, left, limit);
            left -= staged;
        }
        left -= insert(player, kind, left, limit);
        // wanted never exceeds the room, so nothing is left; give it back rather than lose it if that ever changes.
        if (left > 0) insert(source, kind, left, limit);
        return staged;
    }

    /** Takes a stored stack into the inventory. Returns how many left the storage for the inventory. */
    public static int toPlayer(Slots storage, int index, Slots player, int amount, IntUnaryOperator limit) {
        int kind = storage.kind[index];
        if (kind == Slots.EMPTY) return 0;
        int moved = insert(player, kind, Math.min(amount, storage.count[index]), limit.applyAsInt(kind));
        storage.add(index, -moved);
        return moved;
    }

    /** The result of putting a recipe into the crafting grid: the three rows as they are afterwards. */
    public record Assembly(Slots storage, Slots grid, Slots player) {}

    /**
     * Refills the crafting grid with {@code crafts} of a recipe, from the Preparation Area first and then the grid and
     * the inventory. When a full inventory blocks that, the grid and inventory go first so a slot frees up. What was
     * in the grid before and is not used goes to the inventory.
     *
     * @param template the kind wanted in each grid slot, or {@link Slots#EMPTY}
     * @return null when it cannot be done; nothing is changed in any case
     */
    public static Assembly assemble(Slots storage, Slots grid, Slots player, int[] template, int crafts,
            IntUnaryOperator limit) {
        Assembly staged = assemble(storage, grid, player, template, crafts, limit, true);
        return staged != null ? staged : assemble(storage, grid, player, template, crafts, limit, false);
    }

    private static Assembly assemble(Slots storage, Slots grid, Slots player, int[] template, int crafts,
            IntUnaryOperator limit, boolean storageFirst) {
        Slots staged = storage.copy();
        Slots old = grid.copy();
        Slots inventory = player.copy();
        Slots filled = new Slots(grid.size());
        for (int cell = 0; cell < template.length; cell++) {
            int kind = template[cell];
            if (kind == Slots.EMPTY) continue;
            if (crafts <= 0 || crafts > limit.applyAsInt(kind)) return null;
            Slots[] order = storageFirst ? new Slots[] {staged, old, inventory} : new Slots[] {old, inventory, staged};
            int got = 0;
            for (Slots from : order) got += remove(from, kind, crafts - got);
            if (got != crafts) return null;
            filled.set(cell, kind, crafts);
        }
        for (int cell = 0; cell < old.size(); cell++) {
            int kind = old.kind[cell];
            if (kind == Slots.EMPTY) continue;
            if (insert(inventory, kind, old.count[cell], limit.applyAsInt(kind)) != old.count[cell]) return null;
        }
        return new Assembly(staged, filled, inventory);
    }

    /** The most crafts up to {@code max} that {@link #assemble} can do. Null when not even one. */
    public static Assembly most(Slots storage, Slots grid, Slots player, int[] template, int max,
            IntUnaryOperator limit) {
        Assembly best = null;
        int low = 1;
        int high = max;
        while (low <= high) {
            int crafts = (low + high) / 2;
            Assembly attempt = assemble(storage, grid, player, template, crafts, limit);
            if (attempt == null) {
                high = crafts - 1;
            } else {
                best = attempt;
                low = crafts + 1;
            }
        }
        return best;
    }
}
