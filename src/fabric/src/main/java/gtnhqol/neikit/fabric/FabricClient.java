package gtnhqol.neikit.fabric;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Commands;
import gtnhqol.neikit.client.Gfx;
import gtnhqol.neikit.preparation.client.PrepClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.loader.api.FabricLoader;
//#if <=1.21.1
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.resources.ResourceLocation;
//#else
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
//#endif
//#if <=1.20.1
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
//#endif

/** The Fabric client entry point (fabric.mod.json, "client"). */
public final class FabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        Client.init(FabricLoader.getInstance().getConfigDir(),
                FabricLoader.getInstance().isModLoaded("notenoughitems"));

        PrepClient.init(FabricLoader.getInstance().isModLoaded("notenoughitems"));

        ClientTickEvents.END_CLIENT_TICK.register(Client::tick);
        ClientTickEvents.END_CLIENT_TICK.register(PrepClient::tick);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                //#if <=1.21.1
                PrepClient.screenInit(screen, widget -> Screens.getButtons(screen).add(widget)));
                //#else
                PrepClient.screenInit(screen, widget -> Screens.getWidgets(screen).add(widget)));
                //#endif
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(Commands.<FabricClientCommandSource>tree(FabricClientCommandSource::sendFeedback)));

        for (Packets.Kind<?> kind : Packets.all()) {
            if (!kind.toServer) receive(kind);
        }
        //#if <=1.20.1
        NeiKit.serverHasMod = () -> ClientPlayNetworking.canSend(Packets.PROBE_REQUEST.id);
        NeiKit.toServer = payload -> {
            FriendlyByteBuf buf = PacketByteBufs.create();
            payload.write(buf);
            ClientPlayNetworking.send(payload.kind().id, buf);
        };
        //#else
        NeiKit.serverHasMod = () -> ClientPlayNetworking.canSend(Packets.PROBE_REQUEST.type);
        NeiKit.toServer = ClientPlayNetworking::send;
        //#endif

        // Over the rest of the HUD, as the original draws after the whole frame.
        //#if <=1.21.1
        HudRenderCallback.EVENT.register((graphics, delta) -> Client.render(new Gfx(graphics)));
        //#elif <=26.3
        HudElementRegistry.addLast(NeiKit.id("hud"), (graphics, delta) -> Client.render(new Gfx(graphics)));
        //#else
        HudElementRegistry.addLast(NeiKit.id("hud"), graphics -> Client.render(new Gfx(graphics)));
        //#endif

        //#if <=1.20.1
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context -> Client.world(context.projectionMatrix(),
                context.matrixStack().last().pose(), context.camera().getPosition(), context.tickDelta()));
        //#elif <=1.21.1
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context -> Client.world(context.projectionMatrix(),
                context.positionMatrix(), context.camera().getPosition(),
                context.tickCounter().getGameTimeDeltaPartialTick(false)));
        //#endif

        // Before NEI's own key handler, which would otherwise take the pull key first.
        ScreenEvents.BEFORE_INIT.register((client, screen, width, height) -> {
            Event<ScreenKeyboardEvents.AllowKeyPress> event = ScreenKeyboardEvents.allowKeyPress(screen);
            event.addPhaseOrdering(NeiKit.id("pull"), Event.DEFAULT_PHASE);
            //#if 1.20.1
            event.addPhaseOrdering(NeiKit.id("pull"), new ResourceLocation("notenoughitems", "early"));
            //#elif 1.21.1
            event.addPhaseOrdering(NeiKit.id("pull"), ResourceLocation.fromNamespaceAndPath("notenoughitems", "early"));
            //#endif
            //#if <=1.21.1
            event.register(NeiKit.id("pull"), (current, key, scancode, modifiers) ->
                    !Client.keyPressed(current, key, scancode));
            //#else
            event.register(NeiKit.id("pull"), (current, key) -> !Client.keyPressed(current, key));
            //#endif
        });
    }

    private static <T extends Packets.Payload> void receive(Packets.Kind<T> kind) {
        //#if <=1.20.1
        ClientPlayNetworking.registerGlobalReceiver(kind.id, (client, handler, buf, sender) -> {
            T packet = kind.reader.apply(buf);
            client.execute(() -> kind.handler.accept(packet, null));
        });
        //#else
        ClientPlayNetworking.registerGlobalReceiver(kind.type,
                (packet, context) -> kind.handler.accept(packet, null));
        //#endif
    }
}
