package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import cn.qszzhiyuan.qiying_npc.PonderTriggers.Rule;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.createmod.catnip.gui.ScreenOpener;
import net.createmod.catnip.gui.UIRenderHelper;
import net.createmod.catnip.gui.element.BoxElement;
import net.createmod.ponder.enums.PonderGuiTextures;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.ui.PonderButton;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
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
    private static final int MARGIN = 8;
    private static final int LOGO_SIZE = 38;
    private static final int ICON_SIZE = 28;
    private static final int ICON_X = MARGIN + (LOGO_SIZE - ICON_SIZE) / 2;
    private static final int TEXT_X = MARGIN + LOGO_SIZE + 4;
    private static final int HEADER_Y = 36;
    private static final int ROW_TOP = 66;
    private static final int ROW_HEIGHT = 36;
    private static final int FOOTER_HEIGHT = 55;
    private static final int TEXT = UIRenderHelper.COLOR_TEXT.getFirst().getRGB();
    private static final int MUTED = UIRenderHelper.COLOR_TEXT_DARKER.getFirst().getRGB();
    private static final int ACCENT = UIRenderHelper.COLOR_TEXT_ACCENT.getFirst().getRGB();

    private record Row(ItemStack icon, String title, String first, String second, boolean truncated) {}
    private final Map<Integer, Row> rows = new HashMap<>();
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
        for (int i = 0; i < panel.rules().size(); i++) {
            var scenes = PonderScenes.compile(panel.rules().get(i).scene());
            if (!scenes.isEmpty()) return new PonderKnownScreen(scenes, panel.rules(), i);
        }
        return new PonderKnownEmptyScreen(panel.rules().isEmpty());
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
        rows.clear();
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

    private Row layoutRow(int index) {
        var rule = entries.get(index);
        String title = title(rule);
        int space = sidebar - TEXT_X - MARGIN;
        var lines = font.getSplitter().splitLines(title, space, Style.EMPTY);
        String first = lines.isEmpty() ? "" : lines.getFirst().getString();
        String second = lines.size() > 1 ? lines.get(1).getString() : "";
        if (lines.size() > 2)
            second = font.plainSubstrByWidth(second, space - font.width("…")).stripTrailing() + "…";
        return new Row(icon(rule), title, first, second, lines.size() > 2);
    }

    // Default BoxElement borders extend four pixels past the supplied bounds.
    private static void iconBox(GuiGraphics g, int left, int top, boolean active, boolean hover) {
        new BoxElement().withBackground(active ? BACKGROUND_IMPORTANT : BACKGROUND_TRANSPARENT)
            .gradientBorder(hover ? PonderButton.COLOR_HOVER : active ? COLOR_HIGHLIGHT : PonderButton.COLOR_IDLE)
            .at(left + 4, top + 4, 0).withBounds(ICON_SIZE - 8, ICON_SIZE - 8).render(g);
    }

    static void drawLogo(GuiGraphics g, int left, int top) {
        new BoxElement().withBackground(BACKGROUND_FLAT).gradientBorder(COLOR_IDLE)
            .at(left + 4, top + 4, 0).withBounds(LOGO_SIZE - 8, LOGO_SIZE - 8).render(g);
        PonderGuiTextures.LOGO.render(g, left + 3, top + 3);
    }

    private static void drawLabel(GuiGraphics g, Font font, String text, int x, int y, int space, int color) {
        float size = Math.min(1f, space / (float)Math.max(1, font.width(text)));
        g.pose().pushPose();
        g.pose().translate(x, y - Math.round(font.lineHeight * size / 2), 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    static void drawReturn(GuiGraphics g, Font font, int left, int top, int width, boolean hover) {
        UIRenderHelper.streak(g, 0, left + ICON_SIZE, top + ICON_SIZE / 2, ICON_SIZE - 2, width - ICON_SIZE);
        iconBox(g, left, top, false, hover);
        PonderGuiTextures.ICON_PONDER_CLOSE.render(g, left + 6, top + 6);
        drawLabel(g, font, tr("qiying.ponder.back_to_game"), left + ICON_SIZE + 9, top + ICON_SIZE / 2,
            width - ICON_SIZE - 9, hover ? ACCENT : TEXT);
    }

    private void drawEntry(GuiGraphics g, int index, int top, boolean hover) {
        var row = rows.computeIfAbsent(index, this::layoutRow);
        boolean active = index == selected;
        int centerY = top + ICON_SIZE / 2;
        int length = sidebar - ICON_X - ICON_SIZE;
        UIRenderHelper.streak(g, 0, ICON_X + ICON_SIZE, centerY, ICON_SIZE - 2, length);
        if (active || hover) {
            UIRenderHelper.streak(g, 0, ICON_X + ICON_SIZE, centerY, ICON_SIZE - 2, length,
                active ? PonderButton.COLOR_IDLE.getFirst() : PonderButton.COLOR_IDLE.getSecond());
        }
        if (active) PonderGuiTextures.ICON_PONDER_RIGHT.render(g, 0, centerY - 8);
        iconBox(g, ICON_X, top, active, hover);
        if (row.icon().isEmpty()) PonderGuiTextures.ICON_DISABLE.render(g, ICON_X + 6, centerY - 8);
        else g.renderItem(row.icon(), ICON_X + 6, centerY - 8);
        int color = hover ? 0xffffffff : active ? ACCENT : TEXT;
        int y = centerY - font.lineHeight / 2 - (row.second().isEmpty() ? 0 : 6);
        g.drawString(font, row.first(), TEXT_X, y, color, false);
        if (!row.second().isEmpty()) g.drawString(font, row.second(), TEXT_X, y + 12, color, false);
    }

    private void drawFullTitle(GuiGraphics g, int index) {
        var row = rows.get(index);
        if (row == null || !row.truncated()) return;
        int inset = MARGIN + 6;
        int top = ROW_TOP + (index - scroll) * ROW_HEIGHT;
        var lines = font.split(Component.literal(row.title()), sidebar - 2 * inset);
        int lineHeight = font.lineHeight + 2;
        int textHeight = lines.size() * lineHeight - 2;
        int y = top + ICON_SIZE + 10;
        if (y + textHeight + 6 > height - FOOTER_HEIGHT && top >= textHeight + 16)
            y = top - textHeight - 10;
        // Keep the label inside the index, clear of the scene and its floating controls.
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        new BoxElement().withBackground(BACKGROUND_FLAT).gradientBorder(PonderButton.COLOR_HOVER)
            .at(inset - 2, y - 2, 0).withBounds(sidebar - 2 * inset + 4, textHeight + 4).render(g);
        for (var line : lines) {
            g.drawString(font, line, inset, y, TEXT, false);
            y += lineHeight;
        }
        g.pose().popPose();
    }

    private int entryAt(double x, double y) {
        if (x < MARGIN || x >= sidebar - MARGIN || y < ROW_TOP) return -1;
        int offset = (int)(y - ROW_TOP);
        int row = offset / ROW_HEIGHT;
        if (row >= visibleRows() || offset % ROW_HEIGHT >= ICON_SIZE || scroll + row >= entries.size()) return -1;
        return scroll + row;
    }

    private boolean overReturn(double x, double y) {
        return x >= ICON_X && x < sidebar - MARGIN
            && y >= height - FOOTER_HEIGHT && y < height - FOOTER_HEIGHT + ICON_SIZE;
    }

    private void drawIndex(GuiGraphics g, int mx, int my) {
        g.fill(0, 0, sidebar, height, 0x99080812);
        g.fillGradient(sidebar - 1, 0, sidebar, height, COLOR_IDLE.getFirst().getRGB(), COLOR_IDLE.getSecond().getRGB());
        UIRenderHelper.streak(g, 0, MARGIN + LOGO_SIZE, HEADER_Y, LOGO_SIZE - 2, sidebar - MARGIN - LOGO_SIZE);
        drawLogo(g, MARGIN, HEADER_Y - LOGO_SIZE / 2);
        int visible = visibleRows();
        String count = entries.size() > visible ? (scroll + 1) + "–" + (scroll + visible) + " / " + entries.size()
            : tr("qiying.ponder.unlocked_count", entries.size());
        drawLabel(g, font, tr("key.qiying_npc.ponder"), TEXT_X, HEADER_Y - 7, sidebar - TEXT_X - MARGIN, TEXT);
        drawLabel(g, font, count, TEXT_X, HEADER_Y + 7, sidebar - TEXT_X - MARGIN, MUTED);
        int hovered = entryAt(mx, my);
        for (int i = 0; i < visible && i + scroll < entries.size(); i++)
            drawEntry(g, i + scroll, ROW_TOP + i * ROW_HEIGHT, hovered == i + scroll);
        if (maxScroll() > 0) {
            int track = visible * ROW_HEIGHT - (ROW_HEIGHT - ICON_SIZE);
            int thumb = Math.max(8, track * visible / entries.size());
            int y = ROW_TOP + (track - thumb) * scroll / maxScroll();
            g.fill(sidebar - 4, ROW_TOP, sidebar - 2, ROW_TOP + track, 0x50000000);
            g.fillGradient(sidebar - 4, y, sidebar - 2, y + thumb, ACCENT, MUTED);
        }
        drawReturn(g, font, ICON_X, height - FOOTER_HEIGHT, sidebar - MARGIN - ICON_X, overReturn(mx, my));
        if (hovered >= 0) drawFullTitle(g, hovered);
    }

    // Screen normally blurs during the player's clipped render pass. Blur the
    // world once before clipping so it continues behind the translucent index.
    @Override protected void renderBlurredBackground(float partialTick) {}

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        if (!isCurrentlyRenderingPreviousScreen()) super.renderBlurredBackground(partialTick);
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
            if (overReturn(mx, my)) onClose();
            else select(entryAt(mx, my));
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
            scroll = Math.clamp(scroll - (int)Math.signum(dy), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled((mx - sidebar) / scale, my / scale, dx, dy);
    }

    @Override public void onClose() {
        ScreenOpener.clearStack();
        Minecraft.getInstance().setScreen(null);
    }
}
