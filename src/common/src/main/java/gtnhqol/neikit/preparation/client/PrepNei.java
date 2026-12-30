package gtnhqol.neikit.preparation.client;

import codechicken.nei.NEIConfig;
import codechicken.nei.api.API;
import codechicken.nei.api.BarButton;
import codechicken.nei.api.CraftingGrid;
import codechicken.nei.api.IBookmarkContainerHandler;
import codechicken.nei.api.RecipeButton;
import codechicken.nei.api.RecipeTransferHandler;
import codechicken.nei.recipe.RecipeView;
import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Compat;
import gtnhqol.neikit.client.Viewer;
import gtnhqol.neikit.core.Settings;
import gtnhqol.neikit.preparation.PrepMenu;
import gtnhqol.neikit.preparation.PrepPackets;
import gtnhqol.neikit.preparation.Preparation;
import gtnhqol.neikit.preparation.Terminals;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The area's hooks into NEI Rewrite: pulling from chests goes through the server so it can fill the area, and NEI's
 * crafting button works in the area's grid with stored items.
 */
final class PrepNei {

    private PrepNei() {
    }

    static boolean panelShown() {
        try {
            return NEIConfig.PANEL_ENABLED.getAsBoolean();
        } catch (LinkageError e) {
            return true;
        }
    }

    /** NEI's "scroll to move items" setting. */
    static boolean wheel() {
        try {
            return NEIConfig.WHEEL_TRANSFER.getAsBoolean();
        } catch (LinkageError e) {
            return false;
        }
    }

    // The last chest pull sent to the server, to be redone NEI's way if the server refuses it.
    private static final Map<Class<?>, IBookmarkContainerHandler> OWN = new HashMap<>();
    private static AbstractContainerScreen<?> sentFrom;
    private static List<ItemStack> sent = List.of();

    /** Takes these amounts from an open chest or from the area's stored items. */
    static void pull(AbstractContainerScreen<?> screen, List<ItemStack> items) {
        if (screen instanceof PrepScreen) {
            pullStored(screen.getMenu().containerId, items);
        } else {
            sentFrom = screen;
            sent = List.copyOf(items);
            pullChest(screen.getMenu(), items);
        }
    }

    /** The server leaves this container alone; NEI's own handler moves the items by clicking. */
    static void refused(int window) {
        AbstractContainerScreen<?> screen = sentFrom;
        sentFrom = null;
        if (screen == null || screen.getMenu().containerId != window
                || Compat.screen(Minecraft.getInstance()) != screen || !screen.getMenu().getCarried().isEmpty()) {
            return;
        }
        IBookmarkContainerHandler own = OWN.get(screen.getClass());
        if (own != null) own.pullBookmarkItemsFromContainer(screen, sent);
    }

    static boolean wheelSwapped() {
        try {
            return NEIConfig.WHEEL_TRANSFER_INVERT.getAsBoolean();
        } catch (LinkageError e) {
            return false;
        }
    }

    static void register() {
        API.registerBookmarkContainerHandler(PrepScreen.class, new IBookmarkContainerHandler() {
            @Override
            public List<ItemStack> getStorageStacks(AbstractContainerScreen<?> screen) {
                List<ItemStack> stored = PrepClient.INSTANCE.area(screen);
                return stored == null ? List.of() : stored;
            }

            @Override
            public void pullBookmarkItemsFromContainer(AbstractContainerScreen<?> screen, List<ItemStack> items) {
                pullStored(screen.getMenu().containerId, items);
            }
        });
        try {
            recipeScreenButton();
        } catch (LinkageError e) {
            NeiKit.LOGGER.warn("This NEI version has no button bar to add to", e);
        }
        chests(ContainerScreen.class);
        chests(ShulkerBoxScreen.class);
        // NEI's craft key then works in the area's grid, with inventory items, and so does its "Require Shift" preview.
        CraftingGrid grid = new CraftingGrid(PrepMenu.RESULT, PrepMenu.GRID, 3, 3);
        API.addCraftingGrid(menu -> menu instanceof PrepMenu ? grid : null);
        // The "+" stays with this handler, which also uses the stored items.
        API.registerRecipeTransferHandler(PrepMenu.class, new RecipeTransferHandler() {
            @Override
            public boolean canTransfer(AbstractContainerMenu menu, RecipeView recipe) {
                return menu instanceof PrepMenu area && PrepTransfer.plan(area, recipe) != null;
            }

            @Override
            public String transfer(AbstractContainerMenu menu, Player player, RecipeView recipe, boolean most) {
                int[] args = menu instanceof PrepMenu area ? PrepTransfer.plan(area, recipe) : null;
                if (args == null) return I18n.get("nei.transfer.place_failed");
                args[1] = most ? 64 : 1;
                PrepClient.send(PrepPackets.FILL, args);
                return null;
            }
        });
    }

