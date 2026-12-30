package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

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
    private int selected,offset,x,y,w,h,split,visible,chapterPage;
    private boolean choosing,confirming,pending;
    QuestScreen(Screen previous,NpcNetwork.Journal data) {
        super(Component.literal(tr("qiying.journal.quest_journal"))); this.data=data;
        parent=previous instanceof QuestScreen old?old.parent:previous;
        if(previous instanceof QuestScreen old && old.data.page()==data.page() && old.data.done()==data.done() && old.data.filter().equals(data.filter())) {
            selected=Math.clamp(old.selected,0,Math.max(0,data.entries().size()-1));
            if(!old.data.entries().isEmpty()) {
                var previousKey=old.data.entries().get(old.selected).quest().progressKey;
                for(int i=0;i<data.entries().size();i++) if(data.entries().get(i).quest().progressKey.equals(previousKey)) {
                    selected=i;offset=old.offset;break;
                }
            }
        }
    }
    static void request(boolean done,int page) {request(done,page,QuestCatalog.ALL);}
    private static void request(boolean done,int page,String filter) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("journal",page,NpcNetwork.EMPTY,done?2:1,filter));
    }
    private void action(String kind) {
        if(pending) return;
        pending=true;
        var entry=data.entries().get(selected);
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(kind,data.page(),entry.profile(),entry.revision(),entry.quest().id+":"+data.filter()));
    }
    private int ticks;
    @Override public void tick() {
        if(!pending && !confirming && !choosing && !data.done() && !data.entries().isEmpty() && ++ticks%20==0) {
            var entry=data.entries().get(selected);
            if(data.entries().stream().anyMatch(e->e.quest().deadline()!=null)
                || !entry.progress().ready() && entry.quest().goals.stream().anyMatch(g->g.waiting() || g.stay() || g.type.equals("TALK")))
                PacketDistributor.sendToServer(new NpcNetwork.ToServer("journalTick",data.page(),NpcNetwork.EMPTY,0,data.filter()));
        }
    }
    boolean canRefresh(NpcNetwork.Journal fresh) {
        return !pending && !confirming && !choosing && !data.done() && (data.page()==fresh.page() || data.page()>=fresh.pages()) && data.filter().equals(fresh.filter());
    }
    private void layout() {clearWidgets();setFocused(null);init();}
    @Override public void onClose() {
        if(choosing || confirming) {choosing=confirming=false;layout();}
        else minecraft.setScreen(parent);
    }
    private String chapterName(String id) {
        if(id.equals(QuestCatalog.ALL)) return tr("qiying.chapter.all_chapters");
        for(var row:data.chapters()) if(row.id().equals(id)) return row.id().isEmpty()?tr("qiying.chapter.unassigned"):row.title();
        return tr("qiying.chapter.unassigned");
    }
    private int chapterRows() {return Math.max(1,(h-72)/23);}
    private void chapters() {
        int rows=chapterRows(),last=Math.max(0,(data.chapters().size()-1)/rows);
        chapterPage=Math.clamp(chapterPage,0,last);
        addRenderableWidget(RpgUi.button(x+w-60,y+8,51,19,tr("qiying.ui.back"),this::onClose));
        addRenderableWidget(RpgUi.button(x+9,y+8,82,19,(data.filter().equals(QuestCatalog.ALL)?"◆ ":"")+tr("qiying.chapter.all_chapters"),()->request(data.done(),0)));
        for(int i=chapterPage*rows;i<Math.min(data.chapters().size(),(chapterPage+1)*rows);i++) {
            var row=data.chapters().get(i);
            String state=row.lockedBy().isEmpty()?(row.total()>0 && row.total()==row.completed()?tr("qiying.dialogue.completed"):""):tr("qiying.journal.requires", row.lockedBy());
            String caption=(row.id().equals(data.filter())?"◆ ":"")+(row.id().isEmpty()?tr("qiying.chapter.unassigned"):row.title())+"    "+row.completed()+" / "+row.total()+"    "+state;
            addRenderableWidget(RpgUi.button(x+13,y+37+(i%rows)*23,w-26,20,caption,()->request(data.done(),0,row.id())));
        }
        addRenderableWidget(RpgUi.button(x+9,y+h-28,30,19,"‹",()->{chapterPage--;layout();})).active=chapterPage>0;
        addRenderableWidget(RpgUi.button(x+w-39,y+h-28,30,19,"›",()->{chapterPage++;layout();})).active=chapterPage<last;
    }
    private void confirmAbandon() {
        int cx=x+w/2,cy=y+h/2;
        addRenderableWidget(RpgUi.button(cx-109,cy+23,105,20,tr("qiying.dialog.cancel"),this::onClose));
        addRenderableWidget(RpgUi.button(cx+4,cy+23,105,20,tr("qiying.journal.confirm_abandon"),()->action("abandon")));
    }
    @Override public boolean isPauseScreen() { return false; }
    private void text(String value) { lines.addAll(font.split(Component.literal(value),x+w-split-16)); }
    private String item(String id) {
        var s=RewardItems.parse(minecraft.level.registryAccess(),id); return s.isEmpty()?id:s.getHoverName().getString();
    }
    @Override protected void init() {
        w=Math.min(516,width-18); h=Math.min(300,height-16); x=(width-w)/2; y=(height-h)/2; split=x+w/3; lines.clear();
        if(confirming) {confirmAbandon();return;}
        if(choosing) {chapters();return;}
        addRenderableWidget(RpgUi.button(x+9,y+8,54,19,data.done()?tr("qiying.journal.active"):"◆ "+tr("qiying.journal.active"),()->request(false,0,data.filter())));
        addRenderableWidget(RpgUi.button(x+66,y+8,54,19,data.done()?"◆ "+tr("qiying.dialogue.completed"):tr("qiying.dialogue.completed"),()->request(true,0,data.filter())));
        addRenderableWidget(RpgUi.button(x+123,y+8,w-222,19,chapterName(data.filter())+" ▾",()->{choosing=true;layout();}));
        addRenderableWidget(RpgUi.button(x+w-96,y+8,42,19,tr("qiying.journal.refresh"),()->request(data.done(),data.page(),data.filter())));
        addRenderableWidget(RpgUi.button(x+w-51,y+8,42,19,tr("qiying.ui.back"),this::onClose));
        addRenderableWidget(RpgUi.button(x+9,y+h-27,21,18,"‹",()->request(data.done(),data.page()-1,data.filter()))).active=data.page()>0;
        addRenderableWidget(RpgUi.button(split-26,y+h-27,21,18,"›",()->request(data.done(),data.page()+1,data.filter()))).active=data.page()+1<data.pages();
        int row=Math.min(26,(h-66)/6);
        for(int i=0;i<data.entries().size();i++) {
            int index=i; var q=data.entries().get(i).quest();
            addRenderableWidget(RpgUi.button(x+8,y+36+i*row,split-x-13,row-2,(selected==i?"◆ ":"")+(q.progressKey.equals(data.tracked())?"★ ":"")+q.title,()->{
                selected=index; offset=0; layout();
            }));
        }
        if(data.entries().isEmpty()) return;
        var entry=data.entries().get(selected); var q=entry.quest(); var r=q.reward;
        visible=Math.max(1,(h-104)/12);
        text(tr("qiying.chapter.chapter")+" · "+chapterName(q.chapter));
        text(tr("qiying.quest.category")+" · "+(NpcLabels.category(q.category)));
        text(tr("qiying.journal.giver")+" · "+entry.npc());
        if(q.repeatable) text(tr("qiying.journal.repeatable_quest"));
        if(!q.description.isBlank()) text(q.description);
        for(int i=0;i<q.goals.size();i++) {
            var goal=q.goals.get(i);
            int current=entry.progress().counts().get(i);
            String marker=goal.deadline() && !data.done()?"◇ ":current==goal.count?"◆ ":"◇ ";
            text(marker+NpcLabels.goal(goal,entry.names())+"   "
                +NpcLabels.progress(goal,current,entry.progress().elapsed().get(i),entry.names()));
            if(goal.deadline() && !data.done()) text(goal.retryOnTimeout?tr("qiying.journal.can_retry_after_timeout"):tr("qiying.journal.cannot_retry_after_timeout"));
        }
        if(!q.recipient.isEmpty()) text(tr("qiying.quest.turn_in_to")+" · "+NpcLabels.npc(entry.names(),q.recipient)
            +(q.option.isEmpty()?"":" "+tr("qiying.journal.choice", entry.names().getOrDefault(q.option,q.option))));
        else if(q.npcOnly) text(tr("qiying.journal.turn_in_through_npc_dialogue"));
        for(int i=0;i<r.size();i++) {
            var entryItem=r.entry(i);
            if(!entryItem.item.isBlank()) text(tr("qiying.quest.rewards")+" · "+item(entryItem.item)+" ×"+entryItem.count);
        }
        if(r.xp>0) text(tr("qiying.reward.xp")+" · "+r.xp);
        if(!r.advancement.isBlank()) text(tr("qiying.reward.advancement")+" · "+NpcLabels.advancement(r.advancement,r.advancement));
        if(r.npcFavor!=0 || r.factionFavor!=0) text(tr("qiying.journal.favor_npc")+" "+r.npcFavor+" "+tr("qiying.journal.faction")+" "+r.factionFavor);
        offset=Math.min(offset,Math.max(0,lines.size()-visible));
        boolean ready=entry.progress().ready();
        String caption=data.done()?tr("qiying.journal.claimed"):q.npcOnly?tr("qiying.journal.talk_to_npc"):!ready?tr("qiying.journal.incomplete"):q.goals.stream().noneMatch(g->g.type.equals("ITEM"))?tr("qiying.journal.claim"):tr("qiying.journal.turn_in");
        int span=x+w-split-18,slot=(span-6)/3;
        if(!data.done()) {
            boolean tracked=q.progressKey.equals(data.tracked());
            addRenderableWidget(RpgUi.button(split+8,y+h-30,slot,20,tracked?tr("qiying.journal.untrack"):tr("qiying.journal.track"),()->action("track")));
            addRenderableWidget(RpgUi.button(split+11+slot,y+h-30,slot,20,tr("qiying.journal.abandon"),()->{confirming=true;layout();}));
        }
        var claim=addRenderableWidget(RpgUi.button(split+14+2*slot,y+h-30,span-2*slot-6,20,caption,()->action("claim")));
        claim.active=!data.done() && !q.npcOnly && ready;
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {
        if(confirming) return false;
        if(choosing) {chapterPage+=sy<0?1:-1;layout();return true;}
        offset=Math.clamp(offset+(sy<0?1:-1),0,Math.max(0,lines.size()-visible)); return true;
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        RpgUi.desk(g,width,height); RpgUi.frame(g,x,y,w,h);
        if(confirming) {
            int cx=x+w/2,cy=y+h/2;
            RpgUi.panel(g,x+10,cy-58,w-20,116);
            RpgUi.center(g,tr("qiying.journal.abandon"),cx,cy-46,RpgUi.GOLD);
            RpgUi.center(g,font.plainSubstrByWidth(data.entries().get(selected).quest().title,w-46),cx,cy-30,RpgUi.TEXT);
            RpgUi.centerFit(g,tr("qiying.journal.clears_progress_you_keep_your_items"),cx,cy-10,w-40,RpgUi.GOLD);
            RpgUi.centerFit(g,tr("qiying.journal.one_time_dialogue_rewards_won_t"),cx,cy+4,w-40,RpgUi.MUTED);
            return;
        }
        if(choosing) {
            RpgUi.panel(g,x+7,y+31,w-14,h-64);
            RpgUi.center(g,tr("qiying.journal.chapter_progress"),x+w/2,y+14,RpgUi.GOLD);
            if(data.chapters().isEmpty()) RpgUi.center(g,tr("qiying.journal.no_chapters"),x+w/2,y+h/2,RpgUi.MUTED);
            RpgUi.center(g,(chapterPage+1)+" / "+Math.max(1,(data.chapters().size()+chapterRows()-1)/chapterRows()),x+w/2,y+h-22,RpgUi.GOLD);
            return;
        }
        RpgUi.panel(g,x+7,y+31,split-x-8,h-38); RpgUi.panel(g,split+2,y+31,x+w-split-9,h-38);
        g.fill(x+7,y+31,x+w-7,y+32,RpgUi.EDGE); g.fill(split,y+36,split+1,y+h-7,RpgUi.EDGE);
        RpgUi.center(g,(data.page()+1)+" / "+data.pages(),(x+split)/2,y+h-21,RpgUi.GOLD);
        if(data.entries().isEmpty()) RpgUi.center(g,data.done()?tr("qiying.journal.no_completed_quests"):tr("qiying.journal.no_active_quests"),(split+x+w)/2,y+h/2,RpgUi.GOLD);
        else {
            g.drawString(font,font.plainSubstrByWidth(data.entries().get(selected).quest().title,x+w-split-20),split+7,y+39,RpgUi.GOLD,false);
            for(int i=0;i<visible && offset+i<lines.size();i++) g.drawString(font,lines.get(offset+i),split+7,y+55+i*12,RpgUi.TEXT,false);
            if(lines.size()>visible) g.drawString(font,"↕",x+w-13,y+39,RpgUi.MINT,false);
        }
        g.drawString(font,font.plainSubstrByWidth(data.status().isEmpty()?"":tr(data.status(),data.statusTitle()),x+w-split-18),split+8,y+h-43,RpgUi.MINT,false);
    }
}
