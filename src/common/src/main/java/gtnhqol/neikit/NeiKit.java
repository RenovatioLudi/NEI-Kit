package gtnhqol.neikit;

import com.mojang.logging.LogUtils;
import gtnhqol.neikit.core.Settings;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
//#if >=26.1.2
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif
import org.slf4j.Logger;

/** The shared part of NEI Kit. Each loader module fills in the hooks below before the game starts. */
public final class NeiKit {

    public static final String MODID = "neikit";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static Settings settings;

    /** Sends a packet to the server. Only called when {@link #serverHasMod} says the server listens. */
    public static Consumer<Packets.Payload> toServer = payload -> {};
    /** Sends a packet to one player, or does nothing when the player lacks the mod. */
    public static BiConsumer<ServerPlayer, Packets.Payload> toPlayer = (player, payload) -> {};
    public static BooleanSupplier serverHasMod = () -> false;

    /** Item and fluid contents behind the loader's storage APIs. */
    public interface Storage {
        /** Stacks in slots that would take more of what they hold from automation, or null without an item handler. */
        java.util.List<ItemStack> insertableItems(BlockEntity block);

        /** mB per fluid in tanks that can be filled, or null without a fluid handler. */
        java.util.Map<net.minecraft.world.level.material.Fluid, Long> fluids(BlockEntity block);
    }

    public static Storage storage = new Storage() {
        @Override
        public java.util.List<ItemStack> insertableItems(BlockEntity block) {
            return null;
        }

        @Override
        public java.util.Map<net.minecraft.world.level.material.Fluid, Long> fluids(BlockEntity block) {
            return null;
        }
    };

    /** A filled fluid container: the fluid and the mB one of it holds. */
    public record Contents(net.minecraft.world.level.material.Fluid fluid, long amount) {}

    /** Whether a single item of this stack can give up a part of its fluid, as a tank can and a bucket can't. */
    public static Predicate<ItemStack> drainsInParts = stack -> false;

    /** The fluid inside a single item of this stack, or null. */
    public static Function<ItemStack, Contents> contentsOf = stack -> null;

    private NeiKit() {
    }

    /** Called by both sides' entry points; on a client with the mod the second call does nothing. */
    public static void init(Path configDir) {
        if (settings != null) return;
        settings = new Settings(configDir.resolve(MODID + ".properties"));
        try {
            settings.load();
        } catch (IOException e) {
            LOGGER.warn("Could not read the NEI Kit config; using defaults", e);
        }
    }

    public static void saveSettings() {
        try {
            settings.save();
        } catch (IOException e) {
            LOGGER.warn("Could not save the NEI Kit config", e);
        }
    }

    //#if >=26.1.2
    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MODID, path);
    }
    //#elif >=1.21.1
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
    //#else
    public static ResourceLocation id(String path) {
        return new ResourceLocation(MODID, path);
    }
    //#endif
}
