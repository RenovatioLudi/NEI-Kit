package gtnhqol.neikit.preparation.client;

import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Gfx;
import gtnhqol.neikit.preparation.PrepMenu;
import gtnhqol.neikit.preparation.PrepPackets;
import gtnhqol.neikit.preparation.logic.Layout;
import gtnhqol.neikit.preparation.logic.Moves;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
//#if <=1.21.1
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
//#else
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import com.mojang.blaze3d.platform.InputConstants;
//#endif

/**
 * The Preparation Area. The stored items are drawn and clicked here rather than as menu slots, so that they can be
 * grouped by recipe and a stack can be shown in two parts.
 */
public final class PrepScreen extends AbstractContainerScreen<PrepMenu> {
    private static final int WIDTH = 241;
    private static final int HEIGHT = 231;
    private static final int STORE_X = 7;
    private static final int STORE_Y = 22;
    private static final int LABEL = 0xFF404040;
    private static final int ENOUGH = 0xC85C9E64;
    private static final int SHORT = 0xD4C3A24D;
    private static final int SKY_BLUE = 0x87CEEB;

    private final PrepClient client = PrepClient.INSTANCE;
    private List<List<Layout.Cell>> pages = List.of();
    /** The stored item behind each cell when the pages were built. */
    private final ItemStack[] shown = new ItemStack[PrepClient.SIZE];
    private long revision = -1;
    private long layoutRevision = -1;
    private int page;
    /** Mouse buttons held since a press on a stored item, to keep cells still under the pointer. */
    private boolean pressed;
    private int dragged = -1;
    private int lastClicked = -1;
    private long lastClickTime;
    private int mouseX;
    private int mouseY;

