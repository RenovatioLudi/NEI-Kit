package gtnhqol.neikit.neoforge;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.ProbeServer;
import gtnhqol.neikit.preparation.Preparation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Both sides: the machine reading packets and the loader's item and fluid capabilities. */
@Mod(NeiKit.MODID)
public final class NeoForgeMod {

    public NeoForgeMod(IEventBus modBus) {
        NeiKit.init(FMLPaths.CONFIGDIR.get());
        NeiKit.storage = new NeoForgeStorage();
        Preparation.playerData = new NeoForgePlayerData();
        NeiKit.contentsOf = NeoForgeStorage::contentsOf;
        NeiKit.drainsInParts = NeoForgeStorage::drainsInParts;
        //#if <=26.3
        if (ModList.get().isLoaded("ae2")) gtnhqol.neikit.ae2.Ae2Terminals.register();
        //#endif
        NeiKit.toPlayer = (player, payload) -> {
            //#if >=26.1.2
            if (player.connection.hasChannel(payload.type())) PacketDistributor.sendToPlayer(player, payload);
            //#else
            if (player.connection.hasChannel(payload.type().id())) PacketDistributor.sendToPlayer(player, payload);
            //#endif
        };
        modBus.addListener((RegisterPayloadHandlersEvent event) -> {
            PayloadRegistrar registrar = event.registrar("1").optional();
            for (Packets.Kind<?> kind : Packets.all()) register(registrar, kind);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            ProbeServer.clear();
            Preparation.clear();
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) ->
                ProbeServer.forget(event.getEntity().getUUID()));
    }

    private static <T extends Packets.Payload> void register(PayloadRegistrar registrar, Packets.Kind<T> kind) {
        if (kind.toServer) {
            registrar.playToServer(kind.type, kind.codec,
                    (packet, context) -> kind.handler.accept(packet, (ServerPlayer) context.player()));
        } else {
            registrar.playToClient(kind.type, kind.codec, (packet, context) -> kind.handler.accept(packet, null));
        }
    }
}
