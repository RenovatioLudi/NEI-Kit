package gtnhqol.neikit.core;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** config/neikit.properties. Keys and defaults match the original's config categories. */
public final class Settings {
    public enum Corner {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;

        public boolean right() {
            return this == TOP_RIGHT || this == BOTTOM_RIGHT;
        }

        public boolean bottom() {
            return this == BOTTOM_LEFT || this == BOTTOM_RIGHT;
        }
    }

    public enum PullPriority {
        PREPARATION_FIRST, PLAYER_FIRST, PLAYER_ONLY;

        public PullPriority next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public boolean hudEnabled = true;
    public Corner corner = Corner.TOP_LEFT;
    public int offsetX = 8;
    public int offsetY = 8;
    public int maxRows = 8;
    public int maxWidth = 220;
    public boolean lanEnabled = false;
    public int lanPort = 8765;
    public boolean machineMarkers = true;
    public int machineRadius = 24;
    public float machineScale = 1.0F;
    public boolean machineOutline = false;
    public boolean manualAssign = false;
    /** Recipe categories automatic marking skips. The original hides NEI's two crafting table categories. */
    public Set<String> hiddenCategories = new LinkedHashSet<>(List.of("Shaped Crafting", "Shapeless Crafting"));
    public List<String> tabOrder = new ArrayList<>();
    public List<String> tabHidden = new ArrayList<>();
    public PullPriority pullPriority = PullPriority.PREPARATION_FIRST;
    /** Server side: whether players may use the Preparation Area. */
    public boolean preparationEnabled = true;

    private final Path file;

    public Settings(Path file) {
        this.file = file;
    }

    public TabRules tabRules() {
        return new TabRules(tabOrder, tabHidden);
    }

    /** Reads the file, keeping defaults for anything missing or invalid, then rewrites it. */
    public void load() throws IOException {
        if (Files.exists(file)) read();
        save();
    }

    /** Like {@link #load}, but leaves the file and these settings alone when it cannot be read. */
    public void read() throws IOException {
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
        }
        hudEnabled = bool(values, "hud.enabled", true);
        corner = choice(values, "hud.corner", Corner.TOP_LEFT);
        offsetX = number(values, "hud.offsetX", 8, 0, 1000);
        offsetY = number(values, "hud.offsetY", 8, 0, 1000);
        maxRows = number(values, "hud.maxRows", 8, 1, 40);
        maxWidth = number(values, "hud.maxWidth", 220, 100, 500);
        lanEnabled = bool(values, "lan.enabled", false);
        lanPort = number(values, "lan.port", 8765, 1, 65535);
        machineMarkers = bool(values, "machines.enabled", true);
        machineRadius = number(values, "machines.radius", 24, 1, 64);
        machineScale = decimal(values, "machines.scale", 1.0F, 0.5F, 2.0F);
        machineOutline = bool(values, "machines.outline", false);
        manualAssign = bool(values, "machines.manualAssign", false);
        hiddenCategories = new LinkedHashSet<>(list(values, "machines.hiddenCategories", List.of("Shaped Crafting", "Shapeless Crafting")));
        tabOrder = list(values, "recipetabs.order", List.of());
        tabHidden = list(values, "recipetabs.hidden", List.of());
        preparationEnabled = bool(values, "preparation.enabled", true);
        pullPriority = choice(values, "preparation.pullPriority", PullPriority.PREPARATION_FIRST);
    }

    public void save() throws IOException {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("hud.enabled", hudEnabled);
        values.put("hud.corner", corner);
        values.put("hud.offsetX", offsetX);
        values.put("hud.offsetY", offsetY);
        values.put("hud.maxRows", maxRows);
        values.put("hud.maxWidth", maxWidth);
        values.put("lan.enabled", lanEnabled);
        values.put("lan.port", lanPort);
        values.put("machines.enabled", machineMarkers);
        values.put("machines.radius", machineRadius);
        values.put("machines.scale", machineScale);
        values.put("machines.outline", machineOutline);
        values.put("machines.manualAssign", manualAssign);
        values.put("machines.hiddenCategories", String.join(",", hiddenCategories));
        values.put("recipetabs.order", String.join(",", tabOrder));
        values.put("recipetabs.hidden", String.join(",", tabHidden));
        values.put("preparation.enabled", preparationEnabled);
        values.put("preparation.pullPriority", pullPriority);
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write("# NEI Kit settings. Lists are comma separated. /neikit opens the same settings in game.\n");
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                writer.write(entry.getKey() + "=" + entry.getValue().toString().replace("\\", "\\\\") + "\n");
            }
        }
    }

    private static boolean bool(Properties values, String key, boolean fallback) {
        String value = values.getProperty(key, "").trim();
        if (value.equalsIgnoreCase("true")) return true;
        return value.equalsIgnoreCase("false") ? false : fallback;
    }

    private static int number(Properties values, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(values.getProperty(key, "").trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static float decimal(Properties values, String key, float fallback, float min, float max) {
        try {
            float value = Float.parseFloat(values.getProperty(key, "").trim());
            return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static <E extends Enum<E>> E choice(Properties values, String key, E fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), values.getProperty(key, "").trim());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static List<String> list(Properties values, String key, List<String> fallback) {
        String value = values.getProperty(key);
        if (value == null) return new ArrayList<>(fallback);
        return new ArrayList<>(Arrays.stream(value.split(",")).map(String::trim).filter(part -> !part.isEmpty()).toList());
    }
}
