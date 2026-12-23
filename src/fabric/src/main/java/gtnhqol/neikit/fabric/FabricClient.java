package gtnhqol.neikit.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import gtnhqol.neikit.NeiKit;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
//#if <=1.21.1
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
//#else
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.resources.Identifier;
//#endif
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;

/** The Fabric entry point (fabric.mod.json, "client"). */
public final class FabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        //#if <=1.21.1
        NeiKit.hello = KeyBindingHelper.registerKeyBinding(new KeyMapping(NeiKit.KEY_HELLO,
                InputConstants.Type.KEYSYM, InputConstants.KEY_H, NeiKit.CATEGORY));
        //#elif <=26.2
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(NeiKit.MODID, "main"));
        NeiKit.hello = KeyMappingHelper.registerKeyMapping(new KeyMapping(NeiKit.KEY_HELLO,
                InputConstants.Type.KEYSYM, InputConstants.KEY_H, category));
        //#else
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(NeiKit.MODID, "main"));
        NeiKit.hello = KeyMappingHelper.registerKeyMapping(new KeyMapping(NeiKit.KEY_HELLO,
                InputConstants.Type.KEYBOARD, InputConstants.KEY_H, category));
        //#endif

        ClientTickEvents.END_CLIENT_TICK.register(mc -> NeiKit.onClientTick());
        ClientLifecycleEvents.CLIENT_STARTED.register(mc ->
                NeiKit.onClientStarted(FabricLoader.getInstance().isModLoaded("notenoughitems")));
    }
}
