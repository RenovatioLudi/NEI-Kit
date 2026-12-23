package gtnhqol.neikit.client;

import gtnhqol.neikit.core.Recipe;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

/** What NEI Kit needs from the recipe viewer. Implemented on NEI Rewrite; absent without it. */
public interface Viewer {

    /** The tracked bookmark group, taken from the last crafting tree the player opened. */
    interface Selection {
        boolean alive();

        /** The crafting tree's "inventory snapshot" button. */
        boolean snapshot();

        boolean crafting();

        /** Changes whenever the group's recipes or amounts change, or the tree is reopened. */
        Object version();

        /** The chain's recipes in craft order with NEI's craft counts for this stock. Null without output recipes. */
        Chain chain(Map<String, Long> stock);
    }

    record Chain(List<Recipe> recipes, Map<String, Long> missing) {}

    /** Picks up a tree the player has open. Returns {@code previous} while nothing new is open. */
    Selection selected(Selection previous);

    /** The id NEI counts this stack under. */
    String id(ItemStack stack);

    ItemStack stack(String id);

    /** The id a fluid is counted under, amounts in mB. */
    String fluidId(Fluid fluid);

    /** True when the viewer can take items out of this screen's container. */
    boolean canPull(Screen screen);

    /** The viewer's "pull materials" key. */
    KeyMapping pullKey();

    boolean isFluid(String id);

    /** NEI's short form of a large number. */
    String shortNumber(long value);

    /** The recipe category's title as shown to the player. */
    String title(String category);

    /** Blocks that run recipes of a category, as item stacks. Learned from the recipes seen in chains. */
    List<ItemStack> catalysts(String category);

    /** The crafting-mode bookmark group under the mouse, or null. */
    Selection hoveredGroup(double mouseX, double mouseY);

    /** The group of the crafting tree open over this screen, or null. */
    Selection tree(Screen screen);

    /** True while the player types in one of the viewer's text fields. */
    boolean typing();

    /** The viewer's own "pull materials" for a whole group; {@code missing} leaves out what is already carried. */
    void pullGroup(Selection group, boolean missing);

    /** Moves up to these amounts into the player's inventory from the open container. */
    void pull(Map<String, Long> amounts);
}
