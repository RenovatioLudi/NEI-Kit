package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.core.PanelLayout;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.core.ProbeSchedule;
import gtnhqol.neikit.core.Readiness;
import gtnhqol.neikit.core.Settings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector4f;
//#if <=1.20.1
import net.minecraft.world.level.chunk.ChunkStatus;
//#else
import net.minecraft.world.level.chunk.status.ChunkStatus;
//#endif

/**
 * Finds the machines that can run the plan's crafts, asks the server what is in them and draws a panel over each. A
 * machine is one block here: GTNH's multiblocks have no counterpart without GregTech.
 */
final class Markers {
    private static final int REFRESH_TICKS = 3;
    private static final int SEARCH_PAD = 3;
    private static final int PAD = 4;
    private static final int ICON = 16;
    private static final int BACKGROUND = 0xDC141C29;

    private final Map<String, List<Block>> blocksByCategory = new HashMap<>();
    private final Map<Block, List<String>> categoriesByBlock = new HashMap<>();
    private final ProbeSchedule<BlockPos, Map<String, Long>> probes = new ProbeSchedule<>();
    private final Map<String, List<Plan.Step>> stepsByCategory = new LinkedHashMap<>();
    private List<Candidate> candidates = List.of();
    private List<Marker> markers = List.of();
    private ClientLevel level;
    private Plan plan = Plan.NO_TREE;
    private Set<String> pullCategories = Set.of();
    private String settingsStamp = "";
    private int ticksUntilScan;
    private Vec3 scannedFrom = Vec3.ZERO;
    private Viewer viewer;

    /** A block in range that runs some category the plan or a pull cares about. */
    private record Candidate(BlockPos pos, Object identity, boolean entity, List<String> categories) {}

    private record Marker(BlockPos pos, List<Plan.Step> steps, List<Plan.Status> statuses) {}

    void clear() {
        level = null;
        plan = Plan.NO_TREE;
        pullCategories = Set.of();
        candidates = List.of();
        markers = List.of();
        stepsByCategory.clear();
        blocksByCategory.clear();
        categoriesByBlock.clear();
        probes.clear();
    }

    /** Forces a rescan, after an assignment or a config change. */
    void invalidate() {
        settingsStamp = "";
    }

    /**
     * @param wanted categories a waiting material pull needs the contents of
     * @return true while that pull still waits for the server
     */
    boolean tick(Minecraft mc, Viewer viewer, Plan current, Set<String> wanted, Assignments assignments) {
        this.viewer = viewer;
        Settings settings = NeiKit.settings;
        if (!settings.machineMarkers) current = Plan.NO_TREE;
        boolean active = current.state == Plan.State.ACTIVE || !wanted.isEmpty();
        if (!active || mc.level == null || mc.player == null) {
            if (level != null) clear();
            return false;
        }
        probes.tick();
        String stamp = settings.manualAssign + " " + settings.machineRadius + " " + Client.hiddenCategories();
        boolean changed = level != mc.level || plan != current || !pullCategories.equals(wanted) || !stamp.equals(settingsStamp);
        if (level != mc.level) probes.clear();
        if (changed) {
            level = mc.level;
            plan = current;
            pullCategories = Set.copyOf(wanted);
            settingsStamp = stamp;
            index();
        }
        boolean scan = changed || --ticksUntilScan <= 0 || mc.player.position().distanceToSqr(scannedFrom) >= 4.0;
        if (scan) {
            ticksUntilScan = REFRESH_TICKS;
            scannedFrom = mc.player.position();
            candidates = settings.manualAssign ? assigned(mc.player, assignments) : nearby(mc.player);
        }
        boolean awaiting = poll(wanted);
        resolve();
        return awaiting;
    }

    private void index() {
        stepsByCategory.clear();
        blocksByCategory.clear();
        categoriesByBlock.clear();
        Set<String> hidden = NeiKit.settings.manualAssign ? Set.of() : Client.hiddenCategories();
        List<Plan.Step> all = new ArrayList<>(plan.steps);
        all.addAll(plan.blocked);
        for (Plan.Step step : all) {
            if (step.category != null && !hidden.contains(step.category) && !blocks(step.category).isEmpty()) {
                stepsByCategory.computeIfAbsent(step.category, key -> new ArrayList<>()).add(step);
            }
        }
        for (String category : pullCategories) {
            if (!blocks(category).isEmpty()) stepsByCategory.putIfAbsent(category, new ArrayList<>());
        }
        for (String category : stepsByCategory.keySet()) {
            for (Block block : blocks(category)) {
                categoriesByBlock.computeIfAbsent(block, key -> new ArrayList<>()).add(category);
            }
        }
    }

