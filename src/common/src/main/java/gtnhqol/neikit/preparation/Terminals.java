package gtnhqol.neikit.preparation;

import java.util.List;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * What the pull needs from a storage network's terminal. The AE2 module provides it; without AE2 no menu is a terminal.
 */
public interface Terminals {
    Terminals NONE = new Terminals() {};

    /** One kind of item the network holds, under the number the terminal knows it by. */
    record Entry(long serial, ItemStack stack, long amount) {}

    default boolean is(AbstractContainerMenu menu) {
        return false;
    }

    /** Client: what the terminal shows as stored. Empty while it has no power or no network. */
    default List<Entry> entries(AbstractContainerMenu menu) {
        return List.of();
    }

    /** Server: one of the item with this number, or empty. */
    default ItemStack item(AbstractContainerMenu menu, long serial) {
        return ItemStack.EMPTY;
    }

    /** Server: takes up to {@code amount} from the network with the terminal's power. Returns how many came out. */
    default long extract(AbstractContainerMenu menu, ItemStack item, long amount) {
        return 0;
    }
}
