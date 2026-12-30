package gtnhqol.neikit.preparation.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Gfx;
import gtnhqol.neikit.core.Settings;
import gtnhqol.neikit.preparation.PrepPackets;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
//#if <=1.21.1
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
//#else
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.InputWithModifiers;
//#endif

/** Opens the area; Ctrl-click changes where pulled items go. The chest is tinted by that choice. */
final class PrepButton extends AbstractButton {

    PrepButton(int x, int y, int width, int height) {
        super(x, y, width, height, CommonComponents.EMPTY);
        describe();
    }

    private void describe() {
        List<Component> lines = lines();
        setTooltip(Tooltip.create(lines.get(0).copy().append("\n").append(lines.get(1)).append("\n")
                .append(lines.get(2))));
    }

    /** The button's tooltip: the area, where pulled items go, and how to change that. */
    static List<Component> lines() {
        Settings.PullPriority priority = NeiKit.settings.pullPriority;
        ChatFormatting color = switch (priority) {
            case PREPARATION_FIRST -> ChatFormatting.AQUA;
            case PLAYER_FIRST -> ChatFormatting.GRAY;
            case PLAYER_ONLY -> ChatFormatting.RED;
        };
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        return List.of(Component.translatable("neikit.preparation.title"),
                Component.translatable("neikit.preparation.priority." + priority.name()).withStyle(color),
                Component.translatable("neikit.preparation.cycle", mac ? "CMD" : "CTRL"));
    }

    static void press(boolean control) {
        if (!control) {
            PrepClient.send(PrepPackets.OPEN);
            return;
        }
        NeiKit.settings.pullPriority = NeiKit.settings.pullPriority.next();
        NeiKit.saveSettings();
    }

    //#if <=1.21.1
    @Override
    public void onPress() {
        press(Screen.hasControlDown());
        describe();
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderWidget(graphics, mouseX, mouseY, partialTick);
        icon(new Gfx(graphics));
    }
    //#else
    @Override
    public void onPress(InputWithModifiers input) {
        press(input.hasControlDown() || Minecraft.getInstance().hasControlDown());
        describe();
    }
    //#endif

    //#if <=1.21.1
    //#elif <=26.3
    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        extractDefaultSprite(graphics);
        icon(new Gfx(graphics));
    }
    //#else
    @Override
    protected void extractContents(GuiGraphicsExtractor graphics) {
        extractDefaultSprite(graphics);
        icon(new Gfx(graphics));
    }
    //#endif

    /** The original's 12x10 chest. */
    private void icon(Gfx gfx) {
        int left = getX() + (width - 12) / 2;
        int top = getY() + (height - 10) / 2;
        int color = switch (NeiKit.settings.pullPriority) {
            case PREPARATION_FIRST -> 0x6A9ED1;
            case PLAYER_FIRST -> 0x979CA3;
            case PLAYER_ONLY -> 0xC9726D;
        };
        gfx.fill(left + 1, top, left + 11, top + 1, shade(color, 0.50F));
        gfx.fill(left, top + 1, left + 12, top + 10, shade(color, 0.50F));
        gfx.fill(left + 2, top + 1, left + 10, top + 2, shade(color, 1.24F));
        gfx.fill(left + 1, top + 2, left + 11, top + 5, shade(color, 1.12F));
        gfx.fill(left + 1, top + 6, left + 11, top + 9, shade(color, 0.88F));
        gfx.fill(left + 10, top + 6, left + 11, top + 9, shade(color, 0.68F));
        gfx.fill(left + 5, top + 4, left + 7, top + 7, 0xFFE2D7B3);
        gfx.fill(left + 5, top + 7, left + 7, top + 8, 0xFF8B826B);
    }

    private static int shade(int color, float factor) {
        return 0xFF000000 | channel(color >> 16, factor) << 16 | channel(color >> 8, factor) << 8
                | channel(color, factor);
    }

    private static int channel(int color, float factor) {
        return Math.min(255, Math.round((color & 255) * factor));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
