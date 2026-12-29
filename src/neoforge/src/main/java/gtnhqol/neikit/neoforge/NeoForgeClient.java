package gtnhqol.neikit.neoforge;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.Packets;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Commands;
import gtnhqol.neikit.client.Gfx;
import gtnhqol.neikit.preparation.client.PrepClient;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
//#if <=26.3
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
//#else
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
//#endif
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
//#if <=1.21.1
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
//#else
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
//#endif

/** The client part: the HUD layer, the pull key, /neikit and the mod list's config button. */
@Mod(value = NeiKit.MODID, dist = Dist.CLIENT)
public final class NeoForgeClient {

    public NeoForgeClient(IEventBus modBus, ModContainer container) {
        Client.init(FMLPaths.CONFIGDIR.get(), ModList.get().isLoaded("notenoughitems"));

        //#if <=1.21.1
        NeiKit.toServer = PacketDistributor::sendToServer;
        NeiKit.serverHasMod = () -> Minecraft.getInstance().getConnection() != null
                && Minecraft.getInstance().getConnection().hasChannel(Packets.PROBE_REQUEST.type.id());
        //#else
        NeiKit.toServer = ClientPacketDistributor::sendToServer;
        NeiKit.serverHasMod = () -> Minecraft.getInstance().getConnection() != null
                && Minecraft.getInstance().getConnection().hasChannel(Packets.PROBE_REQUEST.type);
        //#endif

        // Over the rest of the HUD, as the original draws after the whole frame.
        //#if <=26.3
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(NeiKit.id("hud"),
                (graphics, delta) -> Client.render(new Gfx(graphics))));
        //#else
        // NeoForge renamed its GUI layers to HUD layers during the 26.4 betas.
        modBus.addListener((RegisterHudLayersEvent event) -> event.registerAboveAll(NeiKit.id("hud"),
                graphics -> Client.render(new Gfx(graphics))));
        //#endif

        //#if <=1.21.1
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                Client.world(event.getProjectionMatrix(), event.getModelViewMatrix(), event.getCamera().getPosition(),
                        event.getPartialTick().getGameTimeDeltaPartialTick(false));
            }
        });
        //#endif

        // NEI's pull key. NEI cancels every key while its crafting tree is open, and on some versions its handler runs
        // first, so cancelled presses are taken too.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, ScreenEvent.KeyPressed.Pre.class, event -> {
            //#if <=1.21.1
            if (Client.keyPressed(event.getScreen(), event.getKeyCode(), event.getScanCode())) event.setCanceled(true);
            //#else
            if (Client.keyPressed(event.getScreen(), event.getKeyEvent())) event.setCanceled(true);
            //#endif
        });

        PrepClient.init(ModList.get().isLoaded("notenoughitems"));
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) ->
                PrepClient.screenInit(event.getScreen(), event::addListener));

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            Client.tick(Minecraft.getInstance());
            PrepClient.tick(Minecraft.getInstance());
        });
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(
                Commands.<CommandSourceStack>tree((source, text) -> source.sendSuccess(() -> text, false))));
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> Client.configScreen(parent));
    }
}
