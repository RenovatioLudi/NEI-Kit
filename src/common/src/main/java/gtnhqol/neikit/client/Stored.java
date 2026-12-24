package gtnhqol.neikit.client;

import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** What the tracker needs from the Preparation Area. Without it, {@link #NONE}. */
public interface Stored {
    Stored NONE = new Stored() {};

    /** The stored items under the viewer's ids. */
    default Map<String, Long> counts(Viewer viewer) {
        return Map.of();
    }

    /** The stored stacks when this screen is the Preparation Area, else null. */
    default List<ItemStack> area(Screen screen) {
        return null;
    }

    /** The stored stacks the viewer should count as carried. */
    default List<ItemStack> carried() {
        return List.of();
    }

    /** True when this screen is a storage network this mod can take from itself. */
    default boolean supplies(Screen screen) {
        return false;
    }

    /** What that network holds, or null when the screen is not one. */
    default List<ItemStack> network(Screen screen) {
        return null;
    }

    /** Moves these amounts out of the screen's container, its network or the area. False where the area has no part. */
    default boolean pull(Screen screen, Map<String, Long> materials) {
        return false;
    }
}
