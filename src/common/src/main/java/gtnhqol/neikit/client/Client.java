package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.core.PanelLayout;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.nei.Nei;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
//#if >1.21.1
import net.minecraft.client.input.KeyEvent;
//#endif
import net.minecraft.world.item.ItemStack;

/** What the loader modules call on the client. */
public final class Client {

    private static Tracker tracker;
    private static Tabs tabs;
    private static boolean openConfig;
    private static boolean listening;
    /** The craftable pull has run and its key is still held. */
    private static boolean pullHeld;
    //#if <=1.21.1
    private static final Matrix4f viewProjection = new Matrix4f();
    private static Vec3 camera;
    private static float partial;
    //#endif

    private static final Viewer.Hooks HOOKS = new Viewer.Hooks() {
        @Override
        public boolean pullKey(Screen screen, Viewer.Selection group, boolean missingOnly) {
            Minecraft mc = Minecraft.getInstance();
            //#if <=1.21.1
            boolean control = Screen.hasControlDown();
            boolean alt = Screen.hasAltDown();
            //#else
            boolean control = mc.hasControlDown();
            boolean alt = mc.hasAltDown();
            //#endif
            // NEI's "missing only" is Shift held.
            if (missingOnly && !control && !alt) return pullLacking(screen, group);
            if (!control || missingOnly || alt || screen.getFocused() instanceof EditBox) return false;
            // A held key pulls once.
            if (pullHeld) return true;
            pullHeld = tracker.pullHovered(mc, screen, group);
            return pullHeld;
        }

        @Override
        public List<Viewer.Hint> groupHotkeys(Viewer.Selection group) {
            Screen screen = Compat.screen(Minecraft.getInstance());
            KeyMapping key = tracker.viewer.pullKey();
            if (key == null || key.isUnbound() || screen == null || !group.crafting()
                    || !tracker.viewer.canPull(screen) && !tracker.stored.supplies(screen)) {
                return List.of();
            }
            return List.of(new Viewer.Hint(I18n.get("nei.hotkeys.with_ctrl", key.getTranslatedKeyMessage().getString()),
                    I18n.get("neikit.bookmark.pull_craftable")));
        }

        @Override
        public List<ItemStack> availableItems() {
            return tracker.stored.carried();
        }
    };

    private Client() {
    }

    /** @param neiLoaded whether NEI Rewrite is installed; without it there is no tree to follow */
    public static void init(Path configDir, boolean neiLoaded) {
        NeiKit.init(configDir);
        Viewer viewer = null;
        if (neiLoaded) {
            try {
                viewer = Nei.create();
            } catch (LinkageError e) {
                NeiKit.LOGGER.warn("This NEI version can't be read; crafting tracking is off", e);
            }
        } else {
            NeiKit.LOGGER.info("NEI Rewrite is not installed; only recipe tab hiding works");
        }
        tracker = new Tracker(viewer, new Assignments(configDir.resolve("neikit-assignments.json")));
        tabs = new Tabs(configDir.resolve("neikit-recipe-tabs.txt"), viewer);
        Packets.onProbeReply = reply -> tracker.markers.reply(reply);
        tracker.applyConfig();
    }

    static Tracker tracker() {
        return tracker;
    }

    static Tabs tabs() {
        return tabs;
    }

    /** From the JEI plugin. */
    public static void categories(List<Tabs.Category> categories) {
        if (tabs != null) tabs.categories(categories);
    }

    static void applyConfig() {
        tracker.applyConfig();
        tabs.apply();
    }

    static void openConfigLater() {
        openConfig = true;
    }

    /** The viewer's recipe tabs' own machine lists, which NEI's lookup by name leaves out. */
    public static List<ItemStack> tabMachines(String title) {
        return tabs == null ? List.of() : tabs.machines(title);
    }

    /** The hidden categories by the names steps carry; a config may still hold a tab's title. */
    static Set<String> hiddenCategories() {
        Viewer viewer = tracker.viewer;
        if (viewer == null) return NeiKit.settings.hiddenCategories;
        Set<String> hidden = new LinkedHashSet<>();
        NeiKit.settings.hiddenCategories.forEach(category -> hidden.add(viewer.canonical(category)));
        return hidden;
    }

    /** Recipe categories for command completion: the plan's, the hidden ones, and any tab with a machine block. */
    static Set<String> knownCategories() {
        Set<String> categories = new LinkedHashSet<>();
        Plan plan = tracker.plan();
        plan.steps.forEach(step -> {
            if (step.category != null) categories.add(step.category);
        });
        plan.blocked.forEach(step -> categories.add(step.category));
        categories.addAll(hiddenCategories());
        Viewer viewer = tracker.viewer;
        if (tabs != null) {
            tabs.machineTitles().forEach(title -> categories.add(viewer == null ? title : viewer.canonical(title)));
        }
        return categories;
    }