    // NEI draws its recipe screen over the screen's own widgets, the area's button among them.
    private static void recipeScreenButton() {
        API.addBarButton(new BarButton() {
            @Override
            public boolean shows(Screen screen) {
                return screen instanceof AbstractContainerScreen<?> && PrepClient.INSTANCE.available()
                        && !API.getVisibleRecipes().isEmpty();
            }

            @Override
            public RecipeButton.Texture texture(Screen screen, boolean hovered) {
                String chest = "textures/gui/chest_" + NeiKit.settings.pullPriority.name().toLowerCase(Locale.ROOT);
                return new RecipeButton.Texture(NeiKit.id(chest + ".png"), 0, 0, 12, 12, 12, 12, 0xFFFFFFFF);
            }

            @Override
            public List<Component> tooltip(Screen screen) {
                return PrepButton.lines();
            }

            @Override
            public void onClick(Screen screen, int mouseButton) {
                if (mouseButton != 0) return;
                //#if <=1.21.1
                PrepButton.press(Screen.hasControlDown());
                //#else
                PrepButton.press(Minecraft.getInstance().hasControlDown());
                //#endif
            }
        });
    }

    /** Puts this mod in front of NEI's own chest handler, which still runs when the server has no area. */
    private static void chests(Class<? extends AbstractContainerScreen<?>> type) {
        IBookmarkContainerHandler own = handler(type);
        if (own == null) return;
        OWN.put(type, own);
        API.registerBookmarkContainerHandler(type, new IBookmarkContainerHandler() {
            @Override
            public List<ItemStack> getStorageStacks(AbstractContainerScreen<?> screen) {
                return own.getStorageStacks(screen);
            }

            // What goes into the area needs no free inventory slot. An older NEI never asks this.
            @Override
            public boolean needsInventoryRoom(AbstractContainerScreen<?> screen) {
                boolean area = PrepClient.INSTANCE.available()
                        && NeiKit.settings.pullPriority != Settings.PullPriority.PLAYER_ONLY;
                return !area && own.needsInventoryRoom(screen);
            }

            @Override
            public void pullBookmarkItemsFromContainer(AbstractContainerScreen<?> screen, List<ItemStack> items) {
                if (PrepClient.INSTANCE.available()) pull(screen, items);
                else own.pullBookmarkItemsFromContainer(screen, items);
            }
        });
    }

    // NEI has no call that hands out the handler it has for a screen.
    private static IBookmarkContainerHandler handler(Class<?> type) {
        try {
            Field field = Class.forName("codechicken.nei.client.ContainerPull", true, PrepNei.class.getClassLoader())
                    .getDeclaredField("HANDLERS");
            field.setAccessible(true);
            return (IBookmarkContainerHandler) ((Map<?, ?>) field.get(null)).get(type);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            NeiKit.LOGGER.warn("Could not reach NEI's chest handler; its pulls go straight to the inventory", e);
            return null;
        }
    }

    private static void pullChest(AbstractContainerMenu menu, List<ItemStack> items) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        List<Terminals.Entry> held = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container != player.getInventory()) add(held, slot.index, slot.getItem());
        }
        ask(menu.containerId, held, items);
    }

    /** Takes these amounts from an ME terminal's network. */
    static void pullTerminal(AbstractContainerMenu menu, List<ItemStack> items) {
        // The terminal numbers its entries from zero up.
        ask(menu.containerId, Preparation.terminals.entries(menu).stream()
                .filter(entry -> entry.serial() <= Integer.MAX_VALUE).toList(), items);
    }

    private static void pullStored(int window, List<ItemStack> items) {
        List<Terminals.Entry> held = new ArrayList<>();
        for (int i = 0; i < PrepClient.SIZE; i++) add(held, i, PrepClient.INSTANCE.stack(i));
        ask(window, held, items);
    }

    /** One entry per kind of item: the server takes a kind from all the slots that hold it. */
    private static void add(List<Terminals.Entry> held, int number, ItemStack stack) {
        if (stack.isEmpty()) return;
        for (int i = 0; i < held.size(); i++) {
            Terminals.Entry entry = held.get(i);
            if (PrepTransfer.same(entry.stack(), stack)) {
                held.set(i, new Terminals.Entry(entry.serial(), entry.stack(), entry.amount() + stack.getCount()));
                return;
            }
        }
        held.add(new Terminals.Entry(number, stack, stack.getCount()));
    }

    /**
     * Sends the numbers and amounts that make up the wanted stacks: the very same item first, then others NEI counts
     * as that item, such as a used tool.
     */
    private static void ask(int window, List<Terminals.Entry> held, List<ItemStack> wanted) {
        Viewer viewer = Client.viewer();
        List<Integer> pairs = new ArrayList<>();
        for (ItemStack stack : wanted) {
            String id = viewer == null ? null : viewer.id(stack);
            int left = stack.getCount();
            for (boolean exact : new boolean[] {true, false}) {
                for (Terminals.Entry entry : held) {
                    if (left <= 0) break;
                    if (PrepTransfer.same(entry.stack(), stack) != exact
                            || !exact && (id == null || !id.equals(viewer.id(entry.stack())))) {
                        continue;
                    }
                    int count = (int) Math.min(left, entry.amount());
                    pairs.add((int) entry.serial());
                    pairs.add(count);
                    left -= count;
                }
            }
        }
        sendPull(window, pairs);
    }

    private static void sendPull(int window, List<Integer> pairs) {
        // 256 items a packet.
        for (int start = 0; start < pairs.size(); start += 512) {
            List<Integer> part = pairs.subList(start, Math.min(pairs.size(), start + 512));
            int[] args = new int[2 + part.size()];
            args[0] = window;
            args[1] = NeiKit.settings.pullPriority.ordinal();
            for (int i = 0; i < part.size(); i++) args[2 + i] = part.get(i);
            PrepClient.send(PrepPackets.PULL, args);
        }
    }
}
