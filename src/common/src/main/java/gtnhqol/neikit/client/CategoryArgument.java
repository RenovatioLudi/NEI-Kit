package gtnhqol.neikit.client;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * The rest of the line, completed with category names. The completion lives in the argument type because NeoForge
 * can't merge a client command that brings its own suggestion provider: on 26.4 joining a world fails.
 */
final class CategoryArgument implements ArgumentType<String> {
    private final boolean thenSwitch;

    /** @param thenSwitch whether "true" or "false" follows the name */
    CategoryArgument(boolean thenSwitch) {
        this.thenSwitch = thenSwitch;
    }

    @Override
    public String parse(StringReader reader) {
        String rest = reader.getRemaining();
        reader.setCursor(reader.getTotalLength());
        return rest;
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        int space = typed.lastIndexOf(' ');
        if (thenSwitch && space > 0
                && Client.knownCategories().stream().anyMatch(id -> id.equalsIgnoreCase(typed.substring(0, space)))) {
            SuggestionsBuilder after = builder.createOffset(builder.getStart() + space + 1);
            for (String value : new String[] {"true", "false"}) {
                if (value.startsWith(typed.substring(space + 1))) after.suggest(value);
            }
            return after.buildFuture();
        }
        for (String id : Client.knownCategories()) {
            if (id.toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(id);
        }
        return builder.buildFuture();
    }
}
