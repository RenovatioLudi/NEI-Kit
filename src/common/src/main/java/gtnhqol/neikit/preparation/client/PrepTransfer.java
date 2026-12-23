package gtnhqol.neikit.preparation.client;

import codechicken.nei.recipe.RecipeView;
import gtnhqol.neikit.preparation.PrepMenu;
import gtnhqol.neikit.preparation.PrepPackets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** Picks, for each grid slot of a crafting recipe, a stack the player has: stored first, then grid and inventory. */
final class PrepTransfer {

    private PrepTransfer() {
    }

    static boolean same(ItemStack a, ItemStack b) {
        //#if >=1.21.1
        return ItemStack.isSameItemSameComponents(a, b);
        //#else
        return ItemStack.isSameItemSameTags(a, b);
        //#endif
    }

    // A recipe option without data of its own accepts any stack of the item.
    private static boolean accepts(ItemStack option, ItemStack stack) {
        //#if >=1.21.1
        if (option.getComponentsPatch().isEmpty()) return option.getItem() == stack.getItem();
        //#else
        if (!option.hasTag()) return option.getItem() == stack.getItem();
        //#endif
        return same(option, stack);
    }

    private static final class Supply {
        final int from;
        final int index;
        final ItemStack stack;
        int left;

        Supply(int from, int index, ItemStack stack) {
            this.from = from;
            this.index = index;
            this.stack = stack;
            left = stack.getCount();
        }
    }

    /** The FILL packet's arguments, or null when the recipe can't be laid out from what the player has. */
    static int[] plan(PrepMenu menu, RecipeView recipe) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || recipe.crafting() == RecipeView.Crafting.NONE || !menu.getCarried().isEmpty()) return null;
        List<Supply> supplies = new ArrayList<>();
        for (int i = 0; i < PrepClient.SIZE; i++) {
            ItemStack stack = PrepClient.INSTANCE.stack(i);
            if (!stack.isEmpty()) supplies.add(new Supply(PrepPackets.STORED, i, stack));
        }
        for (int i = 0; i < 9; i++) {
            ItemStack stack = menu.slots.get(PrepMenu.GRID + i).getItem();
            if (!stack.isEmpty()) supplies.add(new Supply(PrepPackets.GRID, i, stack));
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) supplies.add(new Supply(PrepPackets.INVENTORY, i, stack));
        }

        int[] args = new int[20];
        args[0] = menu.containerId;
        args[1] = 1;
        boolean shapeless = recipe.crafting() == RecipeView.Crafting.SHAPELESS;
        int next = 0;
        boolean any = false;
        for (RecipeView.SlotView slot : recipe.slots()) {
            if (slot.output() || slot.options().isEmpty()) continue;
            int cell = shapeless ? next++ : slot.gy() * 3 + slot.gx();
            if (cell < 0 || cell > 8 || !shapeless && (slot.gx() < 0 || slot.gx() > 2)) return null;
            Supply found = find(supplies, slot.options());
            if (found == null || args[2 + cell * 2] != PrepPackets.NONE) return null;
            found.left--;
            args[2 + cell * 2] = found.from;
            args[3 + cell * 2] = found.index;
            any = true;
        }
        return any ? args : null;
    }

    private static Supply find(List<Supply> supplies, List<ItemStack> options) {
        for (Supply supply : supplies) {
            if (supply.left <= 0) continue;
            for (ItemStack option : options) {
                if (accepts(option, supply.stack)) return supply;
            }
        }
        return null;
    }
}
