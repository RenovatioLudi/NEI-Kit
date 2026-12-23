package gtnhqol.neikit.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Places machine marker panels near their machines without covering each other or the HUD. Coordinates are scaled
 * GUI pixels.
 */
public final class PanelLayout {
    private static final float GAP = 3;

    public record Box(float left, float top, float width, float height) {}

    private final float screenWidth;
    private final float screenHeight;
    private final Box hud;
    /** How far a panel may slide from its first spot: one recipe row. */
    private final float slack;
    private final List<Box> placed = new ArrayList<>();

    public PanelLayout(float screenWidth, float screenHeight, Box hud, float slack) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.hud = hud;
        this.slack = slack;
    }

    /**
     * Places a panel for the machine at {@code anchorX, anchorY}, above it if there is room, else below. Returns null
     * when the HUD leaves nowhere to put it.
     */
    public Box place(float anchorX, float anchorY, float width, float height) {
        float maxX = screenWidth - width - 1;
        float left = Math.max(1, Math.min(anchorX - width * 0.5F, maxX));
        float limit = screenHeight - height - 1;
        float above = anchorY - height - GAP;
        float below = anchorY + GAP;
        float y = findSpace(left, width, height, above, -1, limit);
        if (y < 0) y = findSpace(left, width, height, below, 1, limit);
        if (y >= 0) return add(new Box(left, y, width, height));
        float top = Math.max(1, Math.min(above >= 1 ? above : below, limit));
        if (outsideHud(left, width, height, top, -1) == top) return add(new Box(left, top, width, height));
        // Keep the crafting tracker readable when the available vertical space is too short.
        if (hud == null) return null;
        float beforeHud = hud.left() - width - GAP;
        float afterHud = hud.left() + hud.width() + GAP;
        if (beforeHud >= 1 && (afterHud > maxX || anchorX < hud.left() + hud.width() / 2)) {
            return add(new Box(beforeHud, top, width, height));
        }
        return afterHud <= maxX ? add(new Box(afterHud, top, width, height)) : null;
    }

    private Box add(Box box) {
        placed.add(box);
        return box;
    }

    private float findSpace(float x, float width, float height, float start, int direction, float limit) {
        start = outsideHud(x, width, height, start, direction);
        float y = start;
        while (y >= 1 && y <= limit && Math.abs(y - start) <= slack) {
            float next = y;
            for (Box box : placed) {
                float before = box.top() - height - GAP;
                float after = box.top() + box.height() + GAP;
                if (x < box.left() + box.width() + GAP && x + width + GAP > box.left() && y > before && y < after) {
                    next = direction < 0 ? Math.min(next, before) : Math.max(next, after);
                }
            }
            if (next == y) return y;
            y = outsideHud(x, width, height, next, direction);
        }
        return -1;
    }

    private float outsideHud(float x, float width, float height, float y, int direction) {
        if (hud != null && x < hud.left() + hud.width() + GAP && x + width + GAP > hud.left()) {
            float above = hud.top() - height - GAP;
            float below = hud.top() + hud.height() + GAP;
            if (y > above && y < below) return direction < 0 ? above : below;
        }
        return y;
    }
}
