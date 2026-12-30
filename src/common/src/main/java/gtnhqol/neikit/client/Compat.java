package gtnhqol.neikit.client;

import java.net.URI;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

/** Client calls that moved between Minecraft versions. */
public final class Compat {

    private Compat() {
    }

    public static Screen screen(Minecraft mc) {
        //#if <=26.1.2
        return mc.screen;
        //#else
        return mc.gui.screen();
        //#endif
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        //#if <=26.1.2
        mc.setScreen(screen);
        //#else
        mc.gui.setScreen(screen);
        //#endif
    }

    public static boolean guiHidden(Minecraft mc) {
        //#if <=26.1.2
        return mc.options.hideGui;
        //#else
        return mc.gui.hud.isHidden();
        //#endif
    }

    public static void chat(Minecraft mc, Component message) {
        if (mc.player == null) return;
        //#if <=1.21.1
        mc.player.displayClientMessage(message, false);
        //#else
        mc.player.sendSystemMessage(message);
        //#endif
    }

    static ClickEvent openUrl(String url) {
        //#if <=1.21.1
        return new ClickEvent(ClickEvent.Action.OPEN_URL, url);
        //#else
        return new ClickEvent.OpenUrl(URI.create(url));
        //#endif
    }

    /** Whether the key bound to this mapping is held down. */
    static boolean keyDown(Minecraft mc, KeyMapping mapping) {
        int key = InputConstants.getKey(mapping.saveString()).getValue();
        if (key < 0) return false;
        //#if <=1.21.1
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), key);
        //#elif <=26.2
        return InputConstants.isKeyDown(mc.getWindow(), key);
        //#else
        return InputConstants.isKeyDown(key);
        //#endif
    }
}
