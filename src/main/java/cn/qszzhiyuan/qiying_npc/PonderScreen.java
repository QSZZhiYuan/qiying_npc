package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import cn.qszzhiyuan.qiying_npc.PonderTriggers.Rule;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

final class PonderScreen extends ToolScreen {
    private static final StringBuilder parts = new StringBuilder();
    private static PonderPlayback.Request pending;
    private static Screen opening;
    private static boolean knownList;

    static void clear() {
        parts.setLength(0);
        pending = null;
        opening = null;
        knownList = false;
    }
    static boolean hasPrompt() { return pending != null; }
    static void receive(String kind, String data) {
        switch (kind) {
            case "ponderPart" -> parts.append(data);
            case "ponderPanel" -> {
                var panel = NpcConfig.JSON.fromJson(parts.toString(), PonderTool.Panel.class);
                parts.setLength(0);
                Minecraft.getInstance().setScreen(new PonderScreen(panel));
            }
            case "ponderKnownPart" -> parts.append(data);
            case "ponderKnown" -> {
                var panel = NpcConfig.JSON.fromJson(parts.toString(), PonderTool.Panel.class);
                parts.setLength(0);
                knownList = true;
                // Check before loading PonderKnownScreen, whose superclass is optional.
                Minecraft.getInstance().setScreen(PonderTool.available() ? PonderKnownScreen.open(panel)
                    : new PonderKnownEmptyScreen(panel.rules().isEmpty()));
            }
            case "ponderPrompt" -> {
                pending = NpcConfig.JSON.fromJson(data, PonderPlayback.Request.class);
                opening = null;
            }
            case "ponderDrop" -> {
                if (pending != null && pending.token().toString().equals(data)) {
                    pending = null;
                    opening = null;
                }
            }
        }
    }
    static void drawPrompt(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (pending == null || opening != null || mc.screen != null || mc.player == null || mc.options.hideGui) return;
        var key = pending.scene();
        int cut = key.indexOf('|');
        var id = cut > 0 ? ResourceLocation.tryParse(key.substring(0, cut)) : null;
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return;
        var stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
        int cx = g.guiWidth() / 2;
        int bars = Math.max(mc.gui.leftHeight, mc.gui.rightHeight);
        int keyTop = g.guiHeight() - Math.max(62, bars + 13);
        int cy = keyTop - 14;
        // NeoForge resets these heights each frame. Reserve space above the
        // prompt for the selected item name and action bar while it is visible.
        int itemOffset = mc.gameMode.canHurtPlayer() ? 0 : 14;
        mc.gui.leftHeight = mc.gui.rightHeight = g.guiHeight() - (cy - 12) + 12 + itemOffset;
        g.fill(cx - 12, cy - 12, cx + 12, cy + 12, 0xff291a13);
        g.fill(cx - 11, cy - 11, cx + 11, cy + 11, 0xffd8ad63);
        g.fill(cx - 10, cy - 10, cx + 10, cy + 10, 0xfff0d59c);
        g.renderItem(stack, cx - 8, cy - 8);

        // Even widths keep the cap and its shadow on the icon's pixel axis.
        String keyLabel = NpcClient.PONDER_KEY.getTranslatedKeyMessage().getString();
        int labelWidth = mc.font.width(keyLabel);
        int half = Math.max(12, (labelWidth + 13) / 2);
        int left = cx - half, right = cx + half;
        g.fill(left, keyTop, right, keyTop + 20, 0xff291a13);
        g.fill(left + 1, keyTop + 1, right - 1, keyTop + 19, 0xff854821);
        g.fillGradient(left + 1, keyTop + 1, right - 1, keyTop + 16, 0xfff7df98, 0xffd49245);
        g.fill(left + 3, keyTop + 2, right - 3, keyTop + 3, 0xffffefbd);
        g.drawString(mc.font, keyLabel, cx - (labelWidth - 1) * .5f, keyTop + 5, RpgUi.INK, false);
    }