    public static void tick(Minecraft mc) {
        // Not in init: NEI looks for the open screen as soon as a listener is added, and there is no game yet then.
        if (!listening && tracker.viewer != null) {
            listening = true;
            tracker.viewer.listen(HOOKS);
        }
        if (openConfig && Compat.screen(mc) == null) {
            openConfig = false;
            Compat.setScreen(mc, new ConfigScreen(null));
        }
        if (pullHeld && (tracker.viewer.pullKey() == null || !Compat.keyDown(mc, tracker.viewer.pullKey()))) {
            pullHeld = false;
        }
        tracker.tick(mc);
    }

    public static Screen configScreen(Screen parent) {
        return new ConfigScreen(parent);
    }

    //#if <=1.21.1
    /** Called while the world is drawn, to place the markers in the same frame. */
    public static void world(Matrix4f projection, Matrix4f view, Vec3 cameraPosition, float partialTick) {
        projection.mul(view, viewProjection);
        camera = cameraPosition;
        partial = partialTick;
    }
    //#endif

    /** Draws the outlines, the HUD over them and the machine panels on top. Nothing shows behind a screen. */
    public static void render(Gfx gfx) {
        Minecraft mc = Minecraft.getInstance();
        Plan plan = tracker.plan();
        if (plan.state != Plan.State.ACTIVE || mc.level == null || Compat.screen(mc) != null || Compat.guiHidden(mc)
                || tracker.viewer == null) {
            return;
        }
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        Matrix4f projection;
        Vec3 position;
        float frame;
        //#if <=1.21.1
        projection = viewProjection;
        position = camera;
        frame = partial;
        //#elif 26.1.2
        var view = mc.gameRenderer.getMainCamera();
        projection = view.getViewRotationProjectionMatrix(new Matrix4f());
        position = view.position();
        frame = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        //#else
        var view = mc.gameRenderer.mainCamera();
        projection = view.getViewRotationProjectionMatrix(new Matrix4f());
        position = view.position();
        frame = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        //#endif
        if (position != null) tracker.markers.outlines(gfx, width, height, projection, position, frame);
        PanelLayout.Box hud = NeiKit.settings.hudEnabled ? Hud.draw(gfx, width, height, plan, tracker.viewer) : null;
        if (position != null) tracker.markers.draw(gfx, width, height, hud, projection, position, frame);
    }

    public static void stored(Stored stored) {
        tracker.stored = stored;
    }

    /** Null without NEI Rewrite. */
    public static Viewer viewer() {
        return tracker.viewer;
    }

    /** The tracked bookmark group, or null. */
    public static Viewer.Selection selection() {
        return tracker.selection();
    }

    public static void takeTracked(Screen screen) {
        tracker.takeTracked(Minecraft.getInstance(), screen);
    }

    /**
     * NEI's pull key with a crafting tree open, which NEI itself leaves alone. Over a group NEI asks {@link #HOOKS}
     * instead. Returns true when the press is used up.
     */
    //#if <=1.21.1
    public static boolean keyPressed(Screen screen, int key, int scancode) {
        KeyMapping pull = tracker.viewer == null ? null : tracker.viewer.pullKey();
        return pull != null && !Screen.hasAltDown() && pull.matches(key, scancode)
                && pull(screen, Screen.hasControlDown(), Screen.hasShiftDown());
    }
    //#else
    public static boolean keyPressed(Screen screen, KeyEvent event) {
        KeyMapping pull = tracker.viewer == null ? null : tracker.viewer.pullKey();
        return pull != null && !event.hasAltDown() && pull.matches(event)
                && pull(screen, event.hasControlDown(), event.hasShiftDown());
    }
    //#endif

    /**
     * NEI's "missing only" pull, with what the Preparation Area holds counted as carried; NEI counts only the
     * inventory. False when that changes nothing, which leaves the pull to NEI.
     */
    private static boolean pullLacking(Screen screen, Viewer.Selection group) {
        Minecraft mc = Minecraft.getInstance();
        List<ItemStack> stored = tracker.stored.carried();
        if (mc.player == null || stored.isEmpty() || tracker.stored.area(screen) != null
                || !tracker.viewer.canPull(screen)) {
            return false;
        }
        List<ItemStack> held = new ArrayList<>(stored);
        for (int i = 0; i < 36; i++) held.add(mc.player.getInventory().getItem(i));
        return tracker.viewer.pullLacking(screen, group, held);
    }

    private static boolean pull(Screen screen, boolean control, boolean shift) {
        Minecraft mc = Minecraft.getInstance();
        Viewer viewer = tracker.viewer;
        // Ctrl+V is also paste, so a text field comes first.
        if (viewer.typing() || screen.getFocused() instanceof EditBox) return false;
        Viewer.Selection tree = viewer.tree(screen);
        if (tree == null) return false;
        if (control && !shift) {
            if (!pullHeld) pullHeld = tracker.take(mc, screen, tree);
            return pullHeld;
        }
        if (!viewer.canPull(screen) || !tree.crafting()) return false;
        if (!shift || !pullLacking(screen, tree)) viewer.pullGroup(tree, shift);
        return true;
    }
}
