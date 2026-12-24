package gtnhqol.neikit.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.item.ItemStack;
//#if <=1.21.1
import net.minecraft.client.gui.GuiGraphics;
//#else
import net.minecraft.client.gui.GuiGraphicsExtractor;
//#endif

/** The handful of drawing calls the overlays need, which differ between Minecraft versions. */
public final class Gfx {

    //#if <=1.21.1
    private final GuiGraphics graphics;

    public Gfx(GuiGraphics graphics) {
        this.graphics = graphics;
    }
    //#else
    private final GuiGraphicsExtractor graphics;

    public Gfx(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
    }
    //#endif

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    public void fill(int x0, int y0, int x1, int y1, int argb) {
        graphics.fill(x0, y0, x1, y1, argb);
    }

    /** Text with a shadow, as all of the original's overlay text has. */
    public void text(String text, int x, int y, int rgb) {
        //#if <=1.21.1
        graphics.drawString(font(), text, x, y, 0xFF000000 | rgb);
        //#else
        graphics.text(font(), text, x, y, 0xFF000000 | rgb);
        //#endif
    }

    /** Styled text with a shadow. */
    public void text(net.minecraft.network.chat.Component text, int x, int y) {
        //#if <=1.21.1
        graphics.drawString(font(), text, x, y, 0xFFFFFFFF);
        //#else
        graphics.text(font(), text, x, y, 0xFFFFFFFF);
        //#endif
    }

    /** An item with its durability bar, and {@code count} in the corner when it is not empty. */
    public void item(ItemStack stack, int x, int y, String count) {
        icon(stack, x, y);
        //#if <=1.21.1
        graphics.renderItemDecorations(font(), stack, x, y, count);
        //#else
        graphics.itemDecorations(font(), stack, x, y, count);
        //#endif
    }

    /** An item with its durability bar and, above one, its count. */
    public void stack(ItemStack stack, int x, int y) {
        icon(stack, x, y);
        //#if <=1.21.1
        graphics.renderItemDecorations(font(), stack, x, y);
        //#else
        graphics.itemDecorations(font(), stack, x, y);
        //#endif
    }

    private void icon(ItemStack stack, int x, int y) {
        Viewer viewer = Client.viewer();
        if (viewer != null && viewer.icon(graphics, stack, x, y)) return;
        //#if <=1.21.1
        graphics.renderItem(stack, x, y);
        //#else
        graphics.item(stack, x, y);
        //#endif
    }

    /** Puts what is drawn next above the items drawn so far. Call between {@link #push} and {@link #pop}. */
    public void raise() {
        //#if <=1.21.1
        graphics.pose().translate(0, 0, 200);
        //#else
        graphics.nextStratum();
        //#endif
    }

    /** Text without a shadow, as vanilla draws container labels. */
    public void label(String text, int x, int y, int argb) {
        //#if <=1.21.1
        graphics.drawString(font(), text, x, y, argb, false);
        //#else
        graphics.text(font(), text, x, y, argb, false);
        //#endif
    }

    public void push() {
        //#if <=1.21.1
        graphics.pose().pushPose();
        //#else
        graphics.pose().pushMatrix();
        //#endif
    }

    public void pop() {
        //#if <=1.21.1
        graphics.pose().popPose();
        //#else
        graphics.pose().popMatrix();
        //#endif
    }

    public void translate(float x, float y) {
        //#if <=1.21.1
        graphics.pose().translate(x, y, 0);
        //#else
        graphics.pose().translate(x, y);
        //#endif
    }

    public void scale(float scale) {
        //#if <=1.21.1
        graphics.pose().scale(scale, scale, 1);
        //#else
        graphics.pose().scale(scale, scale);
        //#endif
    }

    /** A straight line {@code thickness} screen pixels wide between two points in GUI coordinates. */
    public void line(float x0, float y0, float x1, float y1, float thickness, int argb) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= 0) return;
        float pixel = 1.0F / (float) Minecraft.getInstance().getWindow().getGuiScale();
        float angle = (float) Math.atan2(dy, dx);
        push();
        translate(x0, y0);
        //#if <=1.21.1
        graphics.pose().mulPose(com.mojang.math.Axis.ZP.rotation(angle));
        //#else
        graphics.pose().rotate(angle);
        //#endif
        scale(pixel);
        translate(0, -thickness / 2);
        fill(0, 0, Math.round(length / pixel), Math.max(1, Math.round(thickness)), argb);
        pop();
    }

    /** {@code text} cut to {@code width} pixels, ending in an ellipsis. */
    public static String fit(String text, int width) {
        Font font = font();
        if (font.width(text) <= width) return text;
        int space = width - font.width("…");
        return space >= 0 ? font.plainSubstrByWidth(text, space) + "…" : "";
    }
}
