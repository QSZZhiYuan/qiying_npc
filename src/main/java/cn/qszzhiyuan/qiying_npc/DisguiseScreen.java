package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

final class DisguiseScreen extends ToolScreen {
    private record Choice(BlockState state, String name, String id, ItemStack icon) {}
    private final DisguiseTool.Panel panel;
    private final BlockState target;
    private final List<Choice> choices = new ArrayList<>(), filtered = new ArrayList<>();
    private final List<Button> slots = new ArrayList<>();
    private Button prev, next, apply, modelMode, textureMode, mute, hitbox, save;
    private BlockState selected;
    private boolean texture, muted, collision;
    private int pages;

    DisguiseScreen(DisguiseTool.Panel panel) {
        super(tr("qiying.disguise.qiying_block_disguise"));
        this.panel = panel;
        muted = panel.muted();
        collision = panel.collision();
        target = Block.stateById(panel.original());
        var mc = Minecraft.getInstance();
        var hand = mc.player.getOffhandItem();
        if (hand.is(QiyingNpc.DISGUISE.get())) hand = mc.player.getMainHandItem();
        if (hand.getItem() instanceof BlockItem item && BlockDisguises.modelSource(item.getBlock().defaultBlockState()))
            selected = item.getBlock().defaultBlockState();
        else if (panel.sample() > 0) {
            selected = Block.stateById(panel.sample());
            texture = panel.sampleTexture();
        } else if (panel.current() > 0) {
            selected = Block.stateById(panel.current());
            texture = panel.texture();
        }
        for (var block : BuiltInRegistries.BLOCK) {
            var state = block.defaultBlockState();
            if (!BlockDisguises.modelSource(state) || !block.isEnabled(mc.level.enabledFeatures())) continue;
            choices.add(new Choice(state,block.getName().getString(),BuiltInRegistries.BLOCK.getKey(block).toString(),new ItemStack(block)));
        }
    }

    private boolean canTexture() {
        return target.getRenderShape() == RenderShape.MODEL && (selected == null || selected.getRenderShape() == RenderShape.MODEL);
    }

