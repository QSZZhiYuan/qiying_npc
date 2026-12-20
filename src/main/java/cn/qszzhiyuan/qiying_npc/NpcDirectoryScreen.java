package cn.qszzhiyuan.qiying_npc;

import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

final class NpcDirectoryScreen extends Screen {
    private final List<NpcDirectory.Row> rows;
    private List<NpcDirectory.Row> filtered;
    private final List<net.minecraft.client.gui.components.Button> actions=new java.util.ArrayList<>();
    private net.minecraft.client.gui.components.Button back,next;
    private int x,y,w,h,page,per;
    private String query="",status="";
    NpcDirectoryScreen(List<NpcDirectory.Row> rows,Screen previous) {
        super(Component.literal("全局 NPC 面板"));
        this.rows=rows;
        if(previous instanceof NpcDirectoryScreen old) {query=old.query;page=old.page;}
    }
    private void send(String action,NpcDirectory.Row row) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(action,0,row==null?NpcNetwork.EMPTY:row.id(),0,""));
    }
    void error(String message) {status=message;}
    private String dimension(String value) {
        return switch(value) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> value;
        };
    }
    private String location(NpcDirectory.Row r) {
        return dimension(r.dimension())+"  "+r.x()+"  "+r.y()+"  "+r.z();
    }
    private String distance(NpcDirectory.Row r) {
        return r.distance()<0?"跨维度":String.format(Locale.ROOT,"%.1f 格",r.distance());
    }
    private String name(NpcDirectory.Row r) {
        return (r.name().isBlank()?"未命名 NPC":r.name())+(r.title().isBlank()?"":" · "+r.title());
    }
    private int pages() {return Math.max(1,(filtered.size()+per-1)/per);}
    private void update() {
        String term=query.strip().toLowerCase(Locale.ROOT);
        filtered=term.isEmpty()?rows:rows.stream().filter(r->
            (name(r)+" "+r.kind()+" "+location(r)+" "+r.dimension()+" "+r.id()).toLowerCase(Locale.ROOT).contains(term)).toList();
        page=Math.clamp(page,0,pages()-1);
        status="";
        refreshButtons();
    }
    private void refreshButtons() {
        if(back==null) return;
        for(int i=0;i<actions.size();i++) actions.get(i).visible=row(i/2)!=null;
        back.active=page>0;next.active=page+1<pages();
    }
    private void turn(int delta) {page=Math.clamp(page+delta,0,pages()-1);refreshButtons();}
    private NpcDirectory.Row row(int index) {
        int i=page*per+index;
        return i<filtered.size()?filtered.get(i):null;
    }
    @Override protected void init() {
        w=Math.min(width-18,574);h=Math.min(height-16,350);x=(width-w)/2;y=(height-h)/2;
        per=Math.max(1,(h-87)/32);
        actions.clear();back=next=null;
        update();
        var search=RpgUi.input(x+10,y+28,w-116,18,"搜索 NPC");
        search.setHint(Component.literal("搜索名字、称号、维度或坐标"));
        search.setMaxLength(100);search.setValue(query);
        search.setResponder(value->{query=value;page=0;update();});
        addRenderableWidget(search);
        addRenderableWidget(RpgUi.button(x+w-102,y+27,45,19,"刷新",()->send("directory",null)));
        addRenderableWidget(RpgUi.button(x+w-54,y+27,45,19,"关闭",this::onClose));
        for(int i=0;i<per;i++) {
            int index=i,top=y+59+i*32;
            var tp=addRenderableWidget(RpgUi.button(x+w-116,top,42,20,"传送",()->{
                var r=row(index);if(r!=null) send("goto",r);
            }));
            var edit=addRenderableWidget(RpgUi.button(x+w-71,top,59,20,"远程编辑",()->{
                var r=row(index);if(r!=null) send("remote",r);
            }));
            actions.add(tp);actions.add(edit);
        }
        back=addRenderableWidget(RpgUi.button(x+10,y+h-27,24,18,"‹",()->turn(-1)));
        next=addRenderableWidget(RpgUi.button(x+89,y+h-27,24,18,"›",()->turn(1)));
        refreshButtons();
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {turn(sy>0?-1:1);return true;}
    @Override public boolean isPauseScreen() {return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        RpgUi.desk(g,width,height);RpgUi.frame(g,x,y,w,h);
        RpgUi.art(g,"seal",x+10,y+7,15,15,16,16);
        g.drawString(font,title,x+30,y+11,RpgUi.GOLD,false);
        String total="已加载  "+filtered.size()+" / "+rows.size();
        g.drawString(font,total,x+w-11-font.width(total),y+11,RpgUi.MINT,false);
        RpgUi.panel(g,x+7,y+50,w-14,h-82);
        for(int i=0;i<per;i++) {
            var r=row(i);if(r==null) break;
            int top=y+53+i*32;
            boolean hover=mx>=x+9 && mx<x+w-9 && my>=top && my<top+31;
            if(hover || i%2!=0) g.fill(x+9,top,x+w-9,top+31,hover?0x66ffebb8:0x20744522);
            String d=distance(r);
            int end=x+w-123;
            g.drawString(font,font.plainSubstrByWidth(name(r),end-x-21-font.width(d)),x+14,top+5,RpgUi.GOLD,false);
            g.drawString(font,d,end-font.width(d),top+5,RpgUi.MINT,false);
            g.drawString(font,font.plainSubstrByWidth(location(r)+" · "+r.kind(),end-x-14),x+14,top+18,RpgUi.TEXT,false);
            if(hover && mx<end) setTooltipForNextRenderPass(Component.literal(name(r)+"\n"+location(r)+" · "+r.kind()+"\n"+r.id()));
        }
        if(filtered.isEmpty()) RpgUi.center(g,rows.isEmpty()?"暂无已加载的 NPC":"没有匹配的 NPC",width/2,height/2,RpgUi.MUTED);
        RpgUi.center(g,(page+1)+" / "+pages(),x+61,y+h-22,RpgUi.GOLD);
        g.drawString(font,font.plainSubstrByWidth(status.isEmpty()?"按距离排序 · 滚轮翻页":status,w-130),x+121,y+h-22,status.isEmpty()?RpgUi.MUTED:RpgUi.GOLD,false);
    }
}
