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

    /** NEI's pull key without modifiers. True when the press is used up. */
    default boolean pullKey(Screen screen, double mouseX, double mouseY) {
        return false;
    }
}
