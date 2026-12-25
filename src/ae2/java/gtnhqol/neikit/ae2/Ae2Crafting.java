package gtnhqol.neikit.ae2;

import appeng.api.networking.security.IActionSource;
import appeng.menu.me.items.CraftingTermMenu;
import gtnhqol.neikit.preparation.Preparation;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;
//#if 1.20.1
import net.minecraft.world.inventory.CraftingContainer;
//#else
import java.util.ArrayList;
import net.minecraft.world.item.crafting.CraftingInput;
//#endif

/** Lets AE2's crafting terminals use the Preparation Area. The mixins call in here. */
public final class Ae2Crafting {

    /** The player whose recipe is being put into the grid right now. */
    private static final ThreadLocal<WeakReference<ServerPlayer>> FILLING = new ThreadLocal<>();

    private Ae2Crafting() {
    }

    //#if 1.20.1
    /**
     * A staged item for the grid slot the terminal is about to restock while crafting: the same item, or another one
     * the recipe takes with the same result. Empty to leave it to the network.
     */
    public static ItemStack refill(IActionSource source, Level level, Recipe<CraftingContainer> recipe, ItemStack output,
            CraftingContainer grid, ItemStack template, int slot) {
        ServerPlayer player = crafter(source, template);
        if (player == null || slot < 0 || slot >= grid.getContainerSize()
                || !recipe.getRemainingItems(grid).get(slot).isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack original = grid.getItem(slot);
        try {
            return Preparation.takeStaged(player, stack -> ItemStack.isSameItemSameTags(stack, template), stack -> {
                grid.setItem(slot, stack.copyWithCount(1));
                return recipe.matches(grid, level)
                        && ItemStack.matches(output, recipe.assemble(grid, level.registryAccess()));
            });
        } finally {
            grid.setItem(slot, original);
        }
    }
    //#else
    /**
     * A staged item for the grid slot the terminal is about to restock while crafting: the same item, or another one
     * the recipe takes with the same result. Empty to leave it to the network.
     */
    public static ItemStack refill(IActionSource source, Level level, Recipe<CraftingInput> recipe, ItemStack output,
            List<ItemStack> grid, ItemStack template, int slot) {
        ServerPlayer player = crafter(source, template);
        if (player == null || slot < 0 || slot >= grid.size() || grid.size() != 9
                || !(recipe instanceof CraftingRecipe crafting)) {
            return ItemStack.EMPTY;
        }
        CraftingInput.Positioned positioned = CraftingInput.ofPositioned(3, 3, grid);
        CraftingInput input = positioned.input();
        int x = slot % 3 - positioned.left();
        int y = slot / 3 - positioned.top();
        if (x < 0 || y < 0 || x >= input.width() || y >= input.height()
                || !crafting.getRemainingItems(input).get(x + y * input.width()).isEmpty()) {
            return ItemStack.EMPTY;
        }
        return Preparation.takeStaged(player, stack -> ItemStack.isSameItemSameComponents(stack, template), stack -> {
            List<ItemStack> changed = new ArrayList<>(grid);
            changed.set(slot, stack.copyWithCount(1));
            CraftingInput next = CraftingInput.of(3, 3, changed);
            return recipe.matches(next, level) && ItemStack.matches(output, assemble(recipe, next, level));
        });
    }
    //#endif

    //#if 1.21.1
    private static ItemStack assemble(Recipe<CraftingInput> recipe, CraftingInput input, Level level) {
        return recipe.assemble(input, level.registryAccess());
    }
    //#elif >=26.1.2
    private static ItemStack assemble(Recipe<CraftingInput> recipe, CraftingInput input, Level level) {
        return recipe.assemble(input);
    }
    //#endif

    /**
     * The player at their own crafting terminal, when the slot would be left empty. A slot that keeps an item would
     * send the staged one straight into the network.
     */
    private static ServerPlayer crafter(IActionSource source, ItemStack template) {
        if (template == null || template.getCount() != 1
                || !(source.player().orElse(null) instanceof ServerPlayer player)) {
            return null;
        }
        return player.containerMenu instanceof CraftingTermMenu menu && menu.getActionSource() == source ? player : null;
    }

    public static void filling(ServerPlayer player) {
        if (player == null) FILLING.remove();
        else FILLING.set(new WeakReference<>(player));
    }

    /** A staged item for an empty grid slot of the recipe being put in, or empty. */
    public static ItemStack fill(Ingredient ingredient) {
        WeakReference<ServerPlayer> ref = FILLING.get();
        ServerPlayer player = ref == null ? null : ref.get();
        if (player == null || !player.isAlive() || player.hasDisconnected()) return ItemStack.EMPTY;
        return Preparation.takeStaged(player, ingredient::test, stack -> false);
    }

    /** Marks slots that staged items cover as neither missing nor to be autocrafted. Each item covers one slot. */
    public static void countStaged(Map<Integer, Ingredient> ingredients, Set<Integer> missing, Set<Integer> craftable) {
        List<ItemStack> staged = Preparation.shownStaged.get();
        if (staged.isEmpty()) return;
        int[] used = new int[staged.size()];
        ingredients.forEach((slot, ingredient) -> {
            if (!missing.contains(slot) && !craftable.contains(slot)) return;
            for (int i = 0; i < staged.size(); i++) {
                if (used[i] < staged.get(i).getCount() && ingredient.test(staged.get(i))) {
                    used[i]++;
                    missing.remove(slot);
                    craftable.remove(slot);
                    return;
                }
            }
        });
    }
}