    PrepScreen(PrepMenu menu, Inventory inventory) {
        //#if >=26.1.2
        super(menu, inventory, Component.translatable("neikit.preparation.title"), WIDTH, HEIGHT);
        //#else
        super(menu, inventory, Component.translatable("neikit.preparation.title"));
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
        //#endif
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> turn(-1))
                .bounds(leftPos + 109, topPos + 5, 14, 13).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> turn(1))
                .bounds(leftPos + 160, topPos + 5, 14, 13).build());
        addRenderableWidget(new TransferButton(leftPos + 179, topPos + 61));
    }

    private void turn(int direction) {
        page = Math.max(0, Math.min(pages.size() - 1, page + direction));
    }

    private void repack() {
        if (!pages.isEmpty() && (pressed || revision == client.revision() && layoutRevision == client.layoutRevision())) {
            return;
        }
        revision = client.revision();
        layoutRevision = client.layoutRevision();
        pages = client.pages();
        for (int i = 0; i < shown.length; i++) shown[i] = client.stack(i).copy();
        page = Math.min(page, pages.size() - 1);
    }

    private Layout.Cell cell(int index) {
        return index < 0 || pages.isEmpty() ? Layout.Cell.EMPTY : pages.get(page).get(index);
    }

    /** What a cell holds right now; empty once its items are gone. */
    private ItemStack content(Layout.Cell cell) {
        if (cell.source() < 0) return ItemStack.EMPTY;
        ItemStack stored = client.stack(cell.source());
        if (stored.isEmpty() || !PrepTransfer.same(stored, shown[cell.source()])) return ItemStack.EMPTY;
        return stored.copyWithCount(Math.min(cell.count(), stored.getCount()));
    }

    /** The stored cell under the pointer, or -1. */
    private int hovered(double x, double y) {
        int column = (int) Math.floor((x - leftPos - STORE_X) / 18);
        int row = (int) Math.floor((y - topPos - STORE_Y) / 18);
        if (column < 0 || column >= Layout.COLUMNS || row < 0 || row >= Layout.PAGE / Layout.COLUMNS) return -1;
        int index = row * Layout.COLUMNS + column;
        // Slots past the chests' capacity are not there.
        return cell(index).source() < 0 && page * Layout.PAGE + index >= client.capacity() ? -1 : index;
    }

    /** For NEI's recipe and usage keys, through the JEI API. */
    public Optional<ItemStack> ingredientAt(double x, double y) {
        ItemStack stack = content(cell(hovered(x, y)));
        return stack.isEmpty() ? Optional.empty() : Optional.of(stack);
    }

    public Rect2i ingredientArea(double x, double y) {
        int index = Math.max(0, hovered(x, y));
        return new Rect2i(leftPos + STORE_X + 1 + index % Layout.COLUMNS * 18,
                topPos + STORE_Y + 1 + index / Layout.COLUMNS * 18, 16, 16);
    }

    // Drawing.

    private void panel(Gfx gfx) {
        int x = leftPos;
        int y = topPos;
        gfx.fill(x + 2, y, x + WIDTH - 2, y + HEIGHT, 0xFF000000);
        gfx.fill(x, y + 2, x + WIDTH, y + HEIGHT - 2, 0xFF000000);
        gfx.fill(x + 1, y + 1, x + WIDTH - 1, y + HEIGHT - 1, 0xFFC6C6C6);
        gfx.fill(x + 1, y + 1, x + WIDTH - 3, y + 3, 0xFFFFFFFF);
        gfx.fill(x + 1, y + 1, x + 3, y + HEIGHT - 3, 0xFFFFFFFF);
        gfx.fill(x + 3, y + HEIGHT - 3, x + WIDTH - 1, y + HEIGHT - 1, 0xFF555555);
        gfx.fill(x + WIDTH - 3, y + 3, x + WIDTH - 1, y + HEIGHT - 1, 0xFF555555);
        for (var slot : menu.slots) slotBack(gfx, x + slot.x - 1, y + slot.y - 1);
    }

    private static void slotBack(Gfx gfx, int x, int y) {
        gfx.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);
        gfx.fill(x, y, x + 17, y + 1, 0xFF373737);
        gfx.fill(x, y, x + 1, y + 17, 0xFF373737);
        gfx.fill(x + 1, y + 17, x + 18, y + 18, 0xFFFFFFFF);
        gfx.fill(x + 17, y + 1, x + 18, y + 18, 0xFFFFFFFF);
    }

    private void storage(Gfx gfx) {
        repack();
        int hovered = hovered(mouseX, mouseY);
        for (int i = 0; i < Layout.PAGE; i++) {
            Layout.Cell cell = cell(i);
            if (cell.source() < 0 && page * Layout.PAGE + i >= client.capacity()) continue;
            int x = leftPos + STORE_X + i % Layout.COLUMNS * 18;
            int y = topPos + STORE_Y + i / Layout.COLUMNS * 18;
            slotBack(gfx, x, y);
            ItemStack stack = content(cell);
            PrepClient.Status status = stack.isEmpty() ? null : client.status(cell);
            if (status != null) gfx.fill(x + 1, y + 1, x + 17, y + 17, status.missing() > 0 ? SHORT : ENOUGH);
            if (i == hovered) gfx.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF);
            if (stack.isEmpty()) continue;
            gfx.stack(stack, x + 1, y + 1);
            if (status == null) continue;
            gfx.push();
            gfx.raise();
            Layout.Cell before = i > 0 ? cell(i - 1) : null;
            // A bar marks where a recipe's group starts, also at the top of a page it runs on to.
            if (before == null || !cell.recipe().equals(before.recipe())) gfx.fill(x, y + 1, x + 1, y + 17, 0xFFDFD6E8);
            gfx.translate(x + 9, y);
            gfx.scale(0.5F);
            gfx.item(status.result(), 0, 0, "");
            gfx.pop();
        }
    }

    /** Where the original's text widgets put their glyphs, measured on GTNH at GUI scales 2 and 3. */
    private void texts(Gfx gfx) {
        label(gfx, title, 8, 7);
        label(gfx, Component.translatable("container.inventory"), 8, 137);
        label(gfx, Component.translatable("neikit.preparation.chests"), 180, 9);
        label(gfx, Component.translatable("neikit.preparation.workbench"), 179, 96);
        centered(gfx, (page + 1) + "/" + Math.max(1, pages.size()), 124, 161, 8);
        gfx.label(client.used() + "/" + client.capacity(), 179, 46, LABEL);
    }

    private void label(Gfx gfx, Component text, int x, int y) {
        gfx.label(text.getString(), x, y, LABEL);
    }

    private void centered(Gfx gfx, String text, int from, int to, int y) {
        gfx.label(text, (from + to - Gfx.font().width(text)) / 2, y, LABEL);
    }

    /** The second tooltip box of a grouped stack: rows of texts and small icons. */
    private List<List<Object>> about(Layout.Cell cell, PrepClient.Status status) {
        boolean fluid = cell.fluidUse() > 0;
        Component ready = Component.translatable("neikit.preparation.ready").withStyle(ChatFormatting.GREEN);
        Component notReady = Component.translatable("neikit.preparation.not_ready").withStyle(ChatFormatting.YELLOW);
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of(status.missing() == 0 ? ready
                : Component.translatable("neikit.preparation." + (fluid ? "missing_fluid" : "missing"), notReady,
                        Component.literal(status.missing() + (fluid ? "mB" : "")).withStyle(ChatFormatting.YELLOW))));
        rows.add(List.of(status.base()
                ? Component.translatable("neikit.preparation.base_material")
                        .withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD)
                : Component.translatable("neikit.preparation.materials", status.materialsReady() ? ready : notReady)));
        rows.add(List.of(status.machine(), sky(status.machineName()),
                Component.translatable("neikit.preparation.recipe_material")));
        rows.add(List.of(Component.translatable("neikit.preparation.used_for"), Component.literal(" "),
                status.result(), sky(ChatFormatting.stripFormatting(status.result().getHoverName().getString()))));
        if (fluid) {
            rows.add(List.of(Component.translatable("neikit.preparation.fluid_use",
                    Component.literal(cell.fluidUse() + "mB").withStyle(ChatFormatting.AQUA))));
        }
        return rows;
    }

    private static Component sky(String text) {
        return Component.literal(text == null ? "" : text).withStyle(style -> style.withColor(SKY_BLUE));
    }

    private static int width(List<Object> row) {
        int width = 0;
        for (Object part : row) {
            if (part instanceof Component text) width += Gfx.font().width(text);
            else if (!((ItemStack) part).isEmpty()) width += 14;
        }
        return width;
    }

    private static final int ROW = 12;

    /** Draws the box with its top left corner at x, y. */
    private void box(Gfx gfx, List<List<Object>> rows, int x, int y) {
        int inner = rows.stream().mapToInt(PrepScreen::width).max().orElse(0);
        int height = rows.size() * ROW;
        gfx.push();
        gfx.raise();
        gfx.fill(x - 3, y - 4, x + inner + 3, y + height + 4, 0xF0100010);
        gfx.fill(x - 4, y - 3, x + inner + 4, y + height + 3, 0xF0100010);
        gfx.fill(x - 3, y - 3, x + inner + 3, y - 2, 0x505000FF);
        gfx.fill(x - 3, y + height + 2, x + inner + 3, y + height + 3, 0x5028007F);
        gfx.fill(x - 3, y - 2, x - 2, y + height + 2, 0x505000FF);
        gfx.fill(x + inner + 2, y - 2, x + inner + 3, y + height + 2, 0x505000FF);
        for (int i = 0; i < rows.size(); i++) {
            int left = x;
            int top = y + i * ROW;
            for (Object part : rows.get(i)) {
                if (part instanceof Component text) {
                    gfx.text(text, left, top + 2);
                    left += Gfx.font().width(text);
                } else if (!((ItemStack) part).isEmpty()) {
                    gfx.push();
                    gfx.translate(left, top);
                    gfx.scale(0.75F);
                    gfx.item((ItemStack) part, 0, 0, "");
                    gfx.pop();
                    left += 14;
                }
            }
        }
        gfx.pop();
    }

    /**
     * Draws the second box for the hovered stack and returns the height at which the item's own tooltip goes, or -1
     * when no stored item is hovered.
     */
    private int hoverBox(Gfx gfx) {
        Layout.Cell cell = cell(hovered(mouseX, mouseY));
        if (!menu.getCarried().isEmpty() || content(cell).isEmpty()) return -1;
        PrepClient.Status status = client.status(cell);
        if (status == null) return mouseY;
        List<List<Object>> rows = about(cell, status);
        int boxHeight = rows.size() * ROW;
        int tooltipY = Math.max(mouseY, 7 + boxHeight + 9 + 12);
        int x = Math.min(mouseX + 12, width - 7 - rows.stream().mapToInt(PrepScreen::width).max().orElse(0));
        box(gfx, rows, x, tooltipY - 12 - 9 - boxHeight);
        return tooltipY;
    }

    /** Over the chest slot: what the chest there says, then what the slot is for. Null elsewhere. */
    private List<Component> chestLines(int x, int y) {
        Slot slot = menu.slots.get(PrepMenu.CHEST);
        if (!menu.getCarried().isEmpty() || x < leftPos + slot.x - 1 || x >= leftPos + slot.x + 17
                || y < topPos + slot.y - 1 || y >= topPos + slot.y + 17) {
            return null;
        }
        List<Component> lines = new ArrayList<>();
        if (slot.hasItem()) lines.addAll(getTooltipFromItem(minecraft, slot.getItem()));
        lines.add(Component.translatable("neikit.preparation.chests.tooltip").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    //#if <=1.21.1
    @Override
    public void render(GuiGraphics graphics, int x, int y, float partialTick) {
        mouseX = x;
        mouseY = y;
        dim(graphics);
        super.render(graphics, x, y, partialTick);
        int tooltipY = hoverBox(new Gfx(graphics));
        List<Component> chest = chestLines(x, y);
        if (chest != null) graphics.renderComponentTooltip(font, chest, x, y);
        else if (tooltipY < 0) renderTooltip(graphics, x, y);
        else graphics.renderTooltip(font, content(cell(hovered(x, y))), x, tooltipY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int x, int y) {
        Gfx gfx = new Gfx(graphics);
        panel(gfx);
        storage(gfx);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int x, int y) {
        texts(new Gfx(graphics));
    }
    //#elif <=26.3
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float partialTick) {
        super.extractBackground(graphics, x, y, partialTick);
        background(graphics, x, y);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int x, int y) {
        texts(new Gfx(graphics));
    }

    @Override
    protected void extractTooltip(GuiGraphicsExtractor graphics, int x, int y) {
        if (!ownTooltip(graphics, x, y)) super.extractTooltip(graphics, x, y);
    }
    //#else
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        background(graphics, graphics.mouseX(), graphics.mouseY());
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics) {
        texts(new Gfx(graphics));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        // Menu slots queue their own tooltips and the first one queued stays, so the chest slot's goes first.
        List<Component> chest = chestLines(graphics.mouseX(), graphics.mouseY());
        if (chest != null) graphics.setComponentTooltipForNextFrame(font, chest, graphics.mouseX(), graphics.mouseY());
        super.extractRenderState(graphics);
        if (chest == null) ownTooltip(graphics, graphics.mouseX(), graphics.mouseY());
    }
    //#endif

    //#if >=26.1.2
    private void background(GuiGraphicsExtractor graphics, int x, int y) {
        mouseX = x;
        mouseY = y;
        Gfx gfx = new Gfx(graphics);
        panel(gfx);
        storage(gfx);
    }

    private boolean ownTooltip(GuiGraphicsExtractor graphics, int x, int y) {
        List<Component> chest = chestLines(x, y);
        if (chest != null) {
            graphics.setComponentTooltipForNextFrame(font, chest, x, y);
            return true;
        }
        int tooltipY = hoverBox(new Gfx(graphics));
        if (tooltipY >= 0) graphics.setTooltipForNextFrame(font, content(cell(hovered(x, y))), x, tooltipY);
        return tooltipY >= 0;
    }
    //#endif

    // Input.

    private void take(Layout.Cell cell, int amount, int mode, int button) {
        ItemStack stack = content(cell);
        if (stack.isEmpty()) return;
        client.take(menu.containerId, List.of(cell), Math.min(amount, Math.min(stack.getCount(),
                Math.min(64, stack.getMaxStackSize()))), mode, button);
    }

    private boolean press(double x, double y, int button, boolean shift) {
        int index = hovered(x, y);
        if (index < 0 || button < 0 || button > 1) return false;
        pressed = true;
        dragged = index;
        Layout.Cell cell = cell(index);
        ItemStack held = menu.getCarried();
        long now = System.currentTimeMillis();
        boolean again = button == 0 && index == lastClicked && now - lastClickTime < 250;
        lastClicked = index;
        lastClickTime = now;
        if (shift) take(cell, 64, Moves.SHIFT, 0);
        else if (again && !held.isEmpty()) collect(held);
        else take(cell, 64, Moves.CLICK, button);
        return true;
    }

    /** Double-click: tops up the held stack from every shown stack of the same item. */
    private void collect(ItemStack held) {
        int room = Math.min(64, held.getMaxStackSize()) - held.getCount();
        // One request for each stored stack, however many groups show a part of it.
        Map<Integer, List<Layout.Cell>> parts = new LinkedHashMap<>();
        for (int i = 0; i < Layout.PAGE && room > 0; i++) {
            Layout.Cell cell = cell(i);
            ItemStack stack = content(cell);
            if (!stack.isEmpty() && PrepTransfer.same(stack, held)) {
                parts.computeIfAbsent(cell.source(), source -> new ArrayList<>()).add(cell);
            }
        }
        for (List<Layout.Cell> cells : parts.values()) {
            if (room <= 0) break;
            int shownCount = cells.stream().mapToInt(cell -> content(cell).getCount()).sum();
            int amount = Math.min(room, Math.min(shownCount, client.stack(cells.get(0).source()).getCount()));
            if (client.take(menu.containerId, cells, amount, Moves.COLLECT, 0)) room -= amount;
        }
    }

    // A double-click on the inventory gathers from the stored items too, after the slots themselves.
    @Override
    //#if >=26.4
    protected void slotClicked(net.minecraft.client.gui.components.inventory.SlotWidget slot, int index, int button,
            net.minecraft.world.inventory.ContainerInput input) {
        super.slotClicked(slot, index, button, input);
        if (input == net.minecraft.world.inventory.ContainerInput.PICKUP_ALL && button == 0 && !menu.getCarried().isEmpty()) {
            collect(menu.getCarried());
        }
    }
    //#elif >=26.1.2
    protected void slotClicked(Slot slot, int index, int button, net.minecraft.world.inventory.ContainerInput input) {
        super.slotClicked(slot, index, button, input);
        if (input == net.minecraft.world.inventory.ContainerInput.PICKUP_ALL && button == 0 && !menu.getCarried().isEmpty()) {
            collect(menu.getCarried());
        }
    }
    //#else
    protected void slotClicked(Slot slot, int index, int button, net.minecraft.world.inventory.ClickType input) {
        super.slotClicked(slot, index, button, input);
        if (input == net.minecraft.world.inventory.ClickType.PICKUP_ALL && button == 0 && !menu.getCarried().isEmpty()) {
            collect(menu.getCarried());
        }
    }
    //#endif

    private boolean drag(double x, double y, boolean shift) {
        if (!pressed) return false;
        int index = hovered(x, y);
        if (shift && index >= 0 && index != dragged) take(cell(index), 64, Moves.SHIFT, 0);
        dragged = index;
        return true;
    }

    //#if >1.21.1
    /** The move rules count 0 for left and 1 for right, as 1.7.10 did; 26.3 changed the numbers the game passes. */
    private static int side(int button) {
        if (button == InputConstants.MOUSE_BUTTON_LEFT) return 0;
        return button == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : -1;
    }
    //#endif

    private boolean release() {
        boolean was = pressed;
        pressed = false;
        return was;
    }

    private boolean wheel(double x, double y, double amount) {
        int index = hovered(x, y);
        if (index < 0) return false;
        // Scrolling up takes one item out, or down with NEI's wheel directions swapped. Nothing can be scrolled in.
        boolean out = amount != 0 && (amount > 0) != PrepNei.wheelSwapped();
        if (out && PrepNei.wheel() && menu.getCarried().isEmpty()) take(cell(index), 1, Moves.SHIFT, 0);
        return true;
    }

    //#if <=1.21.1
    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return press(x, y, button, hasShiftDown()) || super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return drag(x, y, hasShiftDown()) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return release() || super.mouseReleased(x, y, button);
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        Layout.Cell cell = cell(hovered(mouseX, mouseY));
        if (cell.source() >= 0) {
            for (int i = 0; i < 9; i++) {
                if (minecraft.options.keyHotbarSlots[i].matches(key, scancode)) {
                    take(cell, 64, Moves.HOTBAR, i);
                    return true;
                }
            }
            if (minecraft.options.keyDrop.matches(key, scancode)) {
                take(cell, 64, Moves.DROP, hasControlDown() ? 1 : 0);
                return true;
            }
        }
        return super.keyPressed(key, scancode, modifiers);
    }
    //#else
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return press(event.x(), event.y(), side(event.button()), event.hasShiftDown())
                || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return drag(event.x(), event.y(), event.hasShiftDown()) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return release() || super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        Layout.Cell cell = cell(hovered(mouseX, mouseY));
        if (cell.source() >= 0) {
            for (int i = 0; i < 9; i++) {
                if (minecraft.options.keyHotbarSlots[i].matches(event)) {
                    take(cell, 64, Moves.HOTBAR, i);
                    return true;
                }
            }
            if (minecraft.options.keyDrop.matches(event)) {
                take(cell, 64, Moves.DROP, event.hasControlDown() ? 1 : 0);
                return true;
            }
        }
        return super.keyPressed(event);
    }
    //#endif

    //#if <=1.20.1
    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        return wheel(x, y, amount) || super.mouseScrolled(x, y, amount);
    }
    //#else
    @Override
    public boolean mouseScrolled(double x, double y, double across, double amount) {
        return wheel(x, y, amount) || super.mouseScrolled(x, y, across, amount);
    }
    //#endif

    // Before 1.21 a screen dims the world itself.
    //#if <=1.20.1
    private void dim(GuiGraphics graphics) {
        renderBackground(graphics);
    }
    //#elif <=1.21.1
    private void dim(GuiGraphics graphics) {
    }
    //#endif

    private boolean shiftDown() {
        //#if <=1.21.1
        return hasShiftDown();
        //#else
        return minecraft.hasShiftDown();
        //#endif
    }

    private boolean controlDown() {
        //#if <=1.21.1
        return hasControlDown();
        //#else
        return minecraft.hasControlDown();
        //#endif
    }

    /** "Take", with Shift "Fill", with Ctrl and Shift "Empty". */
    private final class TransferButton extends AbstractButton {
        private String mode = "";

        TransferButton(int x, int y) {
            super(x, y, 54, 16, Component.empty());
            describe();
        }

        private void describe() {
            String now = !shiftDown() ? "transfer" : controlDown() ? "empty" : "fill";
            if (now.equals(mode)) return;
            mode = now;
            int color = switch (now) {
                case "fill" -> 0xFFD45C;
                case "empty" -> 0xFF6666;
                default -> 0xFFFFFF;
            };
            setMessage(Component.translatable("neikit.preparation." + now).withStyle(style -> style.withColor(color)));
            setTooltip(Tooltip.create(Component.translatable("neikit.preparation." + now + ".tooltip")));
        }

        private void press() {
            describe();
            if (mode.equals("transfer")) {
                if (menu.getCarried().isEmpty()) Client.takeTracked(PrepScreen.this);
            } else {
                PrepClient.send(PrepPackets.TRANSFER, menu.containerId, mode.equals("empty") ? 1 : 0);
            }
        }

        //#if <=1.21.1
        @Override
        public void onPress() {
            press();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int x, int y, float partialTick) {
            describe();
            super.renderWidget(graphics, x, y, partialTick);
        }

        /** Vanilla centres the text one pixel right of where the original's button puts it. */
        @Override
        public void renderString(GuiGraphics graphics, Font font, int color) {
            graphics.drawString(font, getMessage(), getX() + (width - font.width(getMessage())) / 2,
                    getY() + (height - 8) / 2, color);
        }
        //#else
        @Override
        public void onPress(InputWithModifiers input) {
            press();
        }
        //#endif

        //#if <=1.21.1
        //#elif <=26.3
        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int x, int y, float partialTick) {
            face(graphics);
        }
        //#else
        @Override
        protected void extractContents(GuiGraphicsExtractor graphics) {
            face(graphics);
        }
        //#endif

        //#if >=26.1.2
        private void face(GuiGraphicsExtractor graphics) {
            describe();
            extractDefaultSprite(graphics);
            new Gfx(graphics).text(getMessage(), getX() + (width - Gfx.font().width(getMessage())) / 2,
                    getY() + (height - 8) / 2);
        }
        //#endif

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
