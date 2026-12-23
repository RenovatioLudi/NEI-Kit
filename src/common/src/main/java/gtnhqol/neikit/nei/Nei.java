package gtnhqol.neikit.nei;

import codechicken.nei.Bookmarks;
import codechicken.nei.api.API;
import codechicken.nei.api.RecipeId;
import codechicken.nei.api.RecipeInfo;
import codechicken.nei.client.NEIKeys;
import codechicken.nei.bookmark.BookmarkGrid;
import codechicken.nei.bookmark.ReadableNumber;
import codechicken.nei.bookmark.TreeGraph;
import codechicken.nei.bookmark.TreeMath;
import codechicken.nei.bookmark.TreeState;
import codechicken.nei.bookmark.TreeStats;
import codechicken.nei.bookmark.TreeView;
import codechicken.nei.item.FluidDisplay;
import codechicken.nei.recipe.RecipeView;
import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Viewer;
import gtnhqol.neikit.core.Recipe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
//#if >=26.1.2
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

/**
 * The only class that touches NEI Rewrite. It uses {@code codechicken.nei.api} where that has the data, and otherwise
 * NEI internals that are not promised to stay: the open tree (two private fields, by reflection), its chain math and
 * stats, bookmark grids, stack ids and the container pull. NEI Rewrite has been asked for API calls to replace them.
 * Any failure turns the feature off with one log line instead of crashing.
 */
public final class Nei implements Viewer {

    /** NEI names the vanilla categories by title. */
    private static final Set<String> WORKBENCH = Set.of("Shaped Crafting", "Shapeless Crafting");

    private Field treeField;
    private Field viewField;
    private Field panelField;
    private Method hoveredGroup;
    private Method containerPull;
    private Method containerAvailable;
    private Method treeFor;
    private Method pullGroup;
    private Object openOverlay;
    private boolean broken;
    private final Map<String, List<ItemStack>> catalysts = new HashMap<>();
    private final Map<RecipeId, Info> infos = new HashMap<>();

    private record Info(String category, boolean found) {}

    public static Viewer create() {
        Nei nei = new Nei();
        try {
            Class<?> events = Class.forName("codechicken.nei.client.NEIClientEvents", false, Nei.class.getClassLoader());
            Class<?> overlay = Class.forName("codechicken.nei.client.CraftingTreeOverlay", false, Nei.class.getClassLoader());
            nei.treeField = accessible(events.getDeclaredField("tree"));
            nei.viewField = accessible(overlay.getDeclaredField("view"));
            nei.panelField = accessible(events.getDeclaredField("BOOKMARKS"));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.warn("This NEI version can't be read; crafting tracking is off", e);
            return null;
        }
        return nei;
    }

    private static Field accessible(Field field) {
        field.setAccessible(true);
        return field;
    }

    private void fail(Throwable cause) {
        if (!broken) NeiKit.LOGGER.warn("This NEI version can't be read; crafting tracking is off", cause);
        broken = true;
    }

