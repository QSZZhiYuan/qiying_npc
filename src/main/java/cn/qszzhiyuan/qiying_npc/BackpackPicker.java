package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Read-only view of the editor user's own live inventory. Never sends a slot click. */
final class BackpackPicker {
    enum Mode { STACK, ITEM, BLOCK }
    private final Mode mode;
    private final Consumer<String> set;
    private final IntConsumer amount;
    private final Runnable done;
    private String error="";

    BackpackPicker(Mode mode, Consumer<String> set, IntConsumer amount, Runnable done) {
        this.mode=mode;this.set=set;this.amount=amount;this.done=done;
    }
    private static ItemStack stack(int index) {
        var player=Minecraft.getInstance().player;
        return player==null?ItemStack.EMPTY:player.getInventory().getItem(index);
    }
    private boolean available(ItemStack stack) {
        return !stack.isEmpty() && (mode!=Mode.BLOCK || stack.getItem() instanceof BlockItem);
    }
    private void select(int index) {
        var stack=stack(index);
        var level=Minecraft.getInstance().level;
        if(!available(stack) || level==null) return;
        String value=switch(mode) {
            case ITEM -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            case BLOCK -> BuiltInRegistries.BLOCK.getKey(((BlockItem)stack.getItem()).getBlock()).toString();
            case STACK -> RewardItems.describe(level.registryAccess(),stack);
        };
        if(value.isEmpty()) {error=tr("qiying.inventory.components_cannot_be_copied_or_exceed");return;}
        if(amount!=null && stack.getCount()>64) {error=tr("qiying.inventory.split_stacks_larger_than_64_first");return;}
        set.accept(value);
        if(amount!=null) amount.accept(stack.getCount());
        done.run();
    }

    private final class Slot extends Button {
        private final int index;
        Slot(int x,int y,int size,int index) {
            super(x,y,size-2,size-2,stack(index).getHoverName(),b->select(index),DEFAULT_NARRATION);
            this.index=index;
            active=available(stack(index));
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta) {
            var item=stack(index);
            active=available(item);
            int x=getX(), y=getY(), s=getWidth(), px=x+(s-16)/2, py=y+(s-16)/2;
            boolean hot=isHoveredOrFocused() && active;
            g.fill(x,y,x+s,y+s,hot?0xffffe6ab:RpgUi.PANEL_DARK);
            g.renderOutline(x,y,s,s,hot?RpgUi.MINT:RpgUi.EDGE);
            if(item.isEmpty()) return;
            var mc=Minecraft.getInstance();
            g.renderItem(item,px,py);
            g.renderItemDecorations(mc.font,item,px,py);
            if(!active) g.fill(x,y,x+s,y+s,0x9972573d);
            if(isHovered()) mc.screen.setTooltipForNextRenderPass(Screen.getTooltipFromItem(mc,item).stream()
                .map(Component::getVisualOrderText).toList());
        }
    }
    void layout(int x,int top,int w,int bottom,Consumer<Button> add,Runnable cancel) {
        int s=Math.clamp(Math.min((w-18)/9,(bottom-top-52)/5),20,30);
        int l=x+(w-s*9)/2, t=top+(bottom-top-5*s-8)/2;
        for(int i=0;i<27;i++) add.accept(new Slot(l+i%9*s,t+i/9*s,s,i+9));
        for(int i=0;i<9;i++) add.accept(new Slot(l+i*s,t+3*s+4,s,i));
        for(int i=0;i<4;i++) add.accept(new Slot(l+i*s,t+4*s+8,s,39-i));
        add.accept(new Slot(l+4*s,t+4*s+8,s,40));
        add.accept(RpgUi.button(l+6*s,t+4*s+8,3*s-2,s-2,tr("qiying.dialog.cancel"),cancel));
    }
    void draw(GuiGraphics g,int x,int top,int w,int bottom) {
        RpgUi.panel(g,x,top,w,bottom-top);
        String hint=switch(mode) {
            case STACK -> amount==null?tr("qiying.inventory.copy_the_item_and_components_keep"):tr("qiying.inventory.copy_the_item_components_and_count");
            case ITEM -> tr("qiying.inventory.pick_item_type_only_keep_the");
            case BLOCK -> tr("qiying.inventory.choose_a_block_item_to_use");
        };
        RpgUi.center(g,hint,x+w/2,top+6,RpgUi.MINT);
        RpgUi.center(g,error.isEmpty()?tr("qiying.inventory.last_row"):error,x+w/2,bottom-14,RpgUi.GOLD);
    }
}
