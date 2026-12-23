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

    /** Moves these amounts out of the screen's container or out of the area. False where the area has no part. */
    default boolean pull(Screen screen, Map<String, Long> materials) {
        return false;
    }
}
