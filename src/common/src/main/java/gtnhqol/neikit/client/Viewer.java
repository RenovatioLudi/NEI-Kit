package gtnhqol.neikit.client;

import gtnhqol.neikit.core.Recipe;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
//#if <=1.21.1
import net.minecraft.client.gui.GuiGraphics;
//#else
import net.minecraft.client.gui.GuiGraphicsExtractor;
//#endif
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

    /** A line in a bookmark group's hotkey list. */
    record Hint(String keys, String text) {}

    /** A recipe tab, by the id the viewer orders and hides it under. */
    record Tab(String id, String title) {}

    /** What the viewer asks this mod. */
    interface Hooks {
        /** The pull key over a bookmark group. True when this mod has dealt with it. */
        boolean pullKey(Screen screen, Selection group, boolean missingOnly);

        List<Hint> groupHotkeys(Selection group);

        /** Stored items that count as if they were in the inventory. */
        List<ItemStack> availableItems();
    }

    void listen(Hooks hooks);

    /** Picks up a tree the player has open. Returns {@code previous} while nothing new is open. */
    Selection selected(Selection previous);

    /** The id NEI counts this stack under. */
    String id(ItemStack stack);

    ItemStack stack(String id);

    /** Draws a stack's icon as the viewer does; vanilla has none for its fluids. False to draw it the vanilla way. */
    //#if <=1.21.1
    boolean icon(GuiGraphics graphics, ItemStack stack, int x, int y);
    //#else
    boolean icon(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y);
    //#endif

    /** The id a fluid is counted under, amounts in mB. */
    String fluidId(Fluid fluid);

    /** True when the viewer can take items out of this screen's container. */
    boolean canPull(Screen screen);

    /** What the viewer reads as this screen's storage, or null. */
    List<ItemStack> storage(Screen screen);

    /** The viewer's "pull materials" key. */
    KeyMapping pullKey();

    boolean isFluid(String id);

    /** NEI's short form of a large number. */
    String shortNumber(long value);

    /** The name this category is kept under, given that name or the title on its tab. */
    String canonical(String category);

    /** The recipe category's title as shown to the player. */
    String title(String category);

    /** Blocks that run recipes of a category, as item stacks. Learned from the recipes seen in chains. */
    List<ItemStack> catalysts(String category);

    /** Redraws an open crafting tree after the stored items changed. */
    void refreshTree();

    /** False when {@link #setRecipeTabs} does nothing, so that tabs have to be hidden through JEI. */
    boolean ordersTabs();

    /** The tabs there are now; empty before recipes load. */
    List<Tab> recipeTabs();

    /** These tabs come first, and those are left out. */
    void setRecipeTabs(List<String> first, Collection<String> hidden);

    /** The group of the crafting tree open over this screen, or null. */
    Selection tree(Screen screen);

    /** True while the player types in one of the viewer's text fields. */
    boolean typing();

    /** The viewer's own "pull materials" for a whole group; {@code missing} leaves out what is already carried. */
    void pullGroup(Selection group, boolean missing);

    /** Pulls what the group needs from the screen's storage beyond {@code held}. False when it couldn't be tried. */
    boolean pullLacking(Screen screen, Selection group, List<ItemStack> held);

    /** Moves up to these amounts into the player's inventory from the open container. */
    void pull(Map<String, Long> amounts);
}
