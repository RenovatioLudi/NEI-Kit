package gtnhqol.neikit.forge;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.ProbeServer;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Commands;
import gtnhqol.neikit.client.Gfx;
import gtnhqol.neikit.preparation.client.PrepClient;
import gtnhqol.neikit.preparation.Preparation;
import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.ICustomPacket;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.apache.commons.lang3.tuple.Pair;

/** The Forge 1.20.1 entry point. Neither side needs the mod on the other. */
@Mod(NeiKit.MODID)
public final class ForgeEntry {

    public ForgeEntry() {
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> IExtensionPoint.DisplayTest.IGNORESERVERONLY,
                        (remote, isServer) -> true));
        NeiKit.storage = new ForgeStorage();
        NeiKit.contentsOf = ForgeStorage::contentsOf;
        NeiKit.drainsInParts = ForgeStorage::drainsInParts;

        NeiKit.init(FMLPaths.CONFIGDIR.get());
        Preparation.playerData = new ForgePlayerData();
        if (ModList.get().isLoaded("ae2")) gtnhqol.neikit.ae2.Ae2Terminals.register();

        Map<ResourceLocation, EventNetworkChannel> channels = new HashMap<>();
        for (Packets.Kind<?> kind : Packets.all()) {
            EventNetworkChannel channel = channel(kind.id);
            channels.put(kind.id, channel);
            if (kind.toServer) receiveFromClient(channel, kind);
        }
        NeiKit.toPlayer = (player, payload) -> send(channels.get(payload.kind().id), player, payload);
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            ProbeServer.clear();
            Preparation.clear();
        });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) ->
                ProbeServer.forget(event.getEntity().getUUID()));
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientSide.init(FMLJavaModLoadingContext.get().getModEventBus(), channels);
        }
    }

    private static <T extends Packets.Payload> void receiveFromClient(EventNetworkChannel channel, Packets.Kind<T> kind) {
        channel.addListener((NetworkEvent.ClientCustomPayloadEvent event) -> {
            T packet = kind.reader.apply(event.getPayload());
            NetworkEvent.Context context = event.getSource().get();
            ServerPlayer sender = context.getSender();
            context.enqueueWork(() -> kind.handler.accept(packet, sender));
            context.setPacketHandled(true);
        });
    }

    private static EventNetworkChannel channel(ResourceLocation id) {
        return NetworkRegistry.newEventChannel(id, () -> "1", version -> true, version -> true);
    }

    private static void send(EventNetworkChannel channel, ServerPlayer player, Packets.Payload payload) {
        if (!channel.isRemotePresent(player.connection.connection)) return;
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        payload.write(buf);
        ICustomPacket<Packet<?>> packet =
                NetworkDirection.PLAY_TO_CLIENT.buildPacket(Pair.of(buf, 0), payload.kind().id);
        player.connection.send(packet.getThis());
    }

    /** Kept in its own class so a server never loads the client classes it names. */
    private static final class ClientSide {
        static void init(IEventBus modBus, Map<ResourceLocation, EventNetworkChannel> channels) {
            Client.init(FMLPaths.CONFIGDIR.get(), ModList.get().isLoaded("notenoughitems"));

            NeiKit.serverHasMod = () -> Minecraft.getInstance().getConnection() != null
                    && channels.get(Packets.PROBE_REQUEST.id).isRemotePresent(Minecraft.getInstance().getConnection().getConnection());
            NeiKit.toServer = payload -> {
                FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
                payload.write(buf);
                ICustomPacket<Packet<?>> packet =
                        NetworkDirection.PLAY_TO_SERVER.buildPacket(Pair.of(buf, 0), payload.kind().id);
                Minecraft.getInstance().getConnection().send(packet.getThis());
            };
            for (Packets.Kind<?> kind : Packets.all()) {
                if (!kind.toServer) receiveFromServer(channels.get(kind.id), kind);
            }

            // Over the rest of the HUD, as the original draws after the whole frame.
            modBus.addListener((RegisterGuiOverlaysEvent event) -> event.registerAboveAll("hud",
                    (gui, graphics, partialTick, width, height) -> Client.render(new Gfx(graphics))));
            MinecraftForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
                if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                    Client.world(event.getProjectionMatrix(), event.getPoseStack().last().pose(),
                            event.getCamera().getPosition(), event.getPartialTick());
                }
            });
            // NEI's pull key. NEI cancels every key while its crafting tree is open, and on some versions its handler runs
            // first, so cancelled presses are taken too.
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, ScreenEvent.KeyPressed.Pre.class, event -> {
                if (Client.keyPressed(event.getScreen(), event.getKeyCode(), event.getScanCode())) {
                    event.setCanceled(true);
                }
            });
            PrepClient.init(ModList.get().isLoaded("notenoughitems"));
            MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) ->
                    PrepClient.screenInit(event.getScreen(), event::addListener));
            MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
                if (event.phase != TickEvent.Phase.END) return;
                Client.tick(Minecraft.getInstance());
                PrepClient.tick(Minecraft.getInstance());
            });
            MinecraftForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(
                    Commands.<CommandSourceStack>tree((source, text) -> source.sendSuccess(() -> text, false))));
            ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> Client.configScreen(parent)));
        }
    
        private static <T extends Packets.Payload> void receiveFromServer(EventNetworkChannel channel,
                Packets.Kind<T> kind) {
            channel.addListener((NetworkEvent.ServerCustomPayloadEvent event) -> {
                T packet = kind.reader.apply(event.getPayload());
                NetworkEvent.Context context = event.getSource().get();
                context.enqueueWork(() -> kind.handler.accept(packet, null));
                context.setPacketHandled(true);
            });
        }
}
}
