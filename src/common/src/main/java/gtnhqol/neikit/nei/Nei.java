package gtnhqol.neikit.nei;

import codechicken.nei.Bookmarks;
import codechicken.nei.api.API;
import codechicken.nei.api.BookmarkGroup;
import codechicken.nei.api.BookmarkGroupId;
import codechicken.nei.api.ChainPlan;
import codechicken.nei.api.Hotkey;
import codechicken.nei.api.IBookmarkContainerHandler;
import codechicken.nei.api.RecipeId;
import codechicken.nei.api.RecipeInfo;
import codechicken.nei.api.RecipeTab;
import codechicken.nei.bookmark.BookmarkGrid;
import codechicken.nei.bookmark.PullMath;
import codechicken.nei.bookmark.ReadableNumber;
import codechicken.nei.bookmark.TreeState;
import codechicken.nei.client.NEIKeys;
import codechicken.nei.item.FluidDisplay;
import codechicken.nei.recipe.RecipeView;
import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Viewer;
import gtnhqol.neikit.core.Recipe;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
//#if <=1.21.1
import net.minecraft.client.gui.GuiGraphics;
//#else
import net.minecraft.client.gui.GuiGraphicsExtractor;
//#endif
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
//#if >=26.1.2
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

/**
 * The only class that touches NEI Rewrite. It uses {@code codechicken.nei.api} wherever a call exists. For the rest it
 * uses NEI internals that are not promised to stay: the tree's inventory snapshot button, stack ids, the container pull
 * and the short number format. A NEI Rewrite without the calls turns crafting tracking off; any other failure does the
 * same with one log line instead of crashing.
 */
public final class Nei implements Viewer {

    /** The calls added for this mod, which an older NEI Rewrite lacks. */
    private static final List<String> CALLS = List.of("getTreeGroup", "onTreeChanged", "refreshTree", "solveChain",
            "addPullKey", "addGroupHotkeys", "addAvailableItems", "getRecipeTabs", "setRecipeTabs",
            "addCraftingGrid");

    private final boolean calls;
    private boolean broken;
    private Method containerPull;
    private Method containerAvailable;
    private Method containerHandler;
    private Method pullGroup;
    private Method icon;
    private Tracked opened;
    /** NEI's bookmark groups as last read, or null after they changed. */
    private Map<BookmarkGroupId, BookmarkGroup> groups;
    private Object groupsWorld;
    private final Map<String, List<ItemStack>> catalysts = new HashMap<>();
    private final Map<RecipeId, Info> infos = new HashMap<>();

    private record Info(String category, boolean crafting, boolean found, Map<String, String> returns) {}

    /** NEI's own tabs whose recipes are named the same in every language. Configs hold these names, so they stay. */
    private static final Map<String, String> NAMED = Map.of("nei:shaped_crafting", "Shaped Crafting",
            "nei:shapeless_crafting", "Shapeless Crafting", "nei:stonecutting", "Stonecutting",
            "nei:smithing", "Smithing");
    private final Map<String, String> tabTitles = new HashMap<>();
    private final Map<String, String> tabIds = new HashMap<>();
    private long tabsRead;

    private Nei(boolean calls) {
        this.calls = calls;
    }

    public static Viewer create() {
        boolean calls = hasCalls();
        if (!calls) {
            NeiKit.LOGGER.warn("This NEI Rewrite is too old for crafting tracking; update it");
        }
        return new Nei(calls);
    }