    private void act(String action) {
        int state = selected == null ? -1 : Block.getId(selected);
        int flags = (muted ? 1 : 0) | (collision ? 2 : 0);
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("disguise",flags,panel.id(),state,action));
        onClose();
    }

    private void refresh() {
        page = Math.clamp(page,0,pages-1);
        prev.active = page > 0;
        next.active = page+1 < pages;
        apply.active = selected != null;
        mute.setMessage(Component.literal((muted ? "◆ " : "")+tr("qiying.disguise.mute")+"  "+(muted ? tr("qiying.disguise.on") : tr("qiying.disguise.off"))));
        hitbox.setMessage(Component.literal((collision ? "◆ " : "")+tr("qiying.disguise.replace_collision")+"  "+(collision ? tr("qiying.disguise.on") : tr("qiying.disguise.off"))));
        hitbox.active = selected != null || panel.current() > 0;
        save.active = muted != panel.muted() || (panel.current() > 0 && collision != panel.collision());
        textureMode.active = canTexture();
        if (!textureMode.active) texture = false;
        textureMode.setTooltip(Tooltip.create(Component.literal(textureMode.active ? tr("qiying.disguise.keep_the_original_shape_and_replace") : tr("qiying.disguise.both_blocks_must_have_static_models"))));
        modelMode.setMessage(Component.literal((texture ? "" : "◆ ")+tr("qiying.disguise.model_texture")));
        textureMode.setMessage(Component.literal((texture ? "◆ " : "")+tr("qiying.disguise.texture_only")));
        for (int i=0;i<slots.size();i++) {
            var b = slots.get(i);
            int idx = page*per+i;
            b.visible = idx < filtered.size();
            if (!b.visible) continue;
            var row = filtered.get(idx);
            boolean active = selected != null && selected.is(row.state.getBlock());
            String label = font.plainSubstrByWidth(row.name,b.getWidth()-46);
            b.setMessage(Component.literal((active ? "◆ " : "")+label));
            b.setTooltip(Tooltip.create(Component.literal(row.name+"\n"+row.id)));
        }
        apply.setTooltip(selected == null ? null : Tooltip.create(Component.literal(
            tr("qiying.disguise.apply_help")+BlockStateParser.serialize(selected))));
    }

    @Override void content() {
        int left = x+13, wide = w-26, third = (wide-8)/3;
        int bottom = y+h-76, top = y+76;
        var pos = BlockPos.of(panel.pos());
        var current = panel.current() < 0 ? tr("qiying.disguise.original") : panel.current() == 0 ? tr("qiying.disguise.invisible") :
            Block.stateById(panel.current()).getBlock().getName().getString()+(panel.texture() ? tr("qiying.disguise.texture") : "");
        text(y+30,tr("qiying.disguise.base_block")+"  "+target.getBlock().getName().getString()+"    ›    "+tr("qiying.disguise.appearance")+"  "+current);
        addRenderableOnly((g,mx,my,t) -> {
            String coords = pos.toShortString();
            g.drawString(font,coords,x+w-14-font.width(coords),y+10,RpgUi.MUTED,false);
        });
        var searchBox = addRenderableWidget(RpgUi.input(left,y+51,wide-100,18,tr("qiying.disguise.find_block")));
        String hint = tr("qiying.disguise.search_by_name_or_block_id");
        searchBox.setMaxLength(128);
        prev = button(x+w-109,y+50,22,"‹",()->{page--;refresh();});
        next = button(x+w-35,y+50,22,"›",()->{page++;refresh();});
        int cols = w >= 420 ? 3 : 2, cell = (wide+4)/cols;
        per = Math.max(1,(bottom-top-19)/22)*cols;
        slots.clear();
        for (int i=0;i<per;i++) {
            int slot = i, l = left+i%cols*cell, t = top+i/cols*22;
            var b = button(l,t,cell-4,"",()->{selected = filtered.get(page*per+slot).state;refresh();});
            slots.add(b);
            addRenderableOnly((g,mx,my,delta) -> {
                if (b.visible) g.renderItem(filtered.get(page*per+slot).icon,l+5,t+1);
            });
        }
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.center(g,(page+1)+"/"+pages,x+w-61,y+55,RpgUi.TEXT);
            if (filtered.isEmpty()) RpgUi.center(g,tr("qiying.disguise.no_matching_blocks"),width/2,top+5,RpgUi.MUTED);
            String label = selected == null ? tr("qiying.disguise.pick_a_disguise_or_click_invisible") :
                tr("qiying.dialogue.selected")+"  "+selected.getBlock().getName().getString()+"    "+BuiltInRegistries.BLOCK.getKey(selected.getBlock());
            g.drawString(font,font.plainSubstrByWidth(label,wide),left,bottom-15,RpgUi.MINT,false);
        });
        modelMode = button(left,bottom,third,tr("qiying.disguise.model_texture"),()->{texture=false;refresh();});
        textureMode = button(left+third+4,bottom,third,tr("qiying.disguise.texture_only"),()->{texture=true;refresh();});
        apply = button(left+2*(third+4),bottom,wide-2*(third+4),tr("qiying.disguise.apply_look"),()->act(texture ? "texture" : "model"));
        mute = button(left,bottom+23,third,"",()->{muted=!muted;refresh();});
        mute.setTooltip(Tooltip.create(Component.literal(tr("qiying.disguise.silence_this_block_can_be_saved"))));
        hitbox = button(left+third+4,bottom+23,third,"",()->{collision=!collision;refresh();});
        hitbox.setTooltip(Tooltip.create(Component.literal(tr("qiying.disguise.use_the_disguise_s_collision_shape"))));
        save = button(left+2*(third+4),bottom+23,wide-2*(third+4),tr("qiying.disguise.save_settings"),()->act("settings"));
        save.setTooltip(Tooltip.create(Component.literal(tr("qiying.disguise.save_mute_and_collision_only_use"))));
        int quarter = (wide-12)/4;
        var sample = button(left,y+h-27,quarter,tr("qiying.disguise.sample"),()->act("sample"));
        sample.active = BlockDisguises.modelSource(target);
        sample.setTooltip(Tooltip.create(Component.literal(tr("qiying.disguise.copy_the_original_appearance_and_facing"))));
        button(left+quarter+4,y+h-27,quarter,tr("qiying.disguise.invisible"),()->act("hide")).active = panel.current() != 0;
        var restore = button(left+2*(quarter+4),y+h-27,quarter,tr("qiying.home.reset_skin"),()->act("restore"));
        restore.active = panel.current() >= 0 || panel.muted();
        restore.setTooltip(Tooltip.create(Component.literal(tr("qiying.disguise.restore_original_appearance_sound_and_collision"))));
        button(left+3*(quarter+4),y+h-27,wide-3*(quarter+4),tr("qiying.ui.close"),this::onClose);
        searchBox.setResponder(value -> {
            if (!value.equals(search)) page = 0;
            search = value;
            searchBox.setSuggestion(value.isEmpty() ? " "+hint : null);
            var term = value.strip().toLowerCase(Locale.ROOT);
            filtered.clear();
            for (var choice : choices)
                if (choice.name.toLowerCase(Locale.ROOT).contains(term) || choice.id.contains(term)) filtered.add(choice);
            pages = Math.max(1,(filtered.size()+per-1)/per);
            refresh();
        });
        setInitialFocus(searchBox);
        searchBox.setValue(search);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (pages < 2) return false;
        page += dy < 0 ? 1 : -1;
        refresh();
        return true;
    }
}
