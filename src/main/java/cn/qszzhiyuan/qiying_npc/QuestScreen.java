package cn.qszzhiyuan.qiying_npc;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.ArrayList;
import java.util.List;

final class QuestScreen extends Screen {
    private final Screen parent;
    private final NpcNetwork.Journal data;
    private final List<FormattedCharSequence> lines=new ArrayList<>();
    private int selected,offset,x,y,w,h,split,visible;
    QuestScreen(Screen previous,NpcNetwork.Journal data) {
        super(Component.literal("任务日志")); this.data=data;
        parent=previous instanceof QuestScreen old?old.parent:previous;
        if(previous instanceof QuestScreen old && old.data.page()==data.page() && old.data.done()==data.done())
            selected=Math.clamp(old.selected,0,Math.max(0,data.entries().size()-1));
    }
    static void request(boolean done,int page) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("journal",page,NpcNetwork.EMPTY,done?2:1,""));
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    private void text(String value) { lines.addAll(font.split(Component.literal(value),x+w-split-16)); }
    private String item(String id) {
        var s=NpcConfig.stack(id,1); return s.isEmpty()?id:s.getHoverName().getString();
    }
    @Override protected void init() {
        w=Math.min(516,width-18); h=Math.min(300,height-16); x=(width-w)/2; y=(height-h)/2; split=x+w/3; lines.clear();
        addRenderableWidget(RpgUi.button(x+9,y+8,62,19,data.done()?"进行中":"◆ 进行中",()->request(false,0)));
        addRenderableWidget(RpgUi.button(x+74,y+8,62,19,data.done()?"◆ 已完成":"已完成",()->request(true,0)));
        addRenderableWidget(RpgUi.button(x+w-102,y+8,45,19,"刷新",()->request(data.done(),data.page())));
        addRenderableWidget(RpgUi.button(x+w-54,y+8,45,19,"返回",this::onClose));
        addRenderableWidget(RpgUi.button(x+9,y+h-27,21,18,"‹",()->request(data.done(),data.page()-1))).active=data.page()>0;
        addRenderableWidget(RpgUi.button(split-26,y+h-27,21,18,"›",()->request(data.done(),data.page()+1))).active=data.page()+1<data.pages();
        int row=Math.min(26,(h-66)/6);
        for(int i=0;i<data.entries().size();i++) {
            int index=i; var q=data.entries().get(i).quest();
            addRenderableWidget(RpgUi.button(x+8,y+36+i*row,split-x-13,row-2,(selected==i?"◆ ":"")+q.title,()->{
                selected=index; offset=0; clearWidgets(); setFocused(null); init();
            }));
        }
        if(data.entries().isEmpty()) return;
        var entry=data.entries().get(selected); var q=entry.quest(); var r=q.reward;
        visible=Math.max(1,(h-89)/12);
        text("委托人 · "+entry.npc());
        if(!q.description.isBlank()) text(q.description);
        for(int i=0;i<q.goals.size();i++) {
            var goal=q.goals.get(i);
            int current=entry.progress().counts().get(i);
            text((current==goal.count?"◆ ":"◇ ")+NpcLabels.goal(goal,entry.names())+"   "+current+" / "+goal.count);
        }
        if(!q.recipient.isEmpty()) text("交付给 · "+entry.names().getOrDefault(q.recipient,q.recipient)
            +(q.option.isEmpty()?"":" ／ 选择「"+entry.names().getOrDefault(q.option,q.option)+"」"));
        else if(q.npcOnly) text("需通过 NPC 对话提交");
        if(!r.item.isBlank()) text("奖励 · "+item(r.item)+" ×"+r.count);
        if(r.xp>0) text("经验 · "+r.xp);
        if(!r.advancement.isBlank()) text("进度 · "+r.advancement);
        if(r.npcFavor!=0 || r.factionFavor!=0) text("好感变化 · 个人 "+r.npcFavor+" / 阵营 "+r.factionFavor);
        offset=Math.min(offset,Math.max(0,lines.size()-visible));
        boolean ready=entry.progress().ready();
        String caption=data.done()?"已领取":q.npcOnly?"请找 NPC 交付":!ready?"目标未完成":q.goals.stream().noneMatch(g->g.type.equals("ITEM"))?"领取奖励":"交付并领奖";
        var claim=addRenderableWidget(RpgUi.button(x+w-94,y+h-28,85,20,caption,()->PacketDistributor.sendToServer(new NpcNetwork.ToServer("claim",data.page(),entry.profile(),entry.revision(),q.id))));
        claim.active=!data.done() && !q.npcOnly && ready;
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {
        offset=Math.clamp(offset+(sy<0?1:-1),0,Math.max(0,lines.size()-visible)); return true;
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        RpgUi.desk(g,width,height); RpgUi.frame(g,x,y,w,h);
        RpgUi.panel(g,x+7,y+31,split-x-8,h-38); RpgUi.panel(g,split+2,y+31,x+w-split-9,h-38);
        g.fill(x+7,y+31,x+w-7,y+32,RpgUi.EDGE); g.fill(split,y+36,split+1,y+h-7,RpgUi.EDGE);
        RpgUi.center(g,(data.page()+1)+" / "+data.pages(),(x+split)/2,y+h-21,RpgUi.GOLD);
        if(data.entries().isEmpty()) RpgUi.center(g,data.done()?"尚无完成记录":"暂无进行中的委托",(split+x+w)/2,y+h/2,RpgUi.GOLD);
        else {
            g.drawString(font,font.plainSubstrByWidth(data.entries().get(selected).quest().title,x+w-split-20),split+7,y+39,RpgUi.GOLD,false);
            for(int i=0;i<visible && offset+i<lines.size();i++) g.drawString(font,lines.get(offset+i),split+7,y+55+i*12,RpgUi.TEXT,false);
            if(lines.size()>visible) g.drawString(font,"↕",x+w-13,y+39,RpgUi.MINT,false);
        }
        g.drawString(font,font.plainSubstrByWidth(data.status(),x+w-split-104),split+7,y+h-22,RpgUi.MINT,false);
    }
}