    private List<Block> blocks(String category) {
        return blocksByCategory.computeIfAbsent(category, key -> blocksOf(viewer, key));
    }

    static List<Block> blocksOf(Viewer viewer, String category) {
        List<Block> blocks = new ArrayList<>();
        for (ItemStack catalyst : viewer.catalysts(category)) {
            if (catalyst.getItem() instanceof BlockItem item && !blocks.contains(item.getBlock())) {
                blocks.add(item.getBlock());
            }
        }
        return blocks;
    }

    private boolean inReach(LocalPlayer player, BlockPos pos) {
        double reach = NeiKit.settings.machineRadius + SEARCH_PAD;
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= reach * reach;
    }

    private Candidate candidate(BlockPos pos, BlockState state, BlockEntity entity) {
        List<String> categories = categoriesByBlock.get(state.getBlock());
        if (categories == null) return null;
        return new Candidate(pos, entity != null ? entity : state.getBlock(), entity != null, categories);
    }

    private List<Candidate> assigned(LocalPlayer player, Assignments assignments) {
        List<Candidate> found = new ArrayList<>();
        assignments.current(Minecraft.getInstance()).forEach((pos, kept) -> {
            // An older assignment may hold the tab's title.
            String category = viewer == null ? kept : viewer.canonical(kept);
            if (!stepsByCategory.containsKey(category) || !level.hasChunkAt(pos) || !inReach(player, pos)) return;
            BlockState state = level.getBlockState(pos);
            if (!blocks(category).contains(state.getBlock())) return;
            BlockEntity entity = level.getBlockEntity(pos);
            found.add(new Candidate(pos, entity != null ? entity : state.getBlock(), entity != null, List.of(category)));
        });
        return found;
    }

    private List<Candidate> nearby(LocalPlayer player) {
        List<Candidate> found = new ArrayList<>();
        if (categoriesByBlock.isEmpty()) return found;
        int reach = NeiKit.settings.machineRadius + SEARCH_PAD;
        BlockPos center = player.blockPosition();
        for (int x = (center.getX() - reach) >> 4; x <= (center.getX() + reach) >> 4; x++) {
            for (int z = (center.getZ() - reach) >> 4; z <= (center.getZ() + reach) >> 4; z++) {
                ChunkAccess loaded = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                if (!(loaded instanceof LevelChunk chunk)) continue;
                chunk.getBlockEntities().forEach((pos, entity) -> {
                    if (entity.isRemoved() || !inReach(player, pos)) return;
                    Candidate candidate = candidate(pos.immutable(), entity.getBlockState(), entity);
                    if (candidate != null) found.add(candidate);
                });
                scanPlain(player, chunk, center.getY() - reach, center.getY() + reach, found);
            }
        }
        return found;
    }

