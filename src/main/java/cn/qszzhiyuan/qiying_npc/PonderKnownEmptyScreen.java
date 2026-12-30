package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import cn.qszzhiyuan.qiying_npc.PonderTriggers.Rule;
import java.util.List;

/** Fallback view used when the player has no playable scene installed. */
final class PonderKnownEmptyScreen extends ToolScreen {
    private final List<Rule> entries;

    PonderKnownEmptyScreen(List<Rule> entries) {
        super(tr("key.qiying_npc.ponder"));
        this.entries = List.copyOf(entries);
    }

    @Override void content() {
        int left = x + 14;
        int top = y + 42;
        addRenderableOnly((g, mx, my, delta) ->
            RpgUi.section(g, left, top, w - 28, tr("qiying.ponder.unlocked_ponder_scenes")));
        if (entries.isEmpty()) {
            addRenderableOnly((g, mx, my, delta) ->
                RpgUi.center(g, tr("qiying.ponder.no_scenes_unlocked_yet"), width / 2, y + h / 2, RpgUi.MUTED));
        } else {
            text(y + 72, tr("qiying.ponder.cannot_play_unlocked_scenes_check_that"));
        }
        button(x + 14, y + h - 47, w - 28, tr("qiying.ponder.back_to_game"), this::onClose);
    }
}
