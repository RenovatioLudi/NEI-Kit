package gtnhqol.neikit.preparation.logic;

/**
 * A row of inventory slots as a kind number and a count each. The game side gives every distinct item (with its data)
 * one kind, so all item movement can be done, and checked, without Minecraft.
 */
public final class Slots {
    public static final int EMPTY = -1;

    public final int[] kind;
    public final int[] count;

    public Slots(int size) {
        kind = new int[size];
        count = new int[size];
        java.util.Arrays.fill(kind, EMPTY);
    }

    public int size() {
        return kind.length;
    }

    public void set(int slot, int newKind, int newCount) {
        kind[slot] = newCount > 0 && newKind != EMPTY ? newKind : EMPTY;
        count[slot] = kind[slot] == EMPTY ? 0 : newCount;
    }

    public void add(int slot, int delta) {
        set(slot, kind[slot], count[slot] + delta);
    }

    public int used() {
        int used = 0;
        for (int k : kind) {
            if (k != EMPTY) used++;
        }
        return used;
    }

    public long total(int of) {
        long total = 0;
        for (int i = 0; i < kind.length; i++) {
            if (kind[i] == of) total += count[i];
        }
        return total;
    }

    public Slots copy() {
        Slots copy = new Slots(size());
        System.arraycopy(kind, 0, copy.kind, 0, size());
        System.arraycopy(count, 0, copy.count, 0, size());
        return copy;
    }

    public void copyFrom(Slots other) {
        System.arraycopy(other.kind, 0, kind, 0, size());
        System.arraycopy(other.count, 0, count, 0, size());
    }
}