    private static boolean hasCalls() {
        try {
            Class<?> api = Class.forName("codechicken.nei.api.API", false, Nei.class.getClassLoader());
            Set<String> names = Arrays.stream(api.getMethods()).map(Method::getName).collect(Collectors.toSet());
            return names.containsAll(CALLS);
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private void fail(Throwable cause) {
        if (!broken) NeiKit.LOGGER.warn("This NEI version can't be read; crafting tracking is off", cause);
        broken = true;
    }

    private boolean tracking() {
        return calls && !broken;
    }

    @Override
    public void listen(Hooks hooks) {
        if (!tracking()) return;
        try {
            API.onTreeChanged(group -> {
                groups = null;
                group.ifPresent(key -> opened = new Tracked(key));
            });
            API.onBookmarksChanged(() -> groups = null);
            API.addPullKey((screen, key, missingOnly) -> {
                groups = null;
                return tracking() && hooks.pullKey(screen, new Tracked(key), missingOnly);
            });
            API.addGroupHotkeys(key -> !tracking() ? List.of() : hooks.groupHotkeys(new Tracked(key)).stream()
                    .map(hint -> new Hotkey(hint.keys(), hint.text())).toList());
            API.addAvailableItems(hooks::availableItems);
        } catch (LinkageError | RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public Selection selected(Selection previous) {
        if (!tracking()) return null;
        if (opened == null) return previous;
        Selection next = opened;
        opened = null;
        return next;
    }

    private BookmarkGroup group(BookmarkGroupId key) {
        // Bookmarks may be kept per world, and loading them is not a change NEI reports.
        Object world = Minecraft.getInstance().level;
        if (groups == null || world != groupsWorld) {
            groupsWorld = world;
            Map<BookmarkGroupId, BookmarkGroup> read = new HashMap<>();
            for (BookmarkGroup group : API.getBookmarkGroups()) {
                read.put(new BookmarkGroupId(group.page(), group.id()), group);
            }
            groups = read;
        }
        return groups.get(key);
    }

    private final class Tracked implements Selection {
        private BookmarkGroupId key;
        private BookmarkGroup seen;
        private Set<RecipeId> recipes = Set.of();
        private boolean gone;

        Tracked(BookmarkGroupId key) {
            this.key = key;
            found();
        }

        /** The group as it is now, or null once it is gone. */
        private BookmarkGroup found() {
            if (gone || !tracking()) return null;
            try {
                BookmarkGroup group = group(key);
                if (group != null && group == seen) return group;
                Set<RecipeId> now = group == null ? Set.of() : recipes(group);
                // A removed group's number goes to the next new one, and a removed page moves the later ones up.
                if (group == null || !recipes.isEmpty() && !now.isEmpty() && Collections.disjoint(recipes, now)) {
                    group = moved();
                    if (group == null) {
                        gone = true;
                        return null;
                    }
                    key = new BookmarkGroupId(group.page(), group.id());
                    now = recipes;
                }
                recipes = now;
                seen = group;
                return group;
            } catch (LinkageError | RuntimeException e) {
                fail(e);
                return null;
            }
        }

        /** This group on another page, or null. */
        private BookmarkGroup moved() {
            if (recipes.isEmpty()) return null;
            for (BookmarkGroup other : groups.values()) {
                if (other.id() == key.id() && recipes(other).equals(recipes)) return other;
            }
            return null;
        }

        private Set<RecipeId> recipes(BookmarkGroup group) {
            return group.items().stream().map(BookmarkGroup.Item::recipe).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        }

        @Override
        public boolean alive() {
            return found() != null;
        }

        @Override
        public boolean snapshot() {
            if (found() == null) return false;
            try {
                // NEI has no call for this button.
                if (key.page() >= Bookmarks.pages().size()) return false;
                BookmarkGrid.Group group = Bookmarks.pages().get(key.page()).groups.get(key.id());
                return group != null && TreeState.of(group).useInventorySnapshot;
            } catch (LinkageError | RuntimeException e) {
                fail(e);
                return false;
            }
        }

        @Override
        public boolean crafting() {
            BookmarkGroup group = found();
            return group != null && group.craftingChain();
        }

        @Override
        public Object version() {
            List<Object> version = new ArrayList<>();
            version.add(this);
            BookmarkGroup group = found();
            if (group == null) return version;
            for (BookmarkGroup.Item item : group.items()) {
                version.add(List.of(Nei.this.id(item.stack()), item.amount(), item.factor(), item.role(),
                        String.valueOf(item.recipe()), item.chanced(), item.consumed(),
                        item.alternatives().stream().map(Nei.this::id).toList()));
            }
            version.add(Set.copyOf(group.collapsed()));
            return version;
        }

        @Override
        public Chain chain(Map<String, Long> stock) {
            BookmarkGroup group = found();
            if (group == null) return null;
            try {
                return compute(group, stock);
            } catch (LinkageError | RuntimeException e) {
                fail(e);
                return null;
            }
        }

        private Chain compute(BookmarkGroup group, Map<String, Long> stock) {
            Map<String, List<BookmarkGroup.Item>> byRecipe = new LinkedHashMap<>();
            for (BookmarkGroup.Item item : group.items()) {
                if (item.recipe() != null && item.role() != BookmarkGroup.Role.PLAIN) {
                    byRecipe.computeIfAbsent(item.recipe().key(), k -> new ArrayList<>()).add(item);
                }
            }
            List<ItemStack> held = new ArrayList<>();
            stock.forEach((id, amount) -> {
                // NEI works out a filled container's fluid from the container.
                if (isFluid(id)) return;
                ItemStack stack = Nei.this.stack(id);
                if (!stack.isEmpty()) held.add(stack.copyWithCount((int) Math.min(amount, Integer.MAX_VALUE)));
            });
            ChainPlan plan = API.solveChain(key, held).orElse(null);
            if (plan == null) return null;

            Map<String, Long> missing = new LinkedHashMap<>();
            for (ChainPlan.Amount amount : plan.missing()) {
                missing.merge(Nei.this.id(amount.stack()), amount.amount(), Long::sum);
            }
            Map<String, Long> runs = new HashMap<>();
            for (BookmarkGroup.Step step : plan.steps()) runs.merge(step.recipe().key(), step.runs(), Long::sum);

            // The order of the bookmarks, as in the original. The plan and the pull sort by dependency themselves.
            List<Recipe> recipes = new ArrayList<>();
            byRecipe.forEach((recipe, slots) -> {
                List<Recipe.Input> inputs = new ArrayList<>();
                List<Recipe.Output> outputs = new ArrayList<>();
                RecipeId recipeId = null;
                for (BookmarkGroup.Item slot : slots) {
                    if (slot.role() == BookmarkGroup.Role.RESULT) {
                        outputs.add(new Recipe.Output(Nei.this.id(slot.stack()), slot.factor(), slot.chanced()));
                        if (recipeId == null) recipeId = slot.recipe();
                    } else if (slot.factor() > 0) {
                        String chosen = Nei.this.id(slot.stack());
                        List<String> options = new ArrayList<>();
                        options.add(chosen);
                        slot.alternatives().stream().map(Nei.this::id)
                                .filter(option -> !options.contains(option)).forEach(options::add);
                        inputs.add(new Recipe.Input(options, slot.factor(), slot.consumed(),
                                info(slot.recipe()).returns().get(chosen)));
                    }
                }
                if (outputs.isEmpty()) return;
                Info info = info(recipeId);
                recipes.add(new Recipe(outputs.get(0).id() + '\n' + recipe, info.category(), title(info.category()),
                        info.crafting(), runs.getOrDefault(recipe, 0L), inputs, outputs));
            });
            return recipes.isEmpty() ? null : new Chain(recipes, missing);
        }
    }

    /** The recipe's category, kind and returned items, and remembers its catalysts for machine markers. */
    private Info info(RecipeId id) {
        Info info = infos.get(id);
        if (info == null || !info.found()) {
            RecipeInfo recipe = API.findRecipe(id).orElse(null);
            if (recipe == null) {
                info = new Info("", false, false, Map.of());
            } else {
                String category = canonical(recipe.type());
                catalysts.put(category, recipe.catalysts());
                Map<String, String> returns = new HashMap<>();
                for (int i = 0; i < recipe.inputs().size(); i++) {
                    ItemStack told = i < recipe.inputFacts().size() ? recipe.inputFacts().get(i).remainder()
                            : ItemStack.EMPTY;
                    for (ItemStack input : recipe.inputs().get(i)) {
                        // NEI says nothing about the items a crafting table hands back.
                        ItemStack back = told.isEmpty() && recipe.crafting() ? remainder(input) : told;
                        if (!back.isEmpty()) returns.put(id(input), id(back));
                    }
                }
                info = new Info(category, recipe.crafting(), true, returns);
            }
            infos.put(id, info);
        }
        return info;
    }

    private static ItemStack remainder(ItemStack input) {
        //#if <=1.21.1
        var back = input.getItem().getCraftingRemainingItem();
        return back == null ? ItemStack.EMPTY : new ItemStack(back);
        //#else
        var back = input.getItem().getCraftingRemainder();
        return back == null ? ItemStack.EMPTY : back.create();
        //#endif
    }

    /** NEI's tabs, read again at most every two seconds, as their titles follow the language. */
    private void readTabs() {
        if (!tabTitles.isEmpty() && System.nanoTime() - tabsRead < 2_000_000_000L) return;
        tabsRead = System.nanoTime();
        List<RecipeTab> tabs = API.getRecipeTabs();
        if (tabs.isEmpty()) return;
        tabTitles.clear();
        tabIds.clear();
        for (RecipeTab tab : tabs) {
            tabTitles.put(tab.id(), tab.title());
            tabIds.putIfAbsent(tab.title(), tab.id());
        }
    }

    @Override
    public String canonical(String name) {
        if (!calls || NAMED.containsValue(name)) return name;
        readTabs();
        String id = tabTitles.containsKey(name) ? name : tabIds.get(name);
        if (id == null) id = tabIds.get(RecipeView.displayTitle(name));
        return id == null ? name : NAMED.getOrDefault(id, id);
    }

    @Override
    public List<ItemStack> catalysts(String category) {
        List<ItemStack> known = catalysts.get(category);
        if (known != null && !known.isEmpty()) return known;
        List<ItemStack> registered = API.catalystsFor(category);
        if (registered.isEmpty()) registered = API.catalystsFor(title(category));
        if (!registered.isEmpty()) return registered;
        List<ItemStack> listed = Client.tabMachines(category);
        return listed.isEmpty() ? Client.tabMachines(title(category)) : listed;
    }

    @Override
    public String title(String category) {
        if (category.isEmpty()) return "";
        if (calls && !NAMED.containsValue(category)) {
            readTabs();
            String title = tabTitles.get(category);
            if (title != null) return title;
        }
        return RecipeView.displayTitle(category);
    }

    @Override
    public String id(ItemStack stack) {
        return FluidDisplay.idOf(stack);
    }

    @Override
    public ItemStack stack(String id) {
        ItemStack known = FluidDisplay.stackOf(id);
        if (!known.isEmpty()) return known;
        // Nor a plain fluid, until NEI has seen it as a stack.
        if (isFluid(id)) {
            for (Fluid fluid : BuiltInRegistries.FLUID) {
                if (id.equals(fluidId(fluid))) return FluidDisplay.stackOf(fluid);
            }
        }
        // NEI's lookup leaves out plain items, whose id is just the registry name.
        //#if >=26.1.2
        Identifier name = Identifier.tryParse(id);
        //#else
        ResourceLocation name = ResourceLocation.tryParse(id);
        //#endif
        return name == null ? ItemStack.EMPTY
                : BuiltInRegistries.ITEM.getOptional(name).map(item -> FluidDisplay.named(new ItemStack(item))).orElse(known);
    }

    /** NEI's own item drawing, which gives fluids their texture. It is not public, so it is looked up once. */
    @Override
    //#if <=1.21.1
    public boolean icon(GuiGraphics graphics, ItemStack stack, int x, int y) {
    //#else
    public boolean icon(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
    //#endif
        if (broken) return false;
        try {
            if (icon == null) {
                icon = Class.forName("codechicken.nei.client.Draw")
                        //#if <=1.21.1
                        .getDeclaredMethod("stack", GuiGraphics.class, ItemStack.class, int.class, int.class);
                        //#else
                        .getDeclaredMethod("stack", GuiGraphicsExtractor.class, ItemStack.class, int.class, int.class);
                        //#endif
                icon.setAccessible(true);
            }
            icon.invoke(null, graphics, stack, x, y);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
            return false;
        }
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
    public List<ItemStack> storage(Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return null;
        try {
            if (containerHandler == null) {
                containerHandler = containerPullClass().getDeclaredMethod("handler", Screen.class);
                containerHandler.setAccessible(true);
            }
            Object handler = containerHandler.invoke(null, screen);
            return handler instanceof IBookmarkContainerHandler reader ? reader.getStorageStacks(container) : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.debug("Could not read this container through NEI", e);
            return null;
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
    public Selection tree(Screen screen) {
        if (!tracking()) return null;
        try {
            groups = null;
            return API.getTreeGroup().map(Tracked::new).orElse(null);
        } catch (LinkageError | RuntimeException e) {
            fail(e);
            return null;
        }
    }

    @Override
    public void refreshTree() {
        if (tracking()) API.refreshTree();
    }

    @Override
    public boolean ordersTabs() {
        return calls;
    }

    @Override
    public List<Tab> recipeTabs() {
        if (!calls) return List.of();
        return API.getRecipeTabs().stream().map(tab -> new Tab(tab.id(), tab.title())).toList();
    }

    @Override
    public void setRecipeTabs(List<String> first, Collection<String> hidden) {
        if (calls) API.setRecipeTabs(first, hidden);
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
            pullGroup.invoke(null, tracked.key.id(), missing);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            NeiKit.LOGGER.warn("Could not pull materials through NEI", e);
        }
    }

    @Override
    public boolean pullLacking(Screen screen, Selection group, List<ItemStack> held) {
        List<ItemStack> source = storage(screen);
        if (!(group instanceof Tracked tracked) || source == null) return false;
        try {
            Map<String, Long> lacking = PullMath.compute(Bookmarks.grid().groupItems(tracked.key.id()), Set.of(),
                    amounts(held), amounts(source));
            if (!lacking.isEmpty()) pull(lacking);
            return true;
        } catch (LinkageError | RuntimeException e) {
            NeiKit.LOGGER.warn("Could not work out what is missing", e);
            return false;
        }
    }

    private Map<String, Long> amounts(List<ItemStack> stacks) {
        Map<String, Long> amounts = new HashMap<>();
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) amounts.merge(id(stack), (long) stack.getCount(), Long::sum);
        }
        return amounts;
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
