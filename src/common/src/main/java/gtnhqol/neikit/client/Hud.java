package gtnhqol.neikit.client;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.core.PanelLayout;
import gtnhqol.neikit.core.Plan;
import gtnhqol.neikit.core.Settings;
import net.minecraft.client.resources.language.I18n;

/** The crafting plan in a screen corner. Sizes and colors are the original's. */
final class Hud {
    private static final int PAD = 5;
    private static final int ROW_HEIGHT = 19;
    private static final int ICON = 16;
    static final int TEXT = 0xE6EEF8;
    private static final int MUTED = 0xA7B9CF;
    private static final int GATHER = 0xFFA5AB;
    private static final int READY = 0x87EAC0;
    private static final int STAGED = 0xC6A3FF;
    private static final int WAITING = 0xF8D484;
    private static final int WORKBENCH = 0x8FC5FF;

    private Hud() {
    }

    /** Draws the plan and returns the space it took, which machine panels then keep clear of. */
    static PanelLayout.Box draw(Gfx gfx, int screenWidth, int screenHeight, Plan plan, Viewer viewer) {
        Settings settings = NeiKit.settings;
        int width = Math.min(settings.maxWidth, screenWidth);
        int lineHeight = Gfx.font().lineHeight + 3;
        int headerHeight = lineHeight + 2 * PAD;
        int footerHeight = plan.blocked.isEmpty() ? 0 : lineHeight;
        int height = headerHeight + footerHeight;
        int rows = 0;
        int limit = Math.min(plan.steps.size(), settings.maxRows);
        while (rows < limit && height + ROW_HEIGHT <= screenHeight) {
            height += ROW_HEIGHT;
            rows++;
        }
        boolean overflow = rows < plan.steps.size();
        if (overflow) {
            height += lineHeight;
            while (rows > 0 && height > screenHeight) {
                height -= ROW_HEIGHT;
                rows--;
            }
        }
        int xInset = Math.min(settings.offsetX, screenWidth - width);
        int yInset = Math.min(settings.offsetY, Math.max(0, screenHeight - height));
        int x = settings.corner.right() ? screenWidth - width - xInset : xInset;
        int y = settings.corner.bottom() ? screenHeight - height - yInset : yInset;

        gfx.fill(x, y, x + width, y + height, 0xE8161D2A);
        gfx.fill(x, y, x + width, y + 1, 0xFF7397BC);
        text(gfx, I18n.get("neikit.hud.title"), x + PAD, y + PAD, width - 2 * PAD, TEXT);
        int rowY = y + headerHeight - PAD;
        for (int i = 0; i < rows; i++) {
            drawStep(gfx, plan.steps.get(i), x, rowY, width, plan.workbenchReady, viewer);
            rowY += ROW_HEIGHT;
        }
        if (overflow) {
            text(gfx, I18n.get("neikit.hud.more", plan.steps.size() - rows), x + PAD, rowY + 1, width - 2 * PAD, MUTED);
            rowY += lineHeight;
        }
        if (!plan.blocked.isEmpty()) {
            text(gfx, I18n.get("neikit.hud.blocked", plan.blocked.size()), x + PAD, rowY + 1, width - 2 * PAD, WAITING);
        }
        return new PanelLayout.Box(x, y, width, height);
    }

    private static void drawStep(Gfx gfx, Plan.Step step, int x, int y, int width, boolean workbenchReady, Viewer viewer) {
        Plan.Product item = step.items.get(0);
        boolean gather = step.status == Plan.Status.GATHER;
        gfx.item(viewer.stack(item.id), x + PAD, y + (ROW_HEIGHT - ICON) / 2, "");
        long count = gather ? item.amount : step.crafts;
        String prefix = gather ? "" : "×";
        String suffix = gather && item.fluid ? " mB" : "";
        String quantity = prefix + count + suffix;
        if (Gfx.font().width(quantity) > width - 2 * PAD - 25) {
            quantity = prefix + viewer.shortNumber(count) + suffix;
        }
        int quantityX = x + width - PAD - Gfx.font().width(quantity);
        int textY = y + (ROW_HEIGHT - Gfx.font().lineHeight) / 2;
        int itemX = x + PAD + 20;
        String name = step.items.size() == 1 ? item.name : item.name + " +" + (step.items.size() - 1);
        text(gfx, name, itemX, textY, quantityX - itemX - PAD, color(step, workbenchReady));
        gfx.text(quantity, quantityX, textY, TEXT);
    }

    static int color(Plan.Step step, boolean workbenchReady) {
        if (workbenchReady && step.status == Plan.Status.READY) return WORKBENCH;
        return color(step.status);
    }

    static int color(Plan.Status status) {
        return switch (status) {
            case GATHER -> GATHER;
            case READY -> READY;
            case STAGED -> STAGED;
            case WAITING -> WAITING;
        };
    }

    private static void text(Gfx gfx, String value, int x, int y, int width, int color) {
        if (width > 0) gfx.text(Gfx.fit(value, width), x, y, color);
    }
}
