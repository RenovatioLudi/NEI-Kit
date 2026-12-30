package gtnhqol.neikit.preparation.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Compat;
import gtnhqol.neikit.client.Stored;
import gtnhqol.neikit.client.Viewer;
import gtnhqol.neikit.core.Demand;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.core.PlanBuilder;
import gtnhqol.neikit.core.Recipe;
import gtnhqol.neikit.preparation.PrepMenu;
import gtnhqol.neikit.preparation.PrepPackets;
import gtnhqol.neikit.preparation.Preparation;
import gtnhqol.neikit.preparation.logic.Layout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

/**
 * The client's copy of the stored items and what the screen derives from it: the grouping by recipe and whether each
 * group's materials are there.
 */
public final class PrepClient implements Stored {
    static final PrepClient INSTANCE = new PrepClient();

    static final int SIZE = 864;

    private Object connection;
    private boolean subscribed;
    private boolean available;
    private int capacity;
    private final ItemStack[] stacks = new ItemStack[SIZE];
    private final int[] versions = new int[SIZE];
    private final List<PrepPackets.Entry> incoming = new ArrayList<>();
    private boolean incomingReset;
    /** Goes up with every finished update from the server. */
    private long revision;

    private Map<String, Long> counts = Map.of();
    private long countedRevision = -1;

    private int nextRequest;
    private final Map<Integer, Pending> pending = new HashMap<>();

    private record Pending(int slot, List<Layout.Want> wants, List<Layout.Cell> cells, String id) {}

    // The recipe tree behind the grouping.
    private List<Layout.Want> wants = List.of();
    private List<Recipe> recipes = List.of();
    private Plan plan = Plan.EMPTY;
    private final List<Layout.Credit> taken = new ArrayList<>();
    private long planRevision = -1;
    private Object planVersion;
    private Map<String, Long> planHeld;
    /** Goes up when the grouping's inputs change. */
    private long layoutRevision;
    private int ticks;

    private PrepClient() {
        Arrays.fill(stacks, ItemStack.EMPTY);
    }

    /** Called once by the client entry, after {@link Client#init}. */
    public static void init(boolean neiLoaded) {
        PrepPackets.clientHandlers(INSTANCE::notice, INSTANCE::contents);
        Preparation.shownStaged = INSTANCE::carried;
        Client.stored(INSTANCE);
        if (neiLoaded) {
            try {
                PrepNei.register();
            } catch (LinkageError e) {
                NeiKit.LOGGER.warn("This NEI version can't be hooked into the Preparation Area", e);
            }
        }
    }

    public static void tick(Minecraft mc) {
        INSTANCE.update(mc);
    }

    private void update(Minecraft mc) {
        Object current = mc.getConnection();
        if (current != connection) {
            connection = current;
            subscribed = false;
            reset();
        }
        if (current == null || mc.player == null) return;
        if (!subscribed && NeiKit.serverHasMod.getAsBoolean()) {
            subscribed = true;
            send(PrepPackets.SUBSCRIBE);
        }
        if (Compat.screen(mc) instanceof PrepScreen) refreshPlan(mc.player);
    }

    private void reset() {
        available = false;
        capacity = 0;
        Arrays.fill(stacks, ItemStack.EMPTY);
        incoming.clear();
        incomingReset = false;
        pending.clear();
        taken.clear();
        wants = List.of();
        recipes = List.of();
        plan = Plan.EMPTY;
        planVersion = null;
        revision++;
    }

    static void send(int op, int... args) {
        NeiKit.toServer.accept(new PrepPackets.Action(op, args));
    }

    private void contents(PrepPackets.Contents update) {
        if (update.reset()) {
            incoming.clear();
            incomingReset = true;
        }
        incoming.addAll(update.entries());
        if (!update.last()) return;
        if (incomingReset) Arrays.fill(stacks, ItemStack.EMPTY);
        incomingReset = false;
        for (PrepPackets.Entry entry : incoming) {
            stacks[entry.slot()] = entry.stack();
            versions[entry.slot()] = entry.version();
        }
        incoming.clear();
        available = update.enabled();
        capacity = update.capacity();
        revision++;
        Viewer viewer = Client.viewer();
        if (viewer != null) viewer.refreshTree();
    }

