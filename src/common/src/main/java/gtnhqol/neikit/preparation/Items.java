package gtnhqol.neikit.preparation;

import gtnhqol.neikit.preparation.logic.Slots;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import net.minecraft.world.item.ItemStack;

/**
 * Turns item stacks into the kind numbers the movement logic works on, and writes the result back. One instance serves
 * one operation, so that the same item has the same number in every row.
 */
final class Items {
    private final List<ItemStack> kinds = new ArrayList<>();

    final IntUnaryOperator limit = kind -> Math.min(64, kinds.get(kind).getMaxStackSize());

    static boolean same(ItemStack a, ItemStack b) {
        //#if >=1.21.1
        return ItemStack.isSameItemSameComponents(a, b);
        //#else
        return ItemStack.isSameItemSameTags(a, b);
        //#endif
    }

    int kind(ItemStack stack) {
        if (stack.isEmpty()) return Slots.EMPTY;
        for (int i = 0; i < kinds.size(); i++) {
            if (same(kinds.get(i), stack)) return i;
        }
        kinds.add(stack.copyWithCount(1));
        return kinds.size() - 1;
    }

    ItemStack stack(int kind, int count) {
        return kind == Slots.EMPTY || count <= 0 ? ItemStack.EMPTY : kinds.get(kind).copyWithCount(count);
    }

    Slots read(List<ItemStack> stacks) {
        Slots slots = new Slots(stacks.size());
        for (int i = 0; i < stacks.size(); i++) slots.set(i, kind(stacks.get(i)), stacks.get(i).getCount());
        return slots;
    }

    /** The slot's new stack, or null when the logic left the slot as it was. */
    ItemStack changed(Slots slots, int slot, ItemStack current) {
        int kind = kind(current);
        if (slots.kind[slot] == kind && (kind == Slots.EMPTY || slots.count[slot] == current.getCount())) return null;
        return stack(slots.kind[slot], slots.count[slot]);
    }
}
