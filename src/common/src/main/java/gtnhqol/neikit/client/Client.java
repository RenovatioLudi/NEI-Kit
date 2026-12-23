package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.core.PanelLayout;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.nei.Nei;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
//#if >1.21.1
import net.minecraft.client.input.KeyEvent;
//#endif

/** What the loader modules call on the client. */
public final class Client {

    private static Tracker tracker;
    private static Tabs tabs;
    private static boolean openConfig;
    //#if <=1.21.1
    private static final Matrix4f viewProjection = new Matrix4f();
    private static Vec3 camera;
    private static float partial;
    //#endif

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
        tabs = new Tabs(configDir.resolve("neikit-recipe-tabs.txt"));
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

    /** The recipe categories seen in the current plan, and those hidden from markers. For command completion. */
    static Set<String> knownCategories() {
        Set<String> categories = new LinkedHashSet<>();
        Plan plan = tracker.plan();
        plan.steps.forEach(step -> {
            if (step.category != null) categories.add(step.category);
        });
        plan.blocked.forEach(step -> categories.add(step.category));
        categories.addAll(NeiKit.settings.hiddenCategories);
        return categories;
    }

    public static void tick(Minecraft mc) {
        if (openConfig && Compat.screen(mc) == null) {
            openConfig = false;
            Compat.setScreen(mc, new ConfigScreen(null));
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

    /** Draws the HUD and the machine panels. Nothing shows while a screen is open or the HUD is hidden. */
    public static void render(Gfx gfx) {
        Minecraft mc = Minecraft.getInstance();
        Plan plan = tracker.plan();
        if (plan.state != Plan.State.ACTIVE || mc.level == null || Compat.screen(mc) != null || Compat.guiHidden(mc)
                || tracker.viewer == null) {
            return;
        }
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        PanelLayout.Box hud = NeiKit.settings.hudEnabled ? Hud.draw(gfx, width, height, plan, tracker.viewer) : null;
        //#if <=1.21.1
        if (camera != null) tracker.markers.draw(gfx, width, height, hud, viewProjection, camera, partial);
        //#elif 26.1.2
        var view = mc.gameRenderer.getMainCamera();
        tracker.markers.draw(gfx, width, height, hud, view.getViewRotationProjectionMatrix(new Matrix4f()),
                view.position(), mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        //#else
        var view = mc.gameRenderer.mainCamera();
        tracker.markers.draw(gfx, width, height, hud, view.getViewRotationProjectionMatrix(new Matrix4f()),
                view.position(), mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        //#endif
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

    /** NEI's pull key with Ctrl over a crafting group. Returns true when the press is used up. */
    //#if <=1.21.1
    public static boolean keyPressed(Screen screen, int key, int scancode) {
        if (Screen.hasShiftDown() || Screen.hasAltDown()) return false;
        KeyMapping pull = tracker.viewer == null ? null : tracker.viewer.pullKey();
        return pull != null && pull.matches(key, scancode) && pull(screen, Screen.hasControlDown());
    }
    //#else
    public static boolean keyPressed(Screen screen, KeyEvent event) {
        if (event.hasShiftDown() || event.hasAltDown()) return false;
        KeyMapping pull = tracker.viewer == null ? null : tracker.viewer.pullKey();
        return pull != null && pull.matches(event) && pull(screen, event.hasControlDown());
    }
    //#endif

    private static boolean pull(Screen screen, boolean control) {
        Minecraft mc = Minecraft.getInstance();
        //#if <=26.3
        double x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        //#else
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        //#endif
        return control ? tracker.startPull(mc, screen, x, y) : tracker.stored.pullKey(screen, x, y);
    }
}
