package gtnhqol.neikit.client;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.Settings;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** /neikit, as in the original. */
public final class Commands {

    private Commands() {
    }

    /** @param feedback how this loader's command source shows a message */
    public static <S> LiteralArgumentBuilder<S> tree(BiConsumer<S, Component> feedback) {
        LiteralArgumentBuilder<S> root = Commands.<S>literal("neikit");
        root.executes(context -> {
            Client.openConfigLater();
            return 1;
        });
        root.then(Commands.<S>literal("help").executes(context -> {
            for (String topic : List.of("config", "manual", "assign", "revoke", "display", "categoryId", "recipetabs")) {
                feedback.accept(context.getSource(), Component.translatable("neikit.command.help." + topic));
            }
            return 1;
        }));
        root.then(Commands.<S>literal("recipetabs")
                .then(Commands.<S>literal("diagnose").executes(context -> {
                    Client.tabs().diagnose((color, message) -> say(feedback, context.getSource(), color, message));
                    return 1;
                }))
                .then(Commands.<S>literal("reload").executes(context -> {
                    try {
                        NeiKit.settings.read();
                    } catch (IOException | RuntimeException e) {
                        NeiKit.LOGGER.warn("Could not reload the NEI Kit config", e);
                        say(feedback, context.getSource(), ChatFormatting.RED, "recipetabs.reloadFailed");
                        return 0;
                    }
                    Client.applyConfig();
                    say(feedback, context.getSource(), ChatFormatting.GREEN, "recipetabs.reloaded");
                    return 1;
                })));

        LiteralArgumentBuilder<S> handler = Commands.<S>literal("handler");
        handler.then(Commands.<S>literal("manual_assign")
                .then(Commands.<S, Boolean>argument("manual", BoolArgumentType.bool()).executes(context -> {
                    boolean manual = BoolArgumentType.getBool(context, "manual");
                    NeiKit.settings.manualAssign = manual;
                    NeiKit.saveSettings();
                    Client.applyConfig();
                    say(feedback, context.getSource(), ChatFormatting.GREEN, manual ? "manual" : "automatic");
                    return 1;
                })));
        handler.then(Commands.<S>literal("assign")
                .then(Commands.<S, String>argument("id", new CategoryArgument(false))
                        .executes(context -> {
                            assign((color, message) -> say(feedback, context.getSource(), color, message),
                                    context.getArgument("id", String.class));
                            return 1;
                        })));
        handler.then(Commands.<S>literal("revoke").executes(context -> {
            assign((color, message) -> say(feedback, context.getSource(), color, message), null);
            return 1;
        }));
        handler.then(Commands.<S>literal("display")
                .then(Commands.<S, String>argument("id and true or false", new CategoryArgument(true))
                        .executes(context -> {
                            display((color, message) -> say(feedback, context.getSource(), color, message),
                                    context.getArgument("id and true or false", String.class));
                            return 1;
                        })));
        root.then(handler);
        return root;
    }

    /** A message key below neikit.command, with its arguments. */
    record Message(String key, Object... args) {}

    private static <S> void say(BiConsumer<S, Component> feedback, S source, ChatFormatting color, String key,
            Object... args) {
        feedback.accept(source, Component.translatable("neikit.command." + key, args).withStyle(color));
    }

    private static <S> void say(BiConsumer<S, Component> feedback, S source, ChatFormatting color, Message message) {
        say(feedback, source, color, message.key(), message.args());
    }

    private static <S> LiteralArgumentBuilder<S> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static <S, T> RequiredArgumentBuilder<S, T> argument(String name,
            com.mojang.brigadier.arguments.ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    /** The category the text names, by id or shown title, or null after saying why. */
    private static String category(BiConsumer<ChatFormatting, Message> say, String text) {
        Viewer viewer = Client.tracker().viewer;
        if (viewer != null) {
            String kept = viewer.canonical(text);
            if (!viewer.catalysts(kept).isEmpty()) return kept;
            List<String> matches = Client.knownCategories().stream()
                    .filter(id -> id.equalsIgnoreCase(text) || viewer.title(id).equalsIgnoreCase(text)).toList();
            if (matches.size() == 1) return matches.get(0);
            if (matches.size() > 1) {
                say.accept(ChatFormatting.YELLOW, new Message("ambiguous", text));
                return null;
            }
        }
        say.accept(ChatFormatting.YELLOW, new Message("unknown", text));
        return null;
    }

    private static void assign(BiConsumer<ChatFormatting, Message> say, String id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || Client.tracker().viewer == null) {
            say.accept(ChatFormatting.RED, new Message("noWorld"));
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            say.accept(ChatFormatting.RED, new Message("aim"));
            return;
        }
        BlockPos pos = hit.getBlockPos();
        Assignments assignments = Client.tracker().assignments;
        if (id == null) {
            if (assignments.revoke(mc, pos)) {
                Client.tracker().markers.invalidate();
                say.accept(ChatFormatting.GREEN, new Message("revoked", pos.getX(), pos.getY(), pos.getZ()));
            } else {
                say.accept(ChatFormatting.YELLOW, new Message("unassigned"));
            }
            return;
        }
        String category = category(say, id);
        if (category == null) return;
        Block block = mc.level.getBlockState(pos).getBlock();
        Viewer viewer = Client.tracker().viewer;
        if (!Markers.blocksOf(viewer, category).contains(block)) {
            say.accept(ChatFormatting.YELLOW, new Message("incompatible", viewer.title(category)));
            return;
        }
        assignments.assign(mc, pos, category);
        Client.tracker().markers.invalidate();
        say.accept(ChatFormatting.GREEN, new Message("assigned", block.getName(), pos.getX(), pos.getY(), pos.getZ(),
                viewer.title(category)));
    }

    private static void display(BiConsumer<ChatFormatting, Message> say, String text) {
        int split = text.lastIndexOf(' ');
        String value = split < 0 ? "" : text.substring(split + 1).toLowerCase(Locale.ROOT);
        if (!value.equals("true") && !value.equals("false")) {
            say.accept(ChatFormatting.RED, new Message("help.display"));
            return;
        }
        boolean shown = value.equals("true");
        String id = text.substring(0, split).trim();
        // A hidden category can always be shown again, known or not.
        Settings settings = NeiKit.settings;
        String category = settings.hiddenCategories.contains(id) ? id : category(say, id);
        if (category == null) return;
        Set<String> hidden = new java.util.LinkedHashSet<>(settings.hiddenCategories);
        Viewer viewer = Client.tracker().viewer;
        // An older config may hold the same category under its tab's title.
        if (shown) hidden.removeIf(kept -> kept.equals(category)
                || viewer != null && viewer.canonical(kept).equals(viewer.canonical(category)));
        else hidden.add(category);
        settings.hiddenCategories = hidden;
        NeiKit.saveSettings();
        Client.applyConfig();
        say.accept(ChatFormatting.GREEN,
                new Message(shown ? "displayOn" : "displayOff", viewer == null ? category : viewer.title(category)));
    }
}
