package gtnhqol.neikit.preparation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
//#if >=1.21.1
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
//#endif

/**
 * The area's vanilla slots: the chest slot, a crafting table and the player's inventory. The stored items are not menu
 * slots; the screen draws them and takes them with {@link PrepPackets#TAKE}. The menu has no registered menu type, so
 * that the mod adds nothing to the registries and stays optional on both sides.
 */
public final class PrepMenu extends AbstractContainerMenu {
    public static final int CHEST = 0;
    public static final int RESULT = 1;
    public static final int GRID = 2;
    public static final int INVENTORY = 11;
    public static final int HOTBAR = 38;
    public static final int END = 47;

    final Container chest;
    final TransientCraftingContainer grid;
    final ResultContainer result = new ResultContainer();
    final Player player;
    /** Null on the client. */
    final Stock stock;

    /** The server's menu. */
    PrepMenu(int id, Inventory inventory, Stock stock) {
        this(id, inventory, stock, stock.chest, () -> stock.used() == 0);
    }

    /** The client's menu; {@code empty} says whether nothing is stored, so the chests may be taken out. */
    public PrepMenu(int id, Inventory inventory, BooleanSupplier empty) {
        this(id, inventory, null, new SimpleContainer(1) {
            @Override
            public int getMaxStackSize() {
                return Stock.CHESTS;
            }
        }, empty);
    }