    @Override
    public Selection selected(Selection previous) {
        if (broken) return null;
        try {
            Object overlay = treeField.get(null);
            if (overlay == openOverlay) return previous;
            openOverlay = overlay;
            if (overlay == null) return previous;
            TreeView view = (TreeView) viewField.get(overlay);
            return new Tracked(view.grid, view.groupId);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    private final class Tracked implements Selection {
        private final BookmarkGrid grid;
        private final int groupId;
        private final BookmarkGrid.Group group;

        Tracked(BookmarkGrid grid, int groupId) {
            this.grid = grid;
            this.groupId = groupId;
            group = grid.group(groupId);
        }

        @Override
        public boolean alive() {
            return !broken && group != null && grid.groups.get(groupId) == group && Bookmarks.pages().contains(grid)
                    && !grid.groupItems(groupId).isEmpty();
        }

        @Override
        public boolean snapshot() {
            return TreeState.of(group).useInventorySnapshot;
        }

        @Override
        public boolean crafting() {
            return group.crafting;
        }

        @Override
        public Object version() {
            List<Object> version = new ArrayList<>();
            version.add(this);
            for (BookmarkGrid.Item item : grid.groupItems(groupId)) {
                version.add(List.of(item.id, item.amount, item.factor, item.type, String.valueOf(item.recipeId),
                        String.valueOf(item.options), item.chanced, item.catalyst));
            }
            version.add(Set.copyOf(group.collapsedRecipes));
            return version;
        }

        @Override
        public Chain chain(Map<String, Long> stock) {
            try {
                return compute(stock);
            } catch (LinkageError | RuntimeException e) {
                fail(e);
                return null;
            }
        }

        private Chain compute(Map<String, Long> stock) {
            List<BookmarkGrid.Item> held = new ArrayList<>();
            stock.forEach((id, amount) -> held.add(new BookmarkGrid.Item(id, (int) Math.min(amount, Integer.MAX_VALUE), 0)));
            List<BookmarkGrid.Item> items = grid.groupItems(groupId);
            TreeMath math = TreeMath.of(items, held, group.collapsedRecipes);
            if (!math.hasOutputs()) return null;

            Map<String, Long> missing = new LinkedHashMap<>();
            TreeGraph graph = new TreeGraph();
            graph.rebuild(math);
            List<TreeStats.Block> blocks = TreeStats.of(math, graph, true,
                    EnumSet.of(TreeStats.Section.INGREDIENTS_NEEDED), (item, recipe) -> "");
            for (TreeStats.Block block : blocks) {
                for (TreeStats.Entry entry : block.entries()) {
                    missing.merge(entry.itemId(), entry.amount(), Long::sum);
                }
            }

            Map<String, List<BookmarkGrid.Item>> byRecipe = new LinkedHashMap<>();
            for (BookmarkGrid.Item item : items) {
                if (item.recipeId != null && item.type != 0) {
                    byRecipe.computeIfAbsent(item.recipeId, key -> new ArrayList<>()).add(item);
                }
            }
            // The order of the bookmarks, as in the original. The plan and the pull sort by dependency themselves.
            List<Recipe> recipes = new ArrayList<>();
            for (String key : byRecipe.keySet()) {
                List<BookmarkGrid.Item> slots = byRecipe.get(key);
                List<Recipe.Input> inputs = new ArrayList<>();
                List<Recipe.Output> outputs = new ArrayList<>();
                for (BookmarkGrid.Item slot : slots) {
                    if (slot.type == 1) {
                        outputs.add(new Recipe.Output(slot.id, slot.factor, slot.chanced));
                    } else if (slot.factor > 0) {
                        List<String> options = new ArrayList<>();
                        options.add(slot.id);
                        if (slot.options != null) {
                            slot.options.stream().filter(option -> !option.equals(slot.id)).forEach(options::add);
                        }
                        inputs.add(new Recipe.Input(options, slot.factor, !slot.catalyst));
                    }
                }
                if (outputs.isEmpty()) continue;
                String category = category(outputs.get(0).id(), key);
                recipes.add(new Recipe(outputs.get(0).id() + '\n' + key, category, title(category),
                        WORKBENCH.contains(category), math.runs(key), inputs, outputs));
            }
            return new Chain(recipes, missing);
        }
    }

    /** The recipe's category, and remembers its catalysts for machine markers. */
    private String category(String item, String key) {
        RecipeId id = new RecipeId(item, key);
        Info info = infos.get(id);
        if (info == null || !info.found()) {
            RecipeInfo recipe = API.findRecipe(id).orElse(null);
            info = recipe == null ? new Info("", false) : new Info(recipe.type(), true);
            if (recipe != null) catalysts.put(recipe.type(), recipe.catalysts());
            infos.put(id, info);
        }
        return info.category();
    }

    @Override
    public List<ItemStack> catalysts(String category) {
        List<ItemStack> known = catalysts.get(category);
        if (known != null && !known.isEmpty()) return known;
        List<ItemStack> registered = API.catalystsFor(category);
        return registered.isEmpty() ? Client.tabMachines(category) : registered;
    }

    @Override
    public String title(String category) {
        return category.isEmpty() ? "" : RecipeView.displayTitle(category);
    }

    @Override
    public String id(ItemStack stack) {
        return FluidDisplay.idOf(stack);
    }

    @Override
    public ItemStack stack(String id) {
        ItemStack known = FluidDisplay.stackOf(id);
        if (!known.isEmpty()) return known;
        // NEI's lookup leaves out plain items, whose id is just the registry name.
        //#if >=26.1.2
        Identifier name = Identifier.tryParse(id);
        //#else
        ResourceLocation name = ResourceLocation.tryParse(id);
        //#endif
        return name == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(name).map(ItemStack::new).orElse(known);
    }

    @Override
    public String fluidId(Fluid fluid) {
        return FluidDisplay.idOf(fluid);
    }

    @Override
    public boolean canPull(Screen screen) {
        try {
            if (containerAvailable == null) {
                containerAvailable = containerPullClass().getDeclaredMethod("available", Screen.class);
                containerAvailable.setAccessible(true);
            }
            return (Boolean) containerAvailable.invoke(null, screen);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.debug("Could not ask NEI whether this container can be pulled from", e);
            return false;
        }
    }

    @Override
    public KeyMapping pullKey() {
        try {
            return NEIKeys.PULL_ITEMS;
        } catch (LinkageError e) {
            return null;
        }
    }

    private static Class<?> containerPullClass() throws ClassNotFoundException {
        return Class.forName("codechicken.nei.client.ContainerPull", false, Nei.class.getClassLoader());
    }

    @Override
    public boolean isFluid(String id) {
        return FluidDisplay.isFluidId(id);
    }

    @Override
    public String shortNumber(long value) {
        return ReadableNumber.wide(value);
    }

    @Override
    public Selection hoveredGroup(double mouseX, double mouseY) {
        if (broken) return null;
        try {
            Object panel = panelField.get(null);
            if (hoveredGroup == null) hoveredGroup = panel.getClass().getMethod("hoveredGroup", double.class, double.class);
            int group = (Integer) hoveredGroup.invoke(panel, mouseX, mouseY);
            if (group < 0) return null;
            Tracked tracked = new Tracked(Bookmarks.grid(), group);
            return tracked.group != null && tracked.group.crafting ? tracked : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    @Override
    public Selection tree(Screen screen) {
        if (broken) return null;
        try {
            if (treeFor == null) {
                treeFor = Class.forName("codechicken.nei.client.NEIClientEvents", false, Nei.class.getClassLoader())
                        .getDeclaredMethod("treeFor", Screen.class);
                treeFor.setAccessible(true);
            }
            Object overlay = treeFor.invoke(null, screen);
            if (overlay == null) return null;
            TreeView view = (TreeView) viewField.get(overlay);
            return new Tracked(view.grid, view.groupId);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    @Override
    public boolean typing() {
        try {
            return API.isTyping();
        } catch (LinkageError e) {
            return false;
        }
    }

    @Override
    public void pullGroup(Selection group, boolean missing) {
        if (!(group instanceof Tracked tracked)) return;
        try {
            if (pullGroup == null) {
                pullGroup = containerPullClass().getDeclaredMethod("pullGroup", int.class, boolean.class);
                pullGroup.setAccessible(true);
            }
            pullGroup.invoke(null, tracked.groupId, missing);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.warn("Could not pull materials through NEI", e);
        }
    }

    @Override
    public void pull(Map<String, Long> amounts) {
        try {
            if (containerPull == null) {
                containerPull = containerPullClass().getDeclaredMethod("pull", List.class, Set.class, boolean.class);
                containerPull.setAccessible(true);
            }
            List<BookmarkGrid.Item> items = new ArrayList<>();
            amounts.forEach((id, amount) ->
                    items.add(new BookmarkGrid.Item(id, (int) Math.min(amount, Integer.MAX_VALUE), 0)));
            containerPull.invoke(null, items, Set.of(), false);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.warn("Could not pull materials through NEI", e);
        }
    }
}
