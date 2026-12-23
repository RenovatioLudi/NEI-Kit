package gtnhqol.neikit.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import gtnhqol.neikit.NeiKit;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;

/** Machines the player assigned a recipe category to by command, kept per world or server and per dimension. */
final class Assignments {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    /** world, then dimension, then "x y z" to category. */
    private Map<String, Map<String, Map<String, String>>> saved;
    private String key = "";
    private final Map<BlockPos, String> current = new LinkedHashMap<>();

    Assignments(Path file) {
        this.file = file;
    }

    /** The assignments of the world and dimension the player is in. */
    Map<BlockPos, String> current(Minecraft mc) {
        if (mc.level == null) return Map.of();
        String world = world(mc);
        String dimension = Markers.dimension(mc.level);
        String now = world + '\n' + dimension;
        if (!now.equals(key)) {
            key = now;
            current.clear();
            load().getOrDefault(world, Map.of()).getOrDefault(dimension, Map.of()).forEach((pos, category) -> {
                String[] parts = pos.split(" ");
                try {
                    current.put(new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2])), category);
                } catch (RuntimeException e) {
                    NeiKit.LOGGER.warn("Ignoring a bad machine assignment at {}", pos);
                }
            });
        }
        return current;
    }

    void assign(Minecraft mc, BlockPos pos, String category) {
        current(mc).put(pos.immutable(), category);
        save(mc);
    }

    boolean revoke(Minecraft mc, BlockPos pos) {
        if (current(mc).remove(pos) == null) return false;
        save(mc);
        return true;
    }

    private static String world(Minecraft mc) {
        if (mc.getSingleplayerServer() != null) {
            Path root = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            return "world " + root.getFileName();
        }
        return mc.getCurrentServer() != null ? "server " + mc.getCurrentServer().ip : "server";
    }

    private Map<String, Map<String, Map<String, String>>> load() {
        if (saved == null) {
            saved = new LinkedHashMap<>();
            if (Files.exists(file)) {
                try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    Map<String, Map<String, Map<String, String>>> read = JSON.fromJson(in,
                            new TypeToken<Map<String, Map<String, Map<String, String>>>>() {}.getType());
                    if (read != null) saved.putAll(read);
                } catch (IOException | RuntimeException e) {
                    NeiKit.LOGGER.warn("Could not read {}", file, e);
                }
            }
        }
        return saved;
    }

    private void save(Minecraft mc) {
        Map<String, String> entries = new LinkedHashMap<>();
        current.forEach((pos, category) -> entries.put(pos.getX() + " " + pos.getY() + " " + pos.getZ(), category));
        load().computeIfAbsent(world(mc), name -> new LinkedHashMap<>()).put(Markers.dimension(mc.level), entries);
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                JSON.toJson(saved, out);
            }
        } catch (IOException e) {
            NeiKit.LOGGER.warn("Could not save {}", file, e);
        }
    }
}
