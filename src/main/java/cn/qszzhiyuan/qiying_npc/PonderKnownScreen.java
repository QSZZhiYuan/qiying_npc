package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import cn.qszzhiyuan.qiying_npc.PonderTriggers.Rule;
import java.util.List;
import net.createmod.catnip.gui.ScreenOpener;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.createmod.ponder.foundation.PonderScene;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Player-facing Ponder book. Keep the native scene and controls inside the
 * space to the right of the index, including their mouse coordinates.
 */
final class PonderKnownScreen extends PonderUI {
    private static final int LEFT_WIDTH = 170;
    private static final int MIN_PLAYER_WIDTH = 300;
    private static final int ROW_TOP = 58;
    private static final int ROW_HEIGHT = 43;
    private static final int FOOTER_HEIGHT = 42;
    private final List<Rule> entries;
    private final int selected;
    private int scroll;
    private int sidebar;
    private float scale;

    private PonderKnownScreen(List<PonderScene> scenes, List<Rule> entries, int selected) {
        super(scenes);
        this.entries = List.copyOf(entries);
        this.selected = selected;
    }

    static Screen open(PonderTool.Panel panel) {
        if (!PonderTool.available() || panel.rules().isEmpty()) return new PonderKnownEmptyScreen(panel.rules());
        for (int i = 0; i < panel.rules().size(); i++) {
            var scenes = PonderScenes.compile(panel.rules().get(i).scene());
            if (!scenes.isEmpty()) return new PonderKnownScreen(scenes, panel.rules(), i);
        }
        return new PonderKnownEmptyScreen(panel.rules());
    }

    private static String title(Rule rule) {
        String value = PonderScenes.title(rule.scene());
        if (!value.isBlank()) return value;
        int split = rule.scene().indexOf('|');
        if (split > 0) {
            var id = ResourceLocation.tryParse(rule.scene().substring(0, split));
            if (id != null && BuiltInRegistries.ITEM.containsKey(id))
                return BuiltInRegistries.ITEM.get(id).getDescription().getString();
        }
        return tr("qiying.ponder.untitled_scene");
    }

    private static ItemStack icon(Rule rule) {
        int split = rule.scene().indexOf('|');
        if (split <= 0) return ItemStack.EMPTY;
        var id = ResourceLocation.tryParse(rule.scene().substring(0, split));
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return ItemStack.EMPTY;
        var stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
        return stack.is(Items.AIR) ? ItemStack.EMPTY : stack;
    }

    private int visibleRows() {
        return Math.max(1, (height - ROW_TOP - FOOTER_HEIGHT) / ROW_HEIGHT);
    }

    @Override protected void init() {
        sidebar = Math.clamp(width / 4, 118, LEFT_WIDTH);
        // Ponder's transport controls have fixed spacing even in narrow windows.
        scale = Math.min(1f, (width - sidebar) / (float) MIN_PLAYER_WIDTH);
        inPlayer(super::init);
        scroll = Math.clamp(scroll, Math.max(0, selected - visibleRows() + 1), selected);
        scroll = Math.min(scroll, maxScroll());
    }

    private void inPlayer(Runnable action) {
        int screenWidth = width, screenHeight = height;
        width = Math.round((screenWidth - sidebar) / scale);
        height = Math.round(screenHeight / scale);
        try {
            action.run();
        } finally {
            width = screenWidth;
            height = screenHeight;
        }
    }

    @Override public void updateIdentifiedItem(PonderScene scene) {
        // Ponder's inspection ray reads the window mouse directly, outside
        // render(). Match its distance from the scene centre in local units.
        var window = minecraft.getWindow();
        double x = minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
        double y = minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
        int w = Math.round((width - sidebar) / scale), h = Math.round(height / scale);
        int cx = w / 2 + (int)Math.round(x - (x - sidebar) / scale);
        int cy = h / 2 + (int)Math.round(y - y / scale);
        var transform = scene.getTransform();
        transform.updateScreenParams(2 * cx, 2 * cy, 0);
        try {
            super.updateIdentifiedItem(scene);
        } finally {
            transform.updateScreenParams(w, h, 0);
        }
    }

    private int maxScroll() {
        return Math.max(0, entries.size() - visibleRows());
    }

    private void select(int index) {
        if (index < 0 || index >= entries.size() || index == selected) return;
        var scenes = PonderScenes.compile(entries.get(index).scene());
        if (scenes.isEmpty()) return;
        var next = new PonderKnownScreen(scenes, entries, index);
        next.scroll = scroll;
        Minecraft.getInstance().setScreen(next);
    }

