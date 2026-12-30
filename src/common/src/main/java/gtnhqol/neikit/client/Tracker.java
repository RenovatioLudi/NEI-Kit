package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.CraftablePull;
import gtnhqol.neikit.core.LanServer;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.core.PlanBuilder;
import gtnhqol.neikit.core.Recipe;
import gtnhqol.neikit.core.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Follows the crafting tree the player opened last: recalculates the plan from the inventory every few ticks, feeds the
 * HUD, the web page and the machine markers, and runs the craftable material pull.
 */
final class Tracker {
    private static final int REFRESH_TICKS = 5;

    final Markers markers = new Markers();
    final Assignments assignments;
    /** Null without NEI Rewrite; then only the config screen and commands work. */
    final Viewer viewer;
    private final LanServer lan = new LanServer();
    private Viewer.Selection selection;
    private Plan plan = Plan.NO_TREE;
    /** The plan for what is carried now, which the next refresh shows. */
    private Plan calculated;
    private Map<String, Long> stock;
    private Map<String, Long> staged = Map.of();
    /** Set by the Preparation Area. */
    Stored stored = Stored.NONE;
    private Object version;
    private Object completeVersion;
    private String language = "";
    private int ticksUntilRefresh;
    private int sharingPort;
    private boolean shareNoticeShown;
    private Pull pull;

    private record Pull(Viewer.Selection group, Object version, Screen screen, Viewer.Chain chain,
            Set<String> fluidCategories) {}

    Tracker(Viewer viewer, Assignments assignments) {
        this.viewer = viewer;
        this.assignments = assignments;
        Runtime.getRuntime().addShutdownHook(new Thread(lan::close, "NEI Kit LAN shutdown"));
    }

    Plan plan() {
        return plan;
    }

    void applyConfig() {
        Settings settings = NeiKit.settings;
        int port = settings.lanEnabled ? settings.lanPort : 0;
        if (port != sharingPort) {
            sharingPort = port;
            shareNoticeShown = false;
            lan.close();
            if (port != 0) {
                try {
                    lan.start(port);
                } catch (IOException | RuntimeException | LinkageError e) {
                    // LinkageError: a Java runtime without the HTTP server module.
                    NeiKit.LOGGER.warn("Could not start crafting-plan sharing on port {}", port, e);
                }
            }
        }
        ticksUntilRefresh = 0;
        markers.invalidate();
    }

    void tick(Minecraft mc) {
        refresh(mc);
        String code = mc.getLanguageManager().getSelected();
        lan.publish(plan, code, Language.getInstance().isDefaultRightToLeft(), I18n::get);
        if (viewer == null) return;
        if (pull != null && (Compat.screen(mc) != pull.screen() || mc.player == null || !pull.group().alive()
                || !pull.group().crafting() || !pull.version().equals(pull.group().version()))) {
            pull = null;
        }
        Set<String> wanted = pull == null ? Set.of() : pull.fluidCategories();
        boolean awaiting = markers.tick(mc, viewer, plan, wanted, assignments);
        if (pull != null && !awaiting) {
            Pull ready = pull;
            pull = null;
            run(mc, ready);
        }
    }

