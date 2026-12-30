package gtnhqol.neikit.fabric;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.ProbeServer;
import gtnhqol.neikit.preparation.Preparation;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
//#if <=1.20.1
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
//#else
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
//#endif

/** Both sides (fabric.mod.json, "main"): the machine reading packets and the loader's item and fluid storage. */
public final class FabricEntry implements ModInitializer {

    @Override
    public void onInitialize() {
        NeiKit.storage = new FabricStorage();
        NeiKit.init(FabricLoader.getInstance().getConfigDir());
        FabricPlayerData.register();
        NeiKit.contentsOf = FabricStorage::contentsOf;
        NeiKit.drainsInParts = FabricStorage::drainsInParts;
        //#if 1.20.1
        if (FabricLoader.getInstance().isModLoaded("ae2")) gtnhqol.neikit.ae2.Ae2Terminals.register();
        //#endif

        //#if <=1.20.1
        NeiKit.toPlayer = (player, payload) -> {
            if (!ServerPlayNetworking.canSend(player, payload.kind().id)) return;
            FriendlyByteBuf buf = PacketByteBufs.create();
            payload.write(buf);
            ServerPlayNetworking.send(player, payload.kind().id, buf);
        };
        //#else
        NeiKit.toPlayer = (player, payload) -> {
            if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
        };
        //#endif

        for (Packets.Kind<?> kind : Packets.all()) register(kind);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ProbeServer.clear();
            Preparation.clear();
        });
        // Fabric can call this from the network thread
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> ProbeServer.forget(handler.player.getUUID())));
    }

    private static <T extends Packets.Payload> void register(Packets.Kind<T> kind) {
        //#if 1.21.1
        if (kind.toServer) PayloadTypeRegistry.playC2S().register(kind.type, kind.codec);
        else PayloadTypeRegistry.playS2C().register(kind.type, kind.codec);
        //#elif >1.21.1
        if (kind.toServer) PayloadTypeRegistry.serverboundPlay().register(kind.type, kind.codec);
        else PayloadTypeRegistry.clientboundPlay().register(kind.type, kind.codec);
        //#endif
        if (!kind.toServer) return;
        //#if <=1.20.1
        ServerPlayNetworking.registerGlobalReceiver(kind.id, (server, player, handler, buf, sender) -> {
            T packet = kind.reader.apply(buf);
            server.execute(() -> kind.handler.accept(packet, player));
        });
        //#else
        ServerPlayNetworking.registerGlobalReceiver(kind.type,
                (packet, context) -> kind.handler.accept(packet, context.player()));
        //#endif
    }
}
