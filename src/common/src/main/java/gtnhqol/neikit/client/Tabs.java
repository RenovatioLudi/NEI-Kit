package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.Settings;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;

/**
 * Hides recipe tabs through JEI's API, which NEI Rewrite honours. Reordering tabs needs an API NEI does not have yet,
 * so the order list is only checked for now.
 */
public final class Tabs {

    /**
     * @param id the category's JEI id
     * @param title the name on its tab
     * @param hide hides the category, or shows it again
     */
    public record Category(String id, String title, Consumer<Boolean> hide) {}

    private final Path listing;
    private final Set<String> hidden = new HashSet<>();
    private List<Category> categories = List.of();

    Tabs(Path listing) {
        this.listing = listing;
    }

    /** The JEI plugin hands over every category once recipes are loaded, and an empty list when they are dropped. */
    public void categories(List<Category> loaded) {
        categories = List.copyOf(loaded);
        hidden.clear();
        apply();
        if (!categories.isEmpty()) writeListing();
    }

    /** The names on the loaded tabs. */
    List<String> titles() {
        return categories.stream().map(Category::title).toList();
    }

    /** Hides what the config lists and brings back what it no longer does. Other mods' hidden tabs are left alone. */
    void apply() {
        Settings settings = NeiKit.settings;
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

    private void writeListing() {
        List<String> lines = categories.stream().map(category -> category.id() + " - " + category.title()).sorted().toList();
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
        Set<String> known = new HashSet<>();
        for (Category category : categories) {
            known.add(category.id());
            known.add(category.title());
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
        if (!settings.tabOrder.isEmpty()) warnings.add(new Commands.Message("recipetabs.noOrder"));
        warnings.forEach(warning -> say.accept(ChatFormatting.YELLOW, warning));
        if (warnings.isEmpty()) say.accept(ChatFormatting.GREEN, new Commands.Message("recipetabs.valid"));
    }
}