    /** Catalysts without a block entity, such as a stonecutter. Sections that can't hold one are skipped. */
    private void scanPlain(LocalPlayer player, LevelChunk chunk, int minY, int maxY, List<Candidate> found) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            int baseY = chunk.getSectionYFromSectionIndex(index) << 4;
            LevelChunkSection section = sections[index];
            if (baseY + 15 < minY || baseY > maxY || section.hasOnlyAir()
                    || !section.maybeHas(state -> !state.hasBlockEntity() && categoriesByBlock.containsKey(state.getBlock()))) {
                continue;
            }
            int baseX = chunk.getPos().getMinBlockX();
            int baseZ = chunk.getPos().getMinBlockZ();
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (state.hasBlockEntity() || !categoriesByBlock.containsKey(state.getBlock())) continue;
                        BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                        if (inReach(player, pos)) found.add(candidate(pos, state, null));
                    }
                }
            }
        }
    }

    private boolean poll(Set<String> wanted) {
        if (!NeiKit.serverHasMod.getAsBoolean()) {
            probes.clear();
            return false;
        }
        List<ProbeSchedule.Candidate<BlockPos>> list = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate.entity()) {
                list.add(new ProbeSchedule.Candidate<>(candidate.pos(), candidate.identity(),
                        candidate.categories().stream().anyMatch(wanted::contains)));
            }
        }
        ProbeSchedule.Request<BlockPos> request = probes.poll(list, !wanted.isEmpty());
        if (request != null) {
            NeiKit.toServer.accept(new Packets.ProbeRequest(request.sequence(), dimension(level), request.positions()));
        }
        return probes.awaiting();
    }

    static String dimension(ClientLevel level) {
        //#if >=26.1.2
        return level.dimension().identifier().toString();
        //#else
        return level.dimension().location().toString();
        //#endif
    }

    void reply(Packets.ProbeReply reply) {
        if (level == null || viewer == null || !reply.dimension().equals(dimension(level))) return;
        Map<String, Long> contents = null;
        if (reply.present()) {
            contents = new HashMap<>();
            for (ItemStack stack : reply.items()) contents.merge(viewer.id(stack), (long) stack.getCount(), Long::sum);
            for (Packets.FluidAmount amount : reply.fluids()) {
                //#if >=26.1.2
                var key = net.minecraft.resources.Identifier.tryParse(amount.fluid());
                //#else
                var key = net.minecraft.resources.ResourceLocation.tryParse(amount.fluid());
                //#endif
                if (key == null) continue;
                //#if >=26.1.2
                var fluid = BuiltInRegistries.FLUID.getValue(key);
                //#else
                var fluid = BuiltInRegistries.FLUID.get(key);
                //#endif
                contents.merge(viewer.fluidId(fluid), amount.amount(), Long::sum);
            }
        }
        probes.reply(reply.sequence(), reply.pos(), contents);
    }

    /** What each machine of the categories holds, for a material pull. Only answers asked for after it started. */
    Map<String, List<Map<String, Long>>> contents(Set<String> categories) {
        Map<String, List<Map<String, Long>>> result = new HashMap<>();
        for (Candidate candidate : candidates) {
            Map<String, Long> data = probes.data(candidate.pos(), candidate.identity(), true);
            if (data == null || !withinRadius(candidate.pos())) continue;
            for (String category : candidate.categories()) {
                if (categories.contains(category)) result.computeIfAbsent(category, key -> new ArrayList<>()).add(data);
            }
        }
        return result;
    }

    private boolean withinRadius(BlockPos pos) {
        LocalPlayer player = Minecraft.getInstance().player;
        double radius = NeiKit.settings.machineRadius;
        return player != null && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= radius * radius;
    }

    private void resolve() {
        List<Marker> result = new ArrayList<>();
        for (Candidate candidate : candidates) {
            Map<String, Long> contents = candidate.entity() ? probes.data(candidate.pos(), candidate.identity(), false) : null;
            List<Plan.Step> steps = new ArrayList<>();
            List<Plan.Status> statuses = new ArrayList<>();
            // Plan order, also when the block runs several categories.
            for (List<Plan.Step> list : List.of(plan.steps, plan.blocked)) {
                for (Plan.Step step : list) {
                    if (step.category == null || !candidate.categories().contains(step.category)) continue;
                    Plan.Status status = Readiness.status(step, contents);
                    // A step stuck in a loop shows only when this machine already holds what it needs.
                    if (list == plan.blocked && !status.ready()) continue;
                    steps.add(step);
                    statuses.add(status);
                }
            }
            if (!steps.isEmpty()) result.add(new Marker(candidate.pos(), steps, statuses));
        }
        markers = result;
    }

    private record Projected(Marker marker, float x, float y, float depth) {}

    private record Row(ItemStack icon, String quantity, String count, int iconArea, int width, int color) {}

    private record Group(List<Row> rows, String title, int titleWidth) {}

    private record Panel(List<Group> groups, String more, int width, int height) {}

    private record Placed(Projected at, Panel panel, PanelLayout.Box box) {}

    private boolean drawable(Minecraft mc) {
        return !markers.isEmpty() && level != null && mc.level == level && mc.player != null
                && plan.state == Plan.State.ACTIVE;
    }

    private static boolean near(Vec3 player, BlockPos pos, double radius) {
        double dx = pos.getX() + 0.5 - player.x;
        double dy = pos.getY() + 0.5 - player.y;
        double dz = pos.getZ() + 0.5 - player.z;
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }

    /** The outlines, drawn first so that the HUD lies over them. */
    void outlines(Gfx gfx, int screenWidth, int screenHeight, Matrix4f viewProjection, Vec3 camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (!NeiKit.settings.machineOutline || !drawable(mc)) return;
        Vec3 player = mc.player.getPosition(partialTick);
        for (Marker marker : markers) {
            if (near(player, marker.pos(), NeiKit.settings.machineRadius)) {
                outline(gfx, marker, viewProjection, camera, screenWidth, screenHeight);
            }
        }
    }

    /**
     * Draws the panels. Called with the HUD, so nothing shows while a screen is open or the HUD is hidden.
     *
     * @param viewProjection the frame's projection times view rotation
     * @param camera the camera's position in the world
     */
    void draw(Gfx gfx, int screenWidth, int screenHeight, PanelLayout.Box hud, Matrix4f viewProjection, Vec3 camera,
            float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (!drawable(mc)) return;
        Vec3 player = mc.player.getPosition(partialTick);
        double radius = NeiKit.settings.machineRadius;
        List<Projected> visible = new ArrayList<>();
        for (Marker marker : markers) {
            BlockPos pos = marker.pos();
            if (!near(player, pos, radius)) continue;
            Vector4f clip = clip(viewProjection, camera, pos.getX() + 0.5, pos.getY() + 0.5 + 0.58, pos.getZ() + 0.5);
            if (clip.w > 0 && Math.abs(clip.x) <= clip.w && Math.abs(clip.y) <= clip.w && Math.abs(clip.z) <= clip.w) {
                visible.add(new Projected(marker, (clip.x / clip.w + 1) * 0.5F * screenWidth,
                        (1 - clip.y / clip.w) * 0.5F * screenHeight, clip.w));
            }
        }
        if (visible.isEmpty()) return;
        visible.sort(Comparator.comparingDouble(Projected::depth));
        float scale = NeiKit.settings.machineScale;
        int unscaledWidth = (int) (screenWidth / scale);
        int unscaledHeight = (int) (screenHeight / scale);
        PanelLayout layout = new PanelLayout(screenWidth, screenHeight, hud, recipeHeight() * scale);
        List<Placed> placed = new ArrayList<>();
        for (Projected projected : visible) {
            Panel panel = panel(projected.marker(), unscaledWidth, unscaledHeight);
            if (panel == null) continue;
            PanelLayout.Box box = layout.place(projected.x(), projected.y(), panel.width() * scale, panel.height() * scale);
            if (box != null) placed.add(new Placed(projected, panel, box));
        }
        for (int i = placed.size() - 1; i >= 0; i--) anchor(gfx, placed.get(i), hud);
        for (int i = placed.size() - 1; i >= 0; i--) drawPanel(gfx, placed.get(i), scale);
    }

    private static int recipeHeight() {
        return Math.max(ICON, Gfx.font().lineHeight) + 3;
    }

    private int color(Marker marker, int row) {
        Plan.Step step = marker.steps().get(row);
        Plan.Status status = marker.statuses().get(row);
        return status == step.status ? Hud.color(step, plan.workbenchReady) : Hud.color(status);
    }

    private String number(long value) {
        return value < 10000 ? Long.toString(value) : viewer.shortNumber(value);
    }

    private Panel panel(Marker marker, int layoutWidth, int layoutHeight) {
        Font font = Gfx.font();
        Map<String, List<Integer>> byCategory = new LinkedHashMap<>();
        for (int i = 0; i < marker.steps().size(); i++) {
            byCategory.computeIfAbsent(marker.steps().get(i).category, key -> new ArrayList<>()).add(i);
        }
        int space = layoutHeight - 4 - 2 * PAD;
        int maxWidth = Math.min(152, layoutWidth - 2 * PAD - 2);
        int labelHeight = font.lineHeight + 2;
        int total = marker.steps().size();
        int height = 0;
        int width = 0;
        int shown = 0;
        List<Group> groups = new ArrayList<>();
        for (List<Integer> indices : byCategory.values()) {
            List<Row> rows = new ArrayList<>();
            for (int index : indices) {
                int overflowHeight = shown + 1 < total ? labelHeight : 0;
                int nextHeight = height + recipeHeight() + (rows.isEmpty() ? labelHeight : 0);
                if (nextHeight + overflowHeight > space) break;
                Plan.Step step = marker.steps().get(index);
                Plan.Product product = step.items.get(0);
                String quantity = (product.approximate ? "≈" : "") + number(product.amount) + (product.fluid ? " mB" : "");
                String count = " - " + number(step.crafts);
                int iconArea = Math.max(ICON + 1, font.width(quantity) + 1);
                Row row = new Row(viewer.stack(product.id), quantity, count, iconArea, iconArea + font.width(count),
                        color(marker, index));
                rows.add(row);
                width = Math.max(width, row.width());
                height = nextHeight;
                shown++;
            }
            if (!rows.isEmpty()) {
                String title = Gfx.fit(marker.steps().get(indices.get(0)).handler, maxWidth);
                groups.add(new Group(rows, title, font.width(title)));
                width = Math.max(width, font.width(title));
            }
            if (rows.size() < indices.size()) break;
        }
        if (shown == 0) return null;
        String more = shown == total ? "" : I18n.get("neikit.hud.more", total - shown);
        return new Panel(groups, more, Math.max(width, font.width(more)) + 2 * PAD,
                height + (more.isEmpty() ? 0 : labelHeight) + 2 * PAD);
    }

    private void anchor(Gfx gfx, Placed placed, PanelLayout.Box hud) {
        int x = Math.round(placed.at().x());
        int y = Math.round(placed.at().y());
        float edge = y < placed.box().top() ? placed.box().top() : placed.box().top() + placed.box().height();
        if (hud != null && x + 2 > hud.left() && x - 1 < hud.left() + hud.width()) {
            if (y + 1 > hud.top() && y - 1 < hud.top() + hud.height()) return;
            edge = y < hud.top() ? Math.min(edge, hud.top()) : Math.max(edge, hud.top() + hud.height());
        }
        int color = color(placed.at().marker(), 0);
        gfx.fill(x, Math.round(Math.min(edge, y)), x + 1, Math.round(Math.max(edge, y)), 0x90000000 | color);
        gfx.fill(x - 1, y - 1, x + 2, y + 1, 0xFF000000 | color);
    }

    private void drawPanel(Gfx gfx, Placed placed, float scale) {
        Panel panel = placed.panel();
        int lineHeight = Gfx.font().lineHeight;
        gfx.push();
        gfx.translate(placed.box().left(), placed.box().top());
        gfx.scale(scale);
        gfx.fill(0, 0, panel.width(), panel.height(), BACKGROUND);
        int lineY = PAD;
        int center = panel.width() / 2;
        int content = recipeHeight() - 3;
        for (Group group : panel.groups()) {
            for (Row row : group.rows()) {
                int countX = center - row.width() / 2 + row.iconArea();
                gfx.item(row.icon(), countX - ICON, lineY + (content - ICON) / 2, row.quantity());
                gfx.text(row.count(), countX, lineY + (content - lineHeight) / 2, row.color());
                lineY += recipeHeight();
            }
            gfx.text(group.title(), center - group.titleWidth() / 2, lineY, Hud.TEXT);
            lineY += lineHeight + 2;
        }
        if (!panel.more().isEmpty()) {
            gfx.text(panel.more(), center - Gfx.font().width(panel.more()) / 2, lineY, Hud.TEXT);
        }
        gfx.pop();
    }

    private static Vector4f clip(Matrix4f viewProjection, Vec3 camera, double x, double y, double z) {
        return viewProjection.transform(
                new Vector4f((float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z), 1));
    }

    /** The block's selection box, seen through walls. Edges are cut where they pass behind the camera. */
    private void outline(Gfx gfx, Marker marker, Matrix4f viewProjection, Vec3 camera, int screenWidth, int screenHeight) {
        BlockPos pos = marker.pos();
        VoxelShape shape = level.getBlockState(pos).getShape(level, pos);
        if (shape.isEmpty()) return;
        AABB box = shape.bounds().inflate(0.002).move(pos);
        Vector4f[] corners = new Vector4f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = clip(viewProjection, camera, (i & 1) == 0 ? box.minX : box.maxX,
                    (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ);
        }
        int argb = 0xE6000000 | color(marker, 0);
        for (int i = 0; i < 8; i++) {
            for (int bit = 1; bit <= 4; bit <<= 1) {
                if ((i & bit) == 0) edge(gfx, corners[i], corners[i | bit], screenWidth, screenHeight, argb);
            }
        }
    }

    private static void edge(Gfx gfx, Vector4f from, Vector4f to, int screenWidth, int screenHeight, int argb) {
        final float near = 0.05F;
        if (from.w < near && to.w < near) return;
        Vector4f a = new Vector4f(from);
        Vector4f b = new Vector4f(to);
        if (a.w < near) a.lerp(b, (near - a.w) / (b.w - a.w));
        if (b.w < near) b.lerp(a, (near - b.w) / (a.w - b.w));
        gfx.line((a.x / a.w + 1) * 0.5F * screenWidth, (1 - a.y / a.w) * 0.5F * screenHeight,
                (b.x / b.w + 1) * 0.5F * screenWidth, (1 - b.y / b.w) * 0.5F * screenHeight, 2, argb);
    }
}