    private void refresh(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            selection = null;
            stock = null;
            version = null;
            completeVersion = null;
            shareNoticeShown = false;
            pull = null;
            plan = Plan.NO_TREE;
            return;
        }
        if (sharingPort != 0 && !shareNoticeShown) {
            showShareNotice(mc);
            shareNoticeShown = true;
        }
        if (viewer == null) return;
        Viewer.Selection opened = viewer.selected(selection);
        if (opened != selection) {
            selection = opened;
            version = null;
            completeVersion = null;
            stock = null;
            ticksUntilRefresh = 0;
        }
        if (selection == null || !selection.alive()) {
            selection = null;
            stock = null;
            plan = Plan.NO_TREE;
            return;
        }
        boolean snapshot = selection.snapshot();
        if (!selection.crafting()) {
            completeVersion = null;
            version = null;
            plan = snapshot ? Plan.EMPTY : Plan.SNAPSHOT_OFF;
            return;
        }
        Settings settings = NeiKit.settings;
        boolean tracking = snapshot && (settings.hudEnabled || settings.machineMarkers || lan.isOpen());
        String code = mc.getLanguageManager().getSelected();
        boolean scheduled = ticksUntilRefresh-- <= 0;
        scheduled |= tracking && (!code.equals(language) || plan == Plan.SNAPSHOT_OFF);
        if (scheduled) ticksUntilRefresh = REFRESH_TICKS - 1;
        if (!tracking) {
            if (!snapshot) {
                stock = null;
                plan = Plan.SNAPSHOT_OFF;
            }
            return;
        }
        Map<String, Long> current = inventory(player);
        Map<String, Long> prepared = stored.counts(viewer);
        boolean changed = !current.equals(stock) || !prepared.equals(staged);
        stock = current;
        staged = prepared;
        if (!scheduled && !changed) return;
        Object now = selection.version();
        // A finished plan stays finished until the tree is edited or opened again, whatever happens to the inventory.
        if (completeVersion != null && completeVersion.equals(now)) {
            plan = Plan.COMPLETE;
            return;
        }
        completeVersion = null;
        if (changed || !now.equals(version) || !code.equals(language)) {
            version = now;
            language = code;
            calculated = calculate(current);
        }
        if (calculated == Plan.COMPLETE) completeVersion = now;
        // Between refreshes only completion is shown at once.
        if (scheduled || calculated == Plan.COMPLETE) plan = calculated;
    }

    private Plan calculate(Map<String, Long> current) {
        Map<String, Long> all = new HashMap<>(current);
        staged.forEach((id, amount) -> all.merge(id, amount, Long::sum));
        Viewer.Chain chain = selection.chain(all);
        if (chain == null) return Plan.EMPTY;
        try {
            return PlanBuilder.build(chain.recipes(), chain.missing(), current, staged,
                    id -> viewer.stack(id).getHoverName().getString(), viewer::isFluid);
        } catch (ArithmeticException e) {
            return Plan.EMPTY;
        }
    }

    /** What the player's own inventory menu holds, under NEI's ids. */
    private Map<String, Long> inventory(LocalPlayer player) {
        Map<String, Long> held = new HashMap<>();
        for (Slot slot : player.inventoryMenu.slots) {
            if (slot instanceof ResultSlot) continue;
            add(held, slot.getItem());
            addFluid(held, slot.getItem());
        }
        return held;
    }

    private void add(Map<String, Long> into, ItemStack stack) {
        if (!stack.isEmpty()) into.merge(viewer.id(stack), (long) stack.getCount(), Long::sum);
    }

    /** NEI's chain math counts a filled container as its fluid too, so the plan's stock does. */
    private void addFluid(Map<String, Long> into, ItemStack stack) {
        if (stack.isEmpty()) return;
        NeiKit.Contents contents = NeiKit.contentsOf.apply(stack.copyWithCount(1));
        if (contents != null && contents.amount() > 0) {
            into.merge(viewer.fluidId(contents.fluid()), contents.amount() * stack.getCount(), Long::sum);
        }
    }

    private void showShareNotice(Minecraft mc) {
        if (!lan.isOpen()) {
            Compat.chat(mc, Component.translatable("neikit.lan.failed", sharingPort));
            return;
        }
        MutableComponent notice = Component.translatable("neikit.lan.started");
        String separator = " ";
        for (String url : lan.urls(sharingPort)) {
            notice.append(separator).append(Component.literal(url).withStyle(style ->
                    style.withClickEvent(Compat.openUrl(url)).withUnderlined(true)));
            separator = "  |  ";
        }
        Compat.chat(mc, notice);
    }

    /**
     * The pull key with Ctrl over a crafting group in the bookmarks: take only what the container can supply for whole
     * crafts. Returns true when the key press is used up.
     */
    boolean pullHovered(Minecraft mc, Screen screen, Viewer.Selection group) {
        return screen instanceof AbstractContainerScreen<?> && take(mc, screen, group);
    }

    /** The area's "Take" button: the same pull, for the tracked tree. */
    void takeTracked(Minecraft mc, Screen screen) {
        take(mc, screen, selection);
    }

    /** The craftable pull for a tree. True when it was tried. */
    boolean take(Minecraft mc, Screen screen, Viewer.Selection tree) {
        if (viewer == null || mc.player == null || tree == null || !tree.alive() || !tree.crafting()
                || !viewer.canPull(screen) && !stored.supplies(screen)) {
            return false;
        }
        pull(mc, screen, tree);
        return true;
    }

    Viewer.Selection selection() {
        return selection;
    }

    private void pull(Minecraft mc, Screen screen, Viewer.Selection group) {
        // Without stock, NEI's craft counts are the bookmarked ones.
        Viewer.Chain chain = group.chain(Map.of());
        if (chain == null) return;
        Set<String> fluids = new LinkedHashSet<>();
        for (Recipe recipe : chain.recipes()) {
            if (recipe.inputs().stream().anyMatch(input -> input.options().stream().anyMatch(viewer::isFluid))) {
                fluids.add(recipe.category());
            }
        }
        Pull next = new Pull(group, group.version(), screen, chain, fluids);
        // Machine tanks are asked first, so fluid already in a machine isn't fetched again.
        if (fluids.isEmpty() || !NeiKit.serverHasMod.getAsBoolean()) run(mc, next);
        else pull = next;
    }

    private void run(Minecraft mc, Pull request) {
        LocalPlayer player = mc.player;
        if (player == null || !(request.screen() instanceof AbstractContainerScreen<?> screen)) return;
        Map<String, Long> held = new HashMap<>();
        List<ItemStack> heldStacks = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            add(held, stack);
            heldStacks.add(stack);
        }
        Map<String, Long> source = new HashMap<>();
        List<ItemStack> sourceStacks = new ArrayList<>();
        List<ItemStack> area = stored.area(screen);
        List<ItemStack> network = area == null ? stored.network(screen) : null;
        if (area != null) {
            // Inside the area the pull takes from storage into the inventory.
            for (ItemStack stack : area) {
                add(source, stack);
                sourceStacks.add(stack);
            }
        } else {
            // A terminal's own slots are not storage; NEI's handler for the screen knows what its network holds.
            List<ItemStack> listed = network != null ? network : viewer.storage(screen);
            if (listed != null) {
                for (ItemStack stack : listed) {
                    add(source, stack);
                    sourceStacks.add(stack);
                }
            } else {
                for (Slot slot : screen.getMenu().slots) {
                    if (slot.container == player.getInventory() || slot instanceof ResultSlot
                            || !slot.mayPickup(player)) {
                        continue;
                    }
                    add(source, slot.getItem());
                    sourceStacks.add(slot.getItem());
                }
            }
            // What is already prepared needn't be fetched again.
            stored.counts(viewer).forEach((id, amount) -> {
                // Containers are weighed as tanks below.
                if (!viewer.isFluid(id)) held.merge(id, amount, Long::sum);
            });
        }
        List<CraftablePull.Tank> tanks = new ArrayList<>();
        tanks(tanks, heldStacks, true);
        tanks(tanks, sourceStacks, false);
        Map<String, Long> materials = CraftablePull.select(request.chain().recipes(), held, source, tanks,
                inMachines(request));
        if (materials.isEmpty()) return;
        if (!stored.pull(screen, materials)) viewer.pull(materials);
    }

    private void tanks(List<CraftablePull.Tank> into, List<ItemStack> stacks, boolean onHand) {
        Map<String, ItemStack> first = new HashMap<>();
        Map<String, Long> counts = new HashMap<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            String id = viewer.id(stack);
            first.putIfAbsent(id, stack);
            counts.merge(id, (long) stack.getCount(), Long::sum);
        }
        counts.forEach((id, count) -> {
            NeiKit.Contents contents = NeiKit.contentsOf.apply(first.get(id).copyWithCount(1));
            if (contents != null && contents.amount() > 0) {
                ItemStack stack = first.get(id);
                boolean shared = contents.amount() > 1 && (count <= 1 || stack.getMaxStackSize() <= 1)
                        && NeiKit.drainsInParts.test(stack.copyWithCount(1));
                into.add(new CraftablePull.Tank(id, viewer.fluidId(contents.fluid()), contents.amount(), count, onHand,
                        shared));
            }
        });
    }

    /** For each recipe with a fluid input, what the fullest machine of its category still has for it. */
    private Map<String, Map<String, Long>> inMachines(Pull request) {
        Map<String, Map<String, Long>> result = new HashMap<>();
        if (request.fluidCategories().isEmpty()) return result;
        Map<String, List<Map<String, Long>>> machines = new HashMap<>();
        markers.contents(request.fluidCategories()).forEach((category, contents) ->
                machines.put(category, contents.stream().<Map<String, Long>>map(HashMap::new).toList()));
        for (Recipe recipe : request.chain().recipes()) {
            long best = 0;
            Map<String, Long> from = null;
            Map<String, Long> used = null;
            for (Map<String, Long> contents : machines.getOrDefault(recipe.category(), List.of())) {
                Map<String, Long> fluids = new HashMap<>();
                long total = 0;
                for (Recipe.Input input : recipe.inputs()) {
                    long need = input.need(Math.max(0, recipe.runs()));
                    for (String option : input.options()) {
                        if (need <= 0) break;
                        if (!viewer.isFluid(option)) continue;
                        long take = Math.min(need, contents.getOrDefault(option, 0L) - fluids.getOrDefault(option, 0L));
                        if (take <= 0) continue;
                        fluids.merge(option, take, Long::sum);
                        need -= take;
                        total += take;
                    }
                }
                if (total > best) {
                    best = total;
                    from = contents;
                    used = fluids;
                }
            }
            if (from != null) {
                // A later recipe can't count the same fluid again.
                for (Map.Entry<String, Long> entry : used.entrySet()) {
                    from.merge(entry.getKey(), -entry.getValue(), Long::sum);
                }
                result.put(recipe.key(), used);
            }
        }
        return result;
    }
}