    private PrepMenu(int id, Inventory inventory, Stock stock, Container chest, BooleanSupplier empty) {
        super(null, id);
        this.stock = stock;
        this.chest = chest;
        this.player = inventory.player;
        grid = new TransientCraftingContainer(this, 3, 3);
        // Positions are those of the screen: the item's corner inside its 18x18 slot.
        addSlot(new AreaSlot(chest, 0, 198, 23) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return Stock.isChest(stack);
            }

            @Override
            public boolean mayPickup(Player who) {
                return empty.getAsBoolean();
            }

            @Override
            public int getMaxStackSize() {
                return Stock.CHESTS;
            }

            @Override
            public int getMaxStackSize(ItemStack stack) {
                return Math.min(Stock.CHESTS, stack.getMaxStackSize());
            }
        });
        addSlot(new ResultSlot(player, grid, result, 0, 198, 180));
        for (int i = 0; i < 9; i++) addSlot(new AreaSlot(grid, i, 180 + i % 3 * 18, 111 + i / 3 * 18));
        for (int i = 0; i < 27; i++) addSlot(new AreaSlot(inventory, 9 + i, 8 + i % 9 * 18, 149 + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new AreaSlot(inventory, i, 8 + i * 18, 207));
    }

    private static class AreaSlot extends Slot {
        AreaSlot(Container container, int index, int x, int y) {
            //#if >=26.4
            super(container, index, x, y, section(container, index));
            //#else
            super(container, index, x, y);
            //#endif
        }

        //#if >=26.4
        private static Slot.Section section(Container container, int index) {
            if (container instanceof Inventory) return index < 9 ? Slot.Section.HOTBAR : Slot.Section.INVENTORY;
            return container instanceof TransientCraftingContainer ? Slot.Section.INPUT : Slot.Section.CONTAINER;
        }
        //#endif
    }

    /** Throws a stack out in front of the player. */
    static void drop(Player who, ItemStack stack) {
        //#if >=26.3
        who.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
        //#else
        who.drop(stack, false);
        //#endif
    }

    // The menu stays open after death until the player entity is removed, and the grid and the cursor are dropped
    // then. From 26.1.2, closing it at death puts them into the dead player's inventory, which respawning throws away.
    @Override
    public boolean stillValid(Player who) {
        return true;
    }

    // A click already on its way when the player dies would move items into that inventory. Preparation refuses the
    // mod's own requests from a dead player.
    @Override
    //#if >=26.1.2
    public void clicked(int slot, int button, net.minecraft.world.inventory.ContainerInput input, Player who) {
    //#else
    public void clicked(int slot, int button, net.minecraft.world.inventory.ClickType input, Player who) {
    //#endif
        // Ctrl+drop on the result throws out one craft, like the drop key alone.
        //#if >=26.1.2
        if (slot == RESULT && input == net.minecraft.world.inventory.ContainerInput.THROW) button = 0;
        //#else
        if (slot == RESULT && input == net.minecraft.world.inventory.ClickType.THROW) button = 0;
        //#endif
        if (who.isAlive()) super.clicked(slot, button, input, who);
    }

    @Override
    public void slotsChanged(Container container) {
        if (container != grid || !(player instanceof ServerPlayer server)) return;
        result.setItem(0, craft(server, stacks(grid)));
        broadcastChanges();
    }

    static List<ItemStack> stacks(Container container) {
        List<ItemStack> stacks = new ArrayList<>(container.getContainerSize());
        for (int i = 0; i < container.getContainerSize(); i++) stacks.add(container.getItem(i));
        return stacks;
    }

    /** What these nine stacks craft, or empty. */
    ItemStack craft(ServerPlayer server, List<ItemStack> nine) {
        //#if >=26.1.2
        CraftingInput input = CraftingInput.of(3, 3, nine);
        Optional<RecipeHolder<CraftingRecipe>> found = server.level().getServer().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, server.level());
        if (found.isEmpty() || !result.setRecipeUsed(server, found.get())) return ItemStack.EMPTY;
        ItemStack made = found.get().value().assemble(input);
        return made.isItemEnabled(server.level().enabledFeatures()) ? made : ItemStack.EMPTY;
        //#elif >=1.21.1
        CraftingInput input = CraftingInput.of(3, 3, nine);
        Optional<RecipeHolder<CraftingRecipe>> found = server.getServer().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, server.level());
        if (found.isEmpty() || !result.setRecipeUsed(server.level(), server, found.get())) return ItemStack.EMPTY;
        ItemStack made = found.get().value().assemble(input, server.level().registryAccess());
        return made.isItemEnabled(server.level().enabledFeatures()) ? made : ItemStack.EMPTY;
        //#else
        net.minecraft.core.NonNullList<ItemStack> list = net.minecraft.core.NonNullList.withSize(9, ItemStack.EMPTY);
        for (int i = 0; i < 9; i++) list.set(i, nine.get(i));
        TransientCraftingContainer input = new TransientCraftingContainer(this, 3, 3, list);
        Optional<CraftingRecipe> found = server.getServer().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, server.level());
        if (found.isEmpty() || !result.setRecipeUsed(server.level(), server, found.get())) return ItemStack.EMPTY;
        return found.get().assemble(input, server.level().registryAccess());
        //#endif
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (stock != null && player instanceof ServerPlayer server) stock.commit(server);
    }

    // A click made against an old view of the menu is answered with this instead of broadcastChanges. The chest
    // slot has to be saved after those too, or a disconnect right after could double or lose the chests.
    @Override
    public void broadcastFullState() {
        super.broadcastFullState();
        if (stock != null && player instanceof ServerPlayer server) stock.commit(server);
    }

    @Override
    public void removed(Player who) {
        super.removed(who);
        if (who instanceof ServerPlayer server) {
            // Back to the inventory, or dropped when the player has died or left.
            clearContainer(who, grid);
            stock.commit(server);
        }
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index != RESULT && slot.index != CHEST && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public ItemStack quickMoveStack(Player who, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (index == RESULT) {
            // Only a result that fits as a whole is crafted.
            if (!fitsInventory(stack)) return ItemStack.EMPTY;
            //#if >=26.1.2
            stack.getItem().onCraftedBy(stack, who);
            //#else
            stack.getItem().onCraftedBy(stack, who.level(), who);
            //#endif
            if (!moveItemStackTo(stack, INVENTORY, END, true)) return ItemStack.EMPTY;
            slot.onQuickCraft(stack, before);
        } else if (index == CHEST || index < INVENTORY) {
            if (!moveItemStackTo(stack, INVENTORY, END, false)) return ItemStack.EMPTY;
        } else if (!intoChestSlot(stack)) {
            boolean moved = index < HOTBAR ? moveItemStackTo(stack, HOTBAR, END, false)
                    : moveItemStackTo(stack, INVENTORY, HOTBAR, false);
            if (!moved) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(who, stack);
        return before;
    }

    private boolean fitsInventory(ItemStack stack) {
        int room = 0;
        for (int i = INVENTORY; i < END; i++) {
            Slot slot = slots.get(i);
            ItemStack held = slot.getItem();
            if (held.isEmpty()) room += slot.getMaxStackSize(stack);
            else if (Items.same(held, stack)) room += Math.max(0, slot.getMaxStackSize(held) - held.getCount());
        }
        return room >= stack.getCount();
    }

    // Not moveItemStackTo: it would merge past the slot's limit of 32 on some versions.
    private boolean intoChestSlot(ItemStack stack) {
        Slot slot = slots.get(CHEST);
        if (!Stock.isChest(stack)) return false;
        ItemStack held = slot.getItem();
        // As in the original, shift-click may add chests while items are stored.
        if (!held.isEmpty() && !Items.same(held, stack)) return false;
        int move = Math.min(stack.getCount(), slot.getMaxStackSize(stack) - held.getCount());
        if (move <= 0) return false;
        slot.setByPlayer(stack.copyWithCount(held.getCount() + move));
        stack.shrink(move);
        return true;
    }
}
