package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.Settings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
//#if <=1.20.1
import net.minecraft.client.gui.GuiGraphics;
//#endif

/** The settings, two columns of switches and sliders above the lists. Saved when the screen closes. */
public final class ConfigScreen extends Screen {
    private static final int ROW = 21;
    private static final int COLUMN = 180;

    private final Screen parent;

    ConfigScreen(Screen parent) {
        super(Component.translatable("neikit.config.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Settings settings = NeiKit.settings;
        int left = width / 2 - COLUMN - 2;
        int right = width / 2 + 2;
        // The lowest scaled height is 240, which fits only with the rows touching.
        int step = height < 250 ? 20 : ROW;
        int top = step < ROW ? 16 : (height - 11 * ROW) / 2 + 8;
        StringWidget heading = new StringWidget(width / 2 - 100, top - 14, 200, 10, title, font);
        addRenderableWidget(heading);

        int row = top;
        toggle(left, row, "hud.enabled", () -> settings.hudEnabled, value -> settings.hudEnabled = value);
        row += step;
        addRenderableWidget(Button.builder(corner(), button -> {
            settings.corner = Settings.Corner.values()[(settings.corner.ordinal() + 1) % Settings.Corner.values().length];
            button.setMessage(corner());
        }).bounds(left, row, COLUMN, 20).build());
        row += step;
        slider(left, row, "hud.offsetX", 0, 1000, settings.offsetX, value -> settings.offsetX = value);
        row += step;
        slider(left, row, "hud.offsetY", 0, 1000, settings.offsetY, value -> settings.offsetY = value);
        row += step;
        slider(left, row, "hud.maxRows", 1, 40, settings.maxRows, value -> settings.maxRows = value);
        row += step;
        slider(left, row, "hud.maxWidth", 100, 500, settings.maxWidth, value -> settings.maxWidth = value);
        row += step;
        toggle(left, row, "lan.enabled", () -> settings.lanEnabled, value -> settings.lanEnabled = value);

        row = top;
        toggle(right, row, "machines.enabled", () -> settings.machineMarkers, value -> settings.machineMarkers = value);
        row += step;
        slider(right, row, "machines.radius", 1, 64, settings.machineRadius, value -> settings.machineRadius = value);
        row += step;
        // Tenths, from 0.5 to 2.
        addRenderableWidget(new Slider(right, row, "machines.scale", 5, 20, Math.round(settings.machineScale * 10),
                value -> settings.machineScale = value / 10.0F, value -> String.valueOf(value / 10.0F)));
        row += step;
        toggle(right, row, "machines.outline", () -> settings.machineOutline, value -> settings.machineOutline = value);
        row += step;
        toggle(right, row, "machines.manualAssign", () -> settings.manualAssign, value -> settings.manualAssign = value);
        row += step;
        field(right, row, COLUMN, "lan.port", String.valueOf(settings.lanPort), text -> {
            try {
                int port = Integer.parseInt(text.trim());
                if (port >= 1 && port <= 65535) settings.lanPort = port;
            } catch (NumberFormatException ignored) {
                // Half-typed input keeps the old port.
            }
        });

        row += step;
        addRenderableWidget(Button.builder(destination(), button -> {
            settings.pullPriority = settings.pullPriority.next();
            button.setMessage(destination());
        }).bounds(right, row, COLUMN, 20).build());

        row = top + 7 * step;
        int wide = 2 * COLUMN + 4;
        field(left, row, wide, "machines.hiddenCategories", join(settings.hiddenCategories),
                text -> settings.hiddenCategories = new LinkedHashSet<>(split(text)));
        row += step;
        field(left, row, wide, "recipetabs.hidden", join(settings.tabHidden), text -> settings.tabHidden = split(text));
        row += step;
        field(left, row, wide, "recipetabs.order", join(settings.tabOrder), text -> settings.tabOrder = split(text));
        row += step + 2;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(width / 2 - 75, row, 150, 20).build());
    }

    private static String join(Iterable<String> values) {
        return String.join(", ", values);
    }

    private static List<String> split(String text) {
        return new ArrayList<>(Arrays.stream(text.split(",")).map(String::trim).filter(value -> !value.isEmpty()).toList());
    }

    private static Component label(String key) {
        return Component.translatable("neikit.config." + key);
    }

    private static Component corner() {
        return CommonComponents.optionNameValue(label("hud.corner"),
                Component.translatable("neikit.config.hud.corner." + NeiKit.settings.corner.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private static Component destination() {
        return CommonComponents.optionNameValue(label("preparation.pullPriority"),
                Component.translatable("neikit.preparation.priority." + NeiKit.settings.pullPriority.name()));
    }

    private void toggle(int x, int y, String key, Supplier<Boolean> get, Consumer<Boolean> set) {
        addRenderableWidget(Button.builder(CommonComponents.optionStatus(label(key), get.get()), button -> {
            set.accept(!get.get());
            button.setMessage(CommonComponents.optionStatus(label(key), get.get()));
        }).bounds(x, y, COLUMN, 20).build());
    }

    private void slider(int x, int y, String key, int min, int max, int value, IntConsumer set) {
        addRenderableWidget(new Slider(x, y, key, min, max, value, set, String::valueOf));
    }

    /** A labelled text field; the label takes the left part of the row. */
    private void field(int x, int y, int rowWidth, String key, String value, Consumer<String> set) {
        int labelWidth = Math.min(rowWidth / 2, 130);
        //#if <=1.20.1
        // This version's text widget centres its text and draws past its width, into the box.
        String text = label(key).getString();
        if (font.width(text) > labelWidth) text = font.plainSubstrByWidth(text, labelWidth - font.width("...")) + "...";
        addRenderableWidget(new StringWidget(x, y + 5, labelWidth, 10, Component.literal(text), font).alignLeft());
        //#else
        addRenderableWidget(new StringWidget(x, y + 5, labelWidth, 10, label(key), font));
        //#endif
        EditBox box = new EditBox(font, x + labelWidth + 2, y + 1, rowWidth - labelWidth - 3, 18, label(key));
        box.setMaxLength(2000);
        box.setValue(value);
        box.setResponder(set);
        addRenderableWidget(box);
    }

    private static final class Slider extends AbstractSliderButton {
        private final String key;
        private final int min;
        private final int max;
        private final IntConsumer set;
        private final java.util.function.IntFunction<String> shown;

        Slider(int x, int y, String key, int min, int max, int current, IntConsumer set,
                java.util.function.IntFunction<String> shown) {
            super(x, y, COLUMN, 20, Component.empty(), (double) (current - min) / (max - min));
            this.key = key;
            this.min = min;
            this.max = max;
            this.set = set;
            this.shown = shown;
            updateMessage();
        }

        private int number() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(CommonComponents.optionNameValue(label(key), Component.literal(shown.apply(number()))));
        }

        @Override
        protected void applyValue() {
            set.accept(number());
        }
    }

    //#if <=1.20.1
    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
    //#endif

    @Override
    public void onClose() {
        NeiKit.saveSettings();
        Client.applyConfig();
        Compat.setScreen(minecraft, parent);
    }

    // The original's settings screen leaves the game running.
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        // Also reached when another screen takes this one's place.
        NeiKit.saveSettings();
        Client.applyConfig();
    }
}