    private void drawButton(GuiGraphics g, int left, int top, int width, int height,
                            String label, boolean selected, boolean hovered) {
        int border = hovered || selected ? 0xff43221a : 0xff704421;
        int upper = hovered ? 0xffa34d31 : selected ? 0xff376453 : 0xfff5d99b;
        int lower = hovered ? 0xff702b23 : selected ? 0xff193e37 : 0xffd5a766;
        g.fill(left + 2, top + 2, left + width - 1, top + height + 1, 0x6632180e);
        g.fill(left + 2, top, left + width - 2, top + height, border);
        g.fill(left, top + 2, left + width, top + height - 2, border);
        g.fillGradient(left + 1, top + 1, left + width - 1, top + height - 1, upper, lower);
        g.fill(left + 2, top + 1, left + width - 2, top + 2, selected || hovered ? RpgUi.BRASS : 0xffffebb8);
        g.fill(left + 2, top + height - 3, left + width - 2, top + height - 1, 0x4d401713);
        if (selected || hovered) {
            g.fill(left + 5, top + 8, left + 7, top + height - 8, RpgUi.BRASS);
            g.fill(left + width - 7, top + 8, left + width - 5, top + height - 8, RpgUi.BRASS);
        }
        RpgUi.center(g, label, left + width / 2, top + (height - 8) / 2,
            selected || hovered ? RpgUi.IVORY : RpgUi.TEXT);
    }

    private void drawEntry(GuiGraphics g, Rule rule, int top, int width, boolean active, boolean hovered) {
        int height = ROW_HEIGHT - 4;
        drawButton(g, 16, top, width - 32, height, "", active, hovered);
        var stack = icon(rule);
        if (!stack.isEmpty()) g.renderItem(stack, 26, top + (height - 16) / 2);
        int left = 47, space = width - 26 - left;
        int color = active || hovered ? RpgUi.IVORY : RpgUi.TEXT;
        String label = title(rule);
        String first = font.plainSubstrByWidth(label, space);
        String rest = label.substring(first.length()).stripLeading();
        g.drawString(font, first, left, top + (rest.isEmpty() ? 15 : 9), color, false);
        if (!rest.isEmpty()) {
            if (font.width(rest) > space) rest = font.plainSubstrByWidth(rest, space - font.width("…")) + "…";
            g.drawString(font, rest, left, top + 21, color, false);
        }
    }

    private void drawIndex(GuiGraphics g, int mx, int my) {
        int width = sidebar;
        RpgUi.panel(g, 8, 8, width - 16, height - 16);
        int rows = visibleRows();
        drawButton(g, 16, 15, width - 32, 20, tr("key.qiying_npc.ponder"), true, false);
        String count = entries.size() > rows ? (scroll + 1) + "–" + (scroll + rows) + " / " + entries.size()
            : tr("qiying.ponder.unlocked_count", entries.size());
        RpgUi.center(g, count, width / 2, 40, RpgUi.MUTED);
        g.fill(20, 52, width - 20, 53, RpgUi.EDGE);
        for (int i = 0; i < rows; i++) {
            int index = scroll + i;
            if (index >= entries.size()) break;
            int top = ROW_TOP + i * ROW_HEIGHT;
            boolean hovered = mx >= 16 && mx < width - 16 && my >= top && my < top + ROW_HEIGHT - 4;
            drawEntry(g, entries.get(index), top, width, index == selected, hovered);
        }
        int bottom = height - FOOTER_HEIGHT;
        g.fill(20, bottom - 1, width - 20, bottom, RpgUi.EDGE);
        boolean closeHover = mx >= 16 && mx < width - 16 && my >= bottom + 6 && my < bottom + 28;
        drawButton(g, 16, bottom + 6, width - 32, 22, tr("qiying.ponder.back_to_game"), false, closeHover);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        g.enableScissor(sidebar, 0, width, height);
        g.pose().pushPose();
        try {
            g.pose().translate(sidebar, 0, 0);
            g.pose().scale(scale, scale, 1);
            int px = (int)Math.floor((mx - sidebar) / scale), py = (int)(my / scale);
            inPlayer(() -> super.render(g, px, py, partialTick));
        } finally {
            g.pose().popPose();
            g.disableScissor();
        }
        drawIndex(g, mx, my);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (mx < sidebar) {
            int bottom = height - FOOTER_HEIGHT;
            if (mx >= 16 && mx < sidebar - 16 && my >= bottom + 6 && my < bottom + 28) {
                onClose();
                return true;
            }
            if (mx >= 16 && mx < sidebar - 16 && my >= ROW_TOP && my < ROW_TOP + visibleRows() * ROW_HEIGHT
                && (my - ROW_TOP) % ROW_HEIGHT < ROW_HEIGHT - 4) {
                int index = scroll + (int) ((my - ROW_TOP) / ROW_HEIGHT);
                if (index < entries.size()) select(index);
                return true;
            }
            return true;
        }
        return super.mouseClicked((mx - sidebar) / scale, my / scale, button);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        return super.mouseReleased((mx - sidebar) / scale, my / scale, button);
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return super.mouseDragged((mx - sidebar) / scale, my / scale, button, dx / scale, dy / scale);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (mx < sidebar) {
            scroll = Math.clamp(scroll + (dy < 0 ? 1 : -1), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled((mx - sidebar) / scale, my / scale, dx, dy);
    }

    @Override public void onClose() {
        ScreenOpener.clearStack();
        Minecraft.getInstance().setScreen(null);
    }
}
