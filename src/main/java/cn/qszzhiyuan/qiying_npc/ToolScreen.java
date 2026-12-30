package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import java.util.*;
import java.util.function.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

abstract class ToolScreen extends Screen {
    int x,y,w,h,page,per;
    String search="",status="";
    private int pages;
    private Runnable confirm;
    private String question;
    ToolScreen(String name) {super(Component.literal(name));}
    void layout() {clearWidgets();setFocused(null);init();}
    Button button(int l,int t,int width,String label,Runnable action) {
        return addRenderableWidget(RpgUi.button(l,t,width,19,label,action));
    }
    void text(int top,String text) {
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.fit(g,text,x+14,top+5,w-30,RpgUi.TEXT);
            if(font.width(text)>w-30 && mx>=x+14 && mx<x+w-16 && my>=top && my<top+17)
                setTooltipForNextRenderPass(Component.literal(text));
        });
    }
    boolean confirming() {return confirm!=null;}
    void ask(String message,Runnable action) {question=message;confirm=action;layout();}
    @Override public void onClose() {
        if(confirm!=null) {confirm=null;layout();}else super.onClose();
    }
    @Override public boolean isPauseScreen() {return false;}
    @Override protected void init() {
        w=Math.min(500,width-16);h=Math.min(315,height-14);x=(width-w)/2;y=(height-h)/2;pages=0;
        if(confirm!=null) {
            text(y+h/2-26,question);
            button(x+14,y+h/2+4,w/2-16,tr("qiying.dialog.cancel"),this::onClose);
            button(x+w/2+2,y+h/2+4,w/2-16,tr("qiying.dialog.confirm_delete"),()->{var action=confirm;confirm=null;action.run();});
        } else content();
    }
    abstract void content();
    void send(String kind,int index,int revision,String data) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(kind,index,NpcNetwork.EMPTY,revision,data));
    }
    <T> void list(int top,int bottom,List<T> values,Function<T,String> label,Consumer<T> select) {
        list(top,bottom,values,label,v->"",select);
    }
    <T> void list(int top,int bottom,List<T> values,Function<T,String> label,Function<T,String> details,Consumer<T> select) {
        var box=RpgUi.input(x+12,top,w-128,18,tr("qiying.ui.search"));box.setValue(search);box.setHint(Component.literal(tr("qiying.ui.search_by_name_or_id")));
        box.setMaxLength(256);
        addRenderableWidget(box);
        per=Math.max(1,(bottom-top-23)/22);
        var buttons=new ArrayList<Button>();
        var found=new ArrayList<T>();
        var prev=button(x+w-112,top,24,"‹",()->{page--;layout();});
        var next=button(x+w-36,top,24,"›",()->{page++;layout();});
        for(int i=0;i<per;i++) {
            int k=i;
            buttons.add(button(x+12,top+23+i*22,w-24,"",()->select.accept(found.get(page*per+k))));
        }
        box.setResponder(value->{
            if(!search.equals(value)) page=0;
            search=value;found.clear();
            String term=value.strip().toLowerCase(Locale.ROOT);
            for(var v:values) if(term.isEmpty() || label.apply(v).toLowerCase(Locale.ROOT).contains(term)
                || details.apply(v).toLowerCase(Locale.ROOT).contains(term)) found.add(v);
            pages=Math.max(1,(found.size()+per-1)/per);page=Math.clamp(page,0,pages-1);
            prev.active=page>0;next.active=page+1<pages;
            for(int i=0;i<per;i++) {
                var b=buttons.get(i);int k=page*per+i;b.visible=k<found.size();
                if(b.visible) {
                    var entry=found.get(k);
                    var message=Component.literal(label.apply(entry));
                    String extra=details.apply(entry);
                    b.setMessage(message);
                    b.setTooltip(!extra.isBlank()?Tooltip.create(message.copy().append("\n"+extra)):
                        font.width(message)>w-42?Tooltip.create(message):null);
                }
            }
        });
        box.setValue(search);
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.center(g,(page+1)+"/"+pages,x+w-62,top+5,RpgUi.TEXT);
            if(found.isEmpty()) RpgUi.center(g,tr("qiying.picker.no_matches"),width/2,top+33,RpgUi.MUTED);
        });
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(pages<2) return false;
        page=Math.clamp(page+(dy<0?1:-1),0,pages-1);layout();return true;
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t) {
        RpgUi.desk(g,width,height);RpgUi.frame(g,x,y,w,h);
        RpgUi.panel(g,x+7,y+27,w-14,h-61);
        RpgUi.art(g,"seal",x+10,y+6,15,15,16,16);
        g.drawString(font,title,x+29,y+10,RpgUi.GOLD,false);
        if(!status.isBlank()) g.drawString(font,font.plainSubstrByWidth(status,w-24),x+12,y+h-19,RpgUi.GOLD,false);
    }
}
