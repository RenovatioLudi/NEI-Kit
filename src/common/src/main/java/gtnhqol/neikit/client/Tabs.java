package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.Settings;
import gtnhqol.neikit.core.TabRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.world.item.ItemStack;

/**
 * Orders and hides recipe tabs through NEI Rewrite. Without it, or with one too old for that, hides them through JEI's
 * API.
 */
public final class Tabs {

    /**
     * @param id the category's JEI id
     * @param title the name on its tab
     * @param machines what is listed as making its recipes
     * @param hide hides the category, or shows it again
     */
    public record Category(String id, String title, List<ItemStack> machines, Consumer<Boolean> hide) {}

    /** NEI draws these itself, under its own ids. A furnace's tab is named after the block there, not the recipes. */
    private static final Map<String, List<String>> NEI_IDS = neiIds();

    private static Map<String, List<String>> neiIds() {
        Map<String, List<String>> ids = new HashMap<>();
        alias(ids, "minecraft:crafting", "Crafting", "nei:shaped_crafting", "nei:shapeless_crafting");
        ids.put("Shaped Crafting", List.of("nei:shaped_crafting"));
        ids.put("Shapeless Crafting", List.of("nei:shapeless_crafting"));
        alias(ids, "minecraft:stonecutting", "Stonecutting", "nei:stonecutting");
        alias(ids, "minecraft:smithing", "Smithing", "nei:smithing");
        alias(ids, "minecraft:smelting", "Smelting", "nei:station/minecraft/furnace");
        alias(ids, "minecraft:blasting", "Blasting", "nei:station/minecraft/blast_furnace");
        alias(ids, "minecraft:smoking", "Smoking", "nei:station/minecraft/smoker");
        alias(ids, "minecraft:campfire_cooking", "Campfire Cooking", "nei:station/minecraft/campfire");
        return ids;
    }

    private static void alias(Map<String, List<String>> ids, String category, String title, String... tabs) {
        ids.put(category, List.of(tabs));
        ids.put(title, List.of(tabs));
    }

    private final Path listing;
    private final Viewer viewer;
    private final Set<String> hidden = new HashSet<>();
    private List<Category> categories = List.of();
    private boolean ordered;

    Tabs(Path listing, Viewer viewer) {
        this.listing = listing;
        this.viewer = viewer;
    }

    /** The JEI plugin hands over every category once recipes are loaded, and an empty list when they are dropped. */
    public void categories(List<Category> loaded) {
        categories = List.copyOf(loaded);
        hidden.clear();
        apply();
        if (!categories.isEmpty()) writeListing();
    }

    /** The names on the loaded tabs that have a machine. NEI names the crafting table's two kinds itself. */
    List<String> machineTitles() {
        return categories.stream()
                .filter(category -> !category.machines().isEmpty() && !category.id().equals("minecraft:crafting"))
                .map(Category::title).toList();
    }

    /** The machines on the tabs with this name, or on the crafting tab for NEI's two names for its recipes. */
    List<ItemStack> machines(String title) {
        boolean crafting = title.equals("Shaped Crafting") || title.equals("Shapeless Crafting");
        return categories.stream()
                .filter(category -> category.title().equals(title) || category.id().equals(title)
                        || crafting && category.id().equals("minecraft:crafting"))
                .flatMap(category -> category.machines().stream()).toList();
    }

    /** Hides what the config lists and brings back what it no longer does. */
    void apply() {
        if (viewer != null && viewer.ordersTabs()) {
            TabRules rules = NeiKit.settings.tabRules();
            Set<String> out = ids(rules.hidden);
            List<String> first = ids(rules.order.keySet()).stream().filter(id -> !out.contains(id)).toList();
            // Each call replaces every mod's, so say nothing until there is something to say.
            if (first.isEmpty() && out.isEmpty() && !ordered) return;
            viewer.setRecipeTabs(first, out);
            ordered = !first.isEmpty() || !out.isEmpty();
            return;
        }
        Settings settings = NeiKit.settings;
        // Other mods' hidden tabs are left alone.
        for (Category category : categories) {
            boolean hide = settings.tabHidden.contains(category.id()) || settings.tabHidden.contains(category.title());
            try {
                if (hide && hidden.add(category.id())) category.hide().accept(true);
                else if (!hide && hidden.remove(category.id())) category.hide().accept(false);
            } catch (RuntimeException | LinkageError e) {
                NeiKit.LOGGER.warn("Could not change the recipe tab {}", category.id(), e);
            }
        }
    }

    /** A config entry can be a JEI category id, an NEI tab id or a tab's name; this is every id it can stand for. */
    private Set<String> ids(Collection<String> entries) {
        List<Viewer.Tab> tabs = viewer.recipeTabs();
        Set<String> ids = new LinkedHashSet<>();
        for (String entry : entries) {
            ids.add(entry);
            ids.addAll(NEI_IDS.getOrDefault(entry, List.of()));
            for (Category category : categories) {
                if (category.title().equals(entry)) ids.add(category.id());
            }
            for (Viewer.Tab tab : tabs) {
                if (tab.title().equals(entry)) ids.add(tab.id());
            }
        }
        return ids;
    }

    private void writeListing() {
        Set<String> lines = new TreeSet<>();
        categories.forEach(category -> lines.add(category.id() + " - " + category.title()));
        if (viewer != null) viewer.recipeTabs().forEach(tab -> lines.add(tab.id() + " - " + tab.title()));
        try {
            Files.createDirectories(listing.getParent());
            Files.write(listing, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            NeiKit.LOGGER.warn("Could not write {}", listing, e);
        }
    }

    void diagnose(BiConsumer<ChatFormatting, Commands.Message> say) {
        if (categories.isEmpty()) {
            say.accept(ChatFormatting.RED, new Commands.Message("noWorld"));
            return;
        }
        writeListing();
        Set<String> known = new HashSet<>(NEI_IDS.keySet());
        for (Category category : categories) {
            known.add(category.id());
            known.add(category.title());
        }
        if (viewer != null) {
            viewer.recipeTabs().forEach(tab -> {
                known.add(tab.id());
                known.add(tab.title());
            });
        }
        Settings settings = NeiKit.settings;
        List<Commands.Message> warnings = new ArrayList<>();
        for (String id : settings.tabOrder) {
            if (!known.contains(id)) warnings.add(new Commands.Message("recipetabs.unknownOrder", id));
            if (settings.tabHidden.contains(id)) warnings.add(new Commands.Message("recipetabs.overlap", id));
        }
        for (String id : settings.tabHidden) {
            if (!known.contains(id)) warnings.add(new Commands.Message("recipetabs.unknownHidden", id));
        }
        if (!settings.tabOrder.isEmpty() && (viewer == null || !viewer.ordersTabs())) {
            warnings.add(new Commands.Message("recipetabs.noOrder"));
        }
        warnings.forEach(warning -> say.accept(ChatFormatting.YELLOW, warning));
        if (warnings.isEmpty()) say.accept(ChatFormatting.GREEN, new Commands.Message("recipetabs.valid"));
    }
}