    private void notice(PrepPackets.Notice notice) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        if (notice.op() == PrepPackets.REFUSED) {
            PrepNei.refused(notice.first());
        } else if (notice.op() == PrepPackets.OPENED) {
            // A request the server dropped must not keep its stack unclickable.
            pending.clear();
            // The server has put these back in the inventory.
            player.inventoryMenu.setCarried(ItemStack.EMPTY);
            PrepMenu menu = new PrepMenu(notice.first(), player.getInventory(), () -> used() == 0);
            PrepScreen screen = new PrepScreen(menu, player.getInventory());
            Compat.setScreen(mc, screen);
            player.containerMenu = menu;
            send(PrepPackets.SYNC, notice.first());
            planVersion = null;
            refreshPlan(player);
        } else if (notice.op() == PrepPackets.TAKEN) {
            Pending request = pending.remove(notice.first());
            if (request == null) return;
            int count = notice.second();
            if (request.id() == null || request.wants() != wants) return;
            for (Layout.Cell cell : request.cells()) {
                int used = Math.min(cell.count(), count);
                // A filled container counts for its fluid, which is not taken item by item.
                if (used > 0 && cell.recipe() != null && cell.fluidUse() <= 0) {
                    taken.add(new Layout.Credit(cell.recipe(), request.id(), used));
                    layoutRevision++;
                }
                count -= used;
            }
        }
    }

    boolean available() {
        return available && connection != null;
    }

    int capacity() {
        return capacity;
    }

    int used() {
        int used = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) used++;
        }
        return used;
    }

    ItemStack stack(int slot) {
        return stacks[slot];
    }

    long revision() {
        return revision;
    }

    long layoutRevision() {
        return layoutRevision;
    }

    boolean waiting(int slot) {
        return pending.values().stream().anyMatch(request -> request.slot() == slot);
    }

    /** One click on the shown parts of a stored stack; the answer comes back as TAKEN. False while one is on its way. */
    boolean take(int window, List<Layout.Cell> cells, int amount, int mode, int button) {
        int source = cells.get(0).source();
        if (!available() || source < 0 || amount <= 0 || waiting(source)) return false;
        int request = ++nextRequest;
        Viewer viewer = Client.viewer();
        String id = viewer == null ? null : viewer.id(stacks[source]);
        pending.put(request, new Pending(source, wants, cells, id));
        send(PrepPackets.TAKE, window, request, source, versions[source], amount, mode, button);
        return true;
    }

    // What the tracker asks.

    @Override
    public Map<String, Long> counts(Viewer viewer) {
        if (countedRevision != revision) {
            countedRevision = revision;
            Map<String, Long> next = new HashMap<>();
            if (available) {
                for (ItemStack stack : stacks) {
                    if (stack.isEmpty()) continue;
                    next.merge(viewer.id(stack), (long) stack.getCount(), Long::sum);
                    NeiKit.Contents contents = NeiKit.contentsOf.apply(stack.copyWithCount(1));
                    if (contents != null && contents.amount() > 0) {
                        next.merge(viewer.fluidId(contents.fluid()), contents.amount() * stack.getCount(), Long::sum);
                    }
                }
            }
            counts = next;
        }
        return counts;
    }

    @Override
    public List<ItemStack> area(Screen screen) {
        if (!(screen instanceof PrepScreen)) return null;
        return Arrays.stream(stacks).filter(stack -> !stack.isEmpty()).toList();
    }

    @Override
    public List<ItemStack> carried() {
        // Also in the area's screen: NEI counts its menu slots there, and the stored items are not menu slots.
        if (!available) return List.of();
        return Arrays.stream(stacks).filter(stack -> !stack.isEmpty()).toList();
    }

    @Override
    public boolean supplies(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> container && NeiKit.serverHasMod.getAsBoolean()
                && Preparation.terminals.is(container.getMenu());
    }

    @Override
    public List<ItemStack> network(Screen screen) {
        if (!supplies(screen)) return null;
        return Preparation.terminals.entries(((AbstractContainerScreen<?>) screen).getMenu()).stream()
                .map(entry -> entry.stack().copyWithCount((int) Math.min(entry.amount(), Integer.MAX_VALUE)))
                .toList();
    }

    @Override
    public boolean pull(Screen screen, Map<String, Long> materials) {
        Viewer viewer = Client.viewer();
        if (viewer == null || !(screen instanceof AbstractContainerScreen<?> container)) return false;
        boolean terminal = supplies(screen);
        if (!terminal && !(available() && (screen instanceof PrepScreen || screen.getClass() == ContainerScreen.class
                || screen.getClass() == ShulkerBoxScreen.class))) {
            return false;
        }
        List<ItemStack> wanted = new ArrayList<>();
        materials.forEach((id, amount) ->
                wanted.add(viewer.stack(id).copyWithCount((int) Math.min(amount, Integer.MAX_VALUE))));
        if (terminal) PrepNei.pullTerminal(container.getMenu(), wanted);
        else PrepNei.pull(container, wanted);
        return true;
    }

    // The recipe tree.

    private void refreshPlan(LocalPlayer player) {
        Viewer viewer = Client.viewer();
        Viewer.Selection selection = viewer == null ? null : Client.selection();
        if (selection == null || !selection.alive() || !selection.crafting()) {
            if (!wants.isEmpty()) {
                wants = List.of();
                recipes = List.of();
                plan = Plan.EMPTY;
                taken.clear();
                layoutRevision++;
            }
            planVersion = null;
            return;
        }
        if (ticks++ % 5 != 0 && planVersion != null && planRevision == revision) return;
        Map<String, Long> held = new HashMap<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) held.merge(viewer.id(stack), (long) stack.getCount(), Long::sum);
        }
        Object version = selection.version();
        if (version.equals(planVersion) && planRevision == revision && held.equals(planHeld)) return;
        planVersion = version;
        planRevision = revision;
        planHeld = held;

        Viewer.Chain all = selection.chain(Map.of());
        Map<String, Long> staged = counts(viewer);
        Map<String, Long> both = new HashMap<>(held);
        staged.forEach((id, amount) -> both.merge(id, amount, Long::sum));
        Viewer.Chain left = selection.chain(both);
        if (all == null || left == null) return;
        List<Layout.Want> next = new ArrayList<>();
        for (Recipe recipe : all.recipes()) {
            for (Recipe.Input input : recipe.inputs()) {
                long need = input.need(recipe.runs());
                if (need > 0) next.add(new Layout.Want(recipe.key(), input.options(), need));
            }
        }
        if (!next.equals(wants)) {
            wants = next;
            taken.clear();
        }
        recipes = all.recipes();
        plan = PlanBuilder.build(left.recipes(), left.missing(), held, staged,
                id -> viewer.stack(id).getHoverName().getString(), viewer::isFluid);
        layoutRevision++;
    }

    /** The stored items as they are shown, in pages of 54. */
    List<List<Layout.Cell>> pages() {
        Viewer viewer = Client.viewer();
        List<Layout.Stored> stored = new ArrayList<>();
        for (int i = 0; i < SIZE; i++) {
            ItemStack stack = stacks[i];
            if (stack.isEmpty()) continue;
            if (viewer == null || wants.isEmpty()) {
                stored.add(new Layout.Stored(i, "", stack.getCount(), null, 0));
                continue;
            }
            NeiKit.Contents contents = NeiKit.contentsOf.apply(stack.copyWithCount(1));
            String fluid = contents == null || contents.amount() <= 0 ? null : viewer.fluidId(contents.fluid());
            stored.add(new Layout.Stored(i, viewer.id(stack), stack.getCount(), fluid,
                    fluid == null ? 0 : contents.amount()));
        }
        return Layout.pages(stored, capacity, wants, taken);
    }

    /** How one shown group stands. */
    record Status(ItemStack result, ItemStack machine, String machineName, long missing, boolean base,
            boolean materialsReady) {}

    Status status(Layout.Cell cell) {
        Viewer viewer = Client.viewer();
        if (viewer == null || cell.recipe() == null) return null;
        Recipe recipe = recipes.stream().filter(each -> each.key().equals(cell.recipe())).findFirst().orElse(null);
        if (recipe == null || recipe.outputs().isEmpty()) return null;
        Map<String, Plan.Step> steps = new LinkedHashMap<>();
        for (Plan.Step step : plan.steps) {
            if (step.recipe != null) steps.put(step.recipe, step);
        }
        for (Plan.Step step : plan.blocked) steps.put(step.recipe, step);
        long missing = shortfall(steps.get(recipe.key()), cell.option());
        Recipe producer = recipes.stream()
                .filter(each -> each.outputs().stream().anyMatch(output -> output.id().equals(cell.option())))
                .findFirst().orElse(null);
        boolean ready = true;
        if (producer != null) {
            Plan.Step step = steps.get(producer.key());
            ready = step == null || step.demands.stream().noneMatch(demand -> demand.shortfall() > 0);
        }
        List<ItemStack> machines = viewer.catalysts(recipe.category());
        return new Status(viewer.stack(recipe.outputs().get(0).id()),
                machines.isEmpty() ? ItemStack.EMPTY : machines.get(0), viewer.title(recipe.category()), missing,
                producer == null, ready);
    }

    private static long shortfall(Plan.Step step, String option) {
        if (step == null) return 0;
        long missing = 0;
        for (Demand demand : step.demands) {
            if (demand.options().contains(option)) missing += demand.shortfall();
        }
        return missing;
    }

    // The button above NEI's options button.

    private static final int BUTTON = 20;

    private static boolean shows(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> && INSTANCE.available() && PrepNei.panelShown();
    }

    /** Adds the button to a container screen being set up. */
    public static void screenInit(Screen screen, Consumer<AbstractWidget> add) {
        if (Client.viewer() == null || !shows(screen)) return;
        add.accept(new PrepButton(2, screen.height - 2 * (BUTTON + 2), BUTTON, BUTTON));
    }

    /** Where NEI's panels must leave room for the button. */
    public static List<Rect2i> buttonAreas() {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = Compat.screen(mc);
        if (screen == null || Client.viewer() == null || !shows(screen)) return List.of();
        return List.of(new Rect2i(2, screen.height - 2 * (BUTTON + 2), BUTTON, BUTTON));
    }
}
