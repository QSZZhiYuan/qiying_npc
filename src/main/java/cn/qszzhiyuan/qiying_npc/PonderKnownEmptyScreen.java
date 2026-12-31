package cn.qszzhiyuan.qiying_npc;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Players can also open the book on clients without Create or Ponder. */
final class PonderKnownEmptyScreen extends Screen {
    private final Component message;
    private final boolean nativeUi = PonderTool.available();

    PonderKnownEmptyScreen(boolean empty) {
        super(Component.translatable("key.qiying_npc.ponder"));
        message = Component.translatable(empty ? "qiying.ponder.no_scenes_unlocked_yet"
            : "qiying.ponder.cannot_play_unlocked_scenes_check_that");
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        var label = Component.translatable("qiying.ponder.back_to_game");
        int w = font.width(label) + 37;
        addRenderableWidget(new Button((width - w) / 2, height / 2 + 34, w, 28, label, b -> onClose(), supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
                if (nativeUi) PonderKnownScreen.drawReturn(g, font, getX(), getY(), getWidth(), isHoveredOrFocused());
                else super.renderWidget(g, mx, my, partialTick);
            }
        });
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        super.renderBackground(g, mx, my, partialTick);
        g.fill(0, 0, width, height, 0x75080812);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        int cx = width / 2, cy = height / 2;
        if (nativeUi) PonderKnownScreen.drawLogo(g, cx - 19, cy - 66);
        g.drawCenteredString(font, title, cx, cy - 17, 0xffddeeff);
        int y = cy;
        for (var line : font.split(message, Math.min(320, width - 32))) {
            g.drawCenteredString(font, line, cx, y, 0xffeeeeee);
            y += font.lineHeight + 2;
        }
    }
}