    private static Screen play(Minecraft mc, String scene) {
        if (PonderTool.available()) {
            try {
                var screen = PonderScenes.open(scene);
                if (screen != null) return screen;
            } catch (LinkageError | RuntimeException ex) {
                com.mojang.logging.LogUtils.getLogger().warn("Cannot load Ponder scene {}", scene, ex);
            }
        }
        mc.player.displayClientMessage(Component.translatable("qiying.ponder.unavailable", scene), true);
        return null;
    }
    static void tick(Minecraft mc) {
        if (opening == null || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (opening != null) {
            // ScreenOpener schedules its change on the client thread.
            if (mc.screen == opening) receipt(true);
            return;
        }
        if (mc.screen != opening) return;
        receipt(true);
    }
    static void openWithKey(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (pending != null && opening == null) {
            opening = play(mc, pending.scene());
            if (opening == null) receipt(false);
            return;
        }
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("ponderKnown", 0, NpcNetwork.EMPTY, 0, ""));
    }
    private static void receipt(boolean opened) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("ponderAck", 0, pending.token(), opened ? 1 : 0, ""));
        pending = null;
        opening = null;
    }

    private enum Page { RULES, EDIT, ITEMS, BAG, ENTITIES, SCENES }
    private record Choice(String id, String label) {
        String details() { return id.replace('|','\n'); }
    }
    private record Row(UUID id, String label, String details) {}
    private final PonderTool.Panel panel;
    private final Rule rule;
    private Page view;
    private String target, radius, scene;
    private List<Choice> choices = List.of();
    private List<Row> rows = List.of();

    PonderScreen(PonderTool.Panel panel) { this(panel, false); }
    PonderScreen(PonderTool.Panel panel, boolean known) {
        super(tr("qiying.ponder.qiying_ponder_tool"));
        this.panel = panel;
        knownList = known;
        rule = panel.selected();
        view = rule == null ? Page.RULES : Page.EDIT;
        if (rule == null) rows = panel.rules().stream()
            .map(r -> new Row(r.id(), label(r), (r.anchor() == null ? "" : r.dimension()+"  ")+r.target()+"\n"+r.scene().replace('|','\n'))).toList();
        if (rule != null) {
            target = rule.target();
            radius = String.valueOf(rule.radius());
            scene = rule.scene();
        }
    }
    private void act(UUID id, String data) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("ponder", 0, id, 0, data));
    }
    private void show(Page next) {
        search = "";
        page = 0;
        view = next;
        layout();
    }
    @Override public void onClose() {
        if (confirming() || view == Page.RULES) super.onClose();
        else if (view == Page.EDIT) act(NpcNetwork.EMPTY, "list");
        else show(Page.EDIT);
    }
    private static String name(String target, boolean item) {
        var key = ResourceLocation.tryParse(target);
        if (key == null || target.isBlank()) return tr("qiying.gear.not_selected");
        if (item && BuiltInRegistries.ITEM.containsKey(key))
            return BuiltInRegistries.ITEM.get(key).getDefaultInstance().getHoverName().getString();
        if (!item && BuiltInRegistries.BLOCK.containsKey(key))
            return BuiltInRegistries.BLOCK.get(key).getName().getString();
        return target;
    }
    private static String entityName(String id) {
        var key = ResourceLocation.tryParse(id);
        return key == null ? id : BuiltInRegistries.ENTITY_TYPE.getOptional(key)
            .map(type -> type.getDescription().getString()).orElse(id);
    }
    private static String label(Rule r) {
        String what = r.target().isBlank() ? tr("qiying.ponder.relink_needed") : r.entity() ? entityName(r.target()) : name(r.target(), r.item());
        String from;
        if (r.item()) from = tr("qiying.ponder.obtain")+"  " + what;
        else if (r.entity()) from = tr("qiying.ponder.see")+"  " + what + "  " + r.radius() + " "+tr("qiying.objective.blocks");
        else from = tr("qiying.ponder.approach")+"  " + what + "  " + r.anchor().block().toShortString()
            + (r.anchor().moving() ? tr("qiying.ponder.in_contraption") : "") + "  " + r.radius() + " "+tr("qiying.objective.blocks");
        String title = sceneTitle(r.scene());
        return from + "  →  " + (title.isBlank() ? tr("qiying.ponder.scene_unavailable") : title);
    }
    private static String sceneTitle(String binding) {
        if (!binding.isBlank() && PonderTool.available()) {
            try { return PonderScenes.title(binding); }
            catch (LinkageError | RuntimeException ignored) {}
        }
        return "";
    }

    private void items(boolean bag) {
        var values = new LinkedHashSet<Item>();
        if (bag) {
            var inventory = minecraft.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) values.add(inventory.getItem(i).getItem());
        } else BuiltInRegistries.ITEM.forEach(values::add);
        choices = values.stream().filter(item -> item != Items.AIR)
            .map(item -> BuiltInRegistries.ITEM.getKey(item).toString())
            .map(id -> new Choice(id, name(id, true) + "    " + id)).toList();
        show(bag ? Page.BAG : Page.ITEMS);
    }
    private void entities() {
        choices = BuiltInRegistries.ENTITY_TYPE.entrySet().stream()
            .filter(e -> PonderTool.selectableEntity(e.getValue()))
            .map(e -> new Choice(e.getKey().location().toString(), e.getValue().getDescription().getString()))
            .sorted(Comparator.comparing(Choice::id)).toList();
        show(Page.ENTITIES);
    }
    private void scenes() {
        try {
            choices = PonderScenes.list().stream()
                .sorted(Comparator.comparing(s -> !s.item().equals(target)))
                .map(s -> new Choice(s.key(), s.title() + "  ·  " + name(s.item(), true))).toList();
        } catch (LinkageError | RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Cannot load Ponder index", ex);
            choices = List.of();
        }
        show(Page.SCENES);
    }
    @Override void content() {
        int l = x+13, full = w-26, bottom = y+h-27;
        if (view == Page.RULES) {
            text(y+30, knownList ? tr("qiying.ponder.unlocked_scenes_select_one_and_press", NpcClient.PONDER_KEY.getTranslatedKeyMessage().getString()) : tr("qiying.ponder.right_click_a_block_to_set"));
            if (panel.rules().isEmpty()) {
                text(y+h/2-17, knownList ? tr("qiying.ponder.no_ponder_scenes_unlocked_yet") : tr("qiying.ponder.no_rules_yet_pick_an_item"));
            } else list(y+52, y+h-37, rows, Row::label, Row::details, r -> {
                if (knownList) {
                    var selected = rows.stream().filter(row -> row.id().equals(r.id())).findFirst().orElse(r);
                    var raw = panel.rules().stream().filter(value -> value.id().equals(selected.id())).findFirst().orElse(null);
                    if (raw != null) play(minecraft, raw.scene());
                } else act(r.id(), "select");
            });
            if (!knownList) {
                int third = (full-8)/3;
                button(l, bottom, third, "＋ "+tr("qiying.ponder.first_pickup"), () -> act(NpcNetwork.EMPTY, "item"));
                button(l+third+4, bottom, third, "＋ "+tr("qiying.ponder.first_sighting"), () -> act(NpcNetwork.EMPTY, "entity"));
                button(l+2*(third+4), bottom, third, tr("qiying.ui.close"), this::onClose);
            } else button(l+full-79, bottom, 79, tr("qiying.ui.close"), this::onClose);
        } else if (view == Page.EDIT) {
            editor(l, full, bottom);
        } else {
            text(y+30, view == Page.SCENES ? tr("qiying.ponder.pick_a_scene_search_by_title")
                : view == Page.BAG ? tr("qiying.ponder.from_inventory_items_are_kept")
                : view == Page.ENTITIES ? tr("qiying.ponder.pick_a_mob_to_spot_search")
                : tr("qiying.ponder.pick_a_trigger_item_search_by"));
            list(y+52, y+h-37, choices, Choice::label,
                value -> view == Page.SCENES || view == Page.ENTITIES ? value.details() : "", value -> {
                if (view == Page.SCENES) scene = value.id();
                else target = value.id();
                show(Page.EDIT);
            });
            if (view == Page.ITEMS || view == Page.BAG)
                button(l, bottom, full-94, view == Page.BAG ? tr("qiying.ponder.all_items") : tr("qiying.item.from_inventory"), () -> items(view != Page.BAG));
            button(l+full-89, bottom, 89, tr("qiying.ui.back"), this::onClose);
        }
    }
    private int distance() { return radius.isEmpty() ? 0 : Integer.parseInt(radius); }
    private void radiusRow(int left, int top) {
        String label = tr("qiying.ponder.radius");
        text(top, label);
        int start = left + font.width(label) + 10;
        var box = RpgUi.input(start, top, 45, 19, label);
        box.setMaxLength(3);
        box.setFilter(v -> v.matches("[0-9]{0,3}"));
        box.setValue(radius);
        box.setResponder(v -> radius = v);
        addRenderableWidget(box);
        button(start+49, top, 25, "−", () -> box.setValue(String.valueOf(Math.max(1, distance()-1))));
        button(start+78, top, 25, "＋", () -> box.setValue(String.valueOf(Math.min(PonderTriggers.MAX_RADIUS, distance()+1))));
        addRenderableOnly((g,mx,my,t) -> g.drawString(font, tr("qiying.ponder.radius_range", PonderTriggers.MAX_RADIUS),
            start+111, top+5, RpgUi.TEXT, false));
    }
    private void editor(int l, int full, int bottom) {
        boolean item = rule.item(), entity = rule.entity();
        int third = (full-8)/3, step = Math.min(32, (h-69)/7);
        int top = y+31;
        text(top, item ? tr("qiying.ponder.1_trigger_first_pickup") : entity ? tr("qiying.ponder.1_trigger_first_sighting") : tr("qiying.ponder.1_trigger_first_approach"));
        if (item) {
            text(top+step, target.isEmpty() ? tr("qiying.ponder.choose_any_item_matched_by_item") : name(target, true) + "    " + target);
            button(l, top+2*step, (full-4)/2, tr("qiying.ponder.all_items"), () -> items(false));
            button(l+(full-4)/2+4, top+2*step, (full-4)/2, tr("qiying.item.from_inventory"), () -> items(true));
        } else if (entity) {
            var pick = button(l, top+step, third, target.isEmpty() ? tr("qiying.goal.pick_mob") : tr("qiying.ponder.change_mob"), this::entities);
            String selected = target.isEmpty() ? tr("qiying.ponder.no_mob_selected") : entityName(target) + "    " + target;
            int space = full - third - 10;
            String display = font.width(selected) <= space ? selected
                : font.plainSubstrByWidth(selected, space - font.width("…")) + "…";
            if (!target.isEmpty()) pick.setTooltip(Tooltip.create(Component.literal(selected)));
            addRenderableOnly((g,mx,my,t) -> g.drawString(font, display, l+third+9, top+step+5,
                target.isEmpty() ? RpgUi.MUTED : RpgUi.TEXT, false));
        } else {
            text(top+step, (target.isEmpty() ? tr("qiying.ponder.right_click_the_original_block_again") : name(target, false)) + "  "
                + rule.anchor().block().toShortString() + (rule.anchor().moving() ? tr("qiying.ponder.in_contraption")+" " : "  ") + rule.dimension());
        }
        if (!item) radiusRow(l, top+2*step);
        text(top+3*step, tr("qiying.ponder.2_content_create_ponder"));
        String title = sceneTitle(scene);
        boolean playable = !title.isBlank();
        var pick = button(l, top+4*step, full-third-4, playable ? title : scene.isEmpty() ? tr("qiying.ponder.select_ponder_scene") : tr("qiying.ponder.scene_unavailable_select_again"), this::scenes);
        if (!scene.isBlank()) pick.setTooltip(Tooltip.create(Component.literal(title + "\n" + scene.replace('|', '\n'))));
        button(l+full-third, top+4*step, third, tr("qiying.ponder.preview"), () -> play(minecraft, scene)).active = playable;
        text(top+5*step, tr("qiying.ponder.once_per_player_previews_do_not"));
        if (step >= 23) text(top+6*step, item ? tr("qiying.ponder.already_have_it_remove_it_and")
            : entity ? tr("qiying.ponder.if_already_nearby_leave_and_spot") : tr("qiying.ponder.if_already_in_range_leave_and"));
        button(l, bottom, third, tr("qiying.ui.back"), this::onClose);
        if (panel.existing()) button(l+third+4, bottom, third, tr("qiying.ponder.delete_rule"),
            () -> ask(tr("qiying.ponder.delete_this_rule_and_its_viewing"), () -> act(rule.id(), "delete")));
        var save = button(l+full-third, bottom, third, tr("qiying.ponder.save_rule"), () ->
            act(rule.id(), NpcConfig.JSON.toJson(new PonderTool.Settings(target, distance(), scene))));
        save.active = playable && !target.isBlank();
        if (!item) {
            boolean ready = save.active;
            addRenderableOnly((g,mx,my,t) -> save.active = ready && distance() >= 1 && distance() <= PonderTriggers.MAX_RADIUS);
        }
    }
}
