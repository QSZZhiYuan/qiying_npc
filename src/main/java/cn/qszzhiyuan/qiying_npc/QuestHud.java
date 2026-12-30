package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;

final class QuestHud {
    private static QuestTracker.Board board;
    private static final List<String> objectives=new ArrayList<>(),scores=new ArrayList<>();
    private static final ArrayDeque<QuestTracker.Plaque> queue=new ArrayDeque<>();
    private static int age;
    static void clearNotices() {queue.clear();age=0;}
    static void clear() {board=null;objectives.clear();scores.clear();clearNotices();}
    private static net.minecraft.locale.Language language;
    static void receive(String data) {
        board=data.isEmpty()?null:NpcConfig.JSON.fromJson(data,QuestTracker.Board.class);
        refreshLabels();
    }
    private static void refreshLabels() {
        language=net.minecraft.locale.Language.getInstance();
        objectives.clear();scores.clear();
        if(board==null) return;
        for(var g:board.goals()) {
            String label=NpcLabels.goal(g,board.names());
            if(g.hint.isBlank() && g.point!=null) {
                var p=g.point;
                String xyz=(int)Math.floor(p.x)+", "+(int)Math.floor(p.y)+", "+(int)Math.floor(p.z);
                if(g.killPoint()) label=tr("qiying.objective.kill")+" · "+NpcLabels.entity(g.target)+" ("+xyz+") ±"+g.radius;
                else label=(g.block()?label.split("  ",2)[0]:g.stay()?tr("qiying.hud.stay"):tr("qiying.hud.reach"))+"  ("+xyz+")";
            }
            int index=objectives.size();
            objectives.add(label);
            scores.add(NpcLabels.progress(g,board.counts().get(index),board.elapsed().get(index),board.names()));
        }
    }
    static void plaque(String json) {
        queue.addLast(NpcConfig.JSON.fromJson(json,QuestTracker.Plaque.class));
    }
    static void tick(Minecraft mc) {
        if(mc.player!=null && !mc.isPaused() && mc.screen==null && !mc.options.hideGui && !queue.isEmpty() && ++age>=64) {
            age=0;queue.removeFirst();
        }
    }
    private static String fit(Font f,String text,int max) {
        return f.width(text)>max?f.plainSubstrByWidth(text,Math.max(1,max-f.width("…")))+"…":text;
    }
    static void draw(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.options.hideGui || mc.screen!=null) return;
        var f=mc.font;
        int w=g.guiWidth(),h=g.guiHeight();
        if(board!=null && !mc.player.isSpectator()) {
            if(language!=net.minecraft.locale.Language.getInstance()) refreshLabels();
            int count=objectives.size();
            int rows=count+(board.ready()?1:0);
            int top=Math.max(queue.isEmpty()?45:87,Math.min(h/4,h-66-rows*12));
            int desired=Math.max(118,Math.max(f.width((board.chapter().isEmpty()?tr("qiying.chapter.unassigned"):board.chapter()))+12,f.width(board.title())+25));
            if(board.ready()) desired=Math.max(desired,f.width(tr("qiying.hud.ready")+" · "+(board.recipient().isEmpty()?tr("qiying.journal.quest_journal"):board.recipient()))+14);
            for(int i=0;i<count;i++) {
                int score=f.width(scores.get(i));
                desired=Math.max(desired,f.width(objectives.get(i))+score+20);
            }
            float scale=Math.min(1,(h-top-34f)/(33+12*rows));
            g.pose().pushPose();g.pose().translate(5,top,0);g.pose().scale(scale,scale,1);
            int span=Math.min(desired,(int)(Math.min(224,w/2-12)/scale));
            g.fillGradient(0,0,span,31+rows*12,0x87221913,0x46140804);
            g.fill(0,0,1,31+rows*12,0xffb98845);
            g.drawString(f,fit(f,(board.chapter().isEmpty()?tr("qiying.chapter.unassigned"):board.chapter()),span-12),7,4,0xffffdd93);
            g.fill(6,15,span-4,16,0x8eb88a4d);
            RpgUi.diamond(g,11,23,board.color());
            g.drawString(f,fit(f,board.title(),span-25),20,19,0xfffff5da);
            for(int i=0;i<count;i++) {
                var goal=board.goals().get(i);int n=board.counts().get(i);
                String score=fit(f,scores.get(i),span-46);
                int y=32+i*12,rx=span-6-f.width(score);
                int tint=goal.deadline()?(goal.duration()-board.elapsed().get(i)<=30?0xffff9675:0xffffdc83)
                    :n==goal.count?0xffa6e8ad:0xfff3e8cf;
                g.drawString(f,fit(f,objectives.get(i),rx-13),8,y,tint);
                g.drawString(f,score,rx,y,tint);
            }
            if(board.ready()) g.drawString(f,fit(f,tr("qiying.hud.ready")+" · "+(board.recipient().isEmpty()?tr("qiying.journal.quest_journal"):board.recipient()),span-14),8,32+count*12,0xffffdc83);
            g.pose().popPose();
        }
        if(!queue.isEmpty()) {
            var plaque=queue.getFirst();
            int x=(w-194)/2,y=4-Math.max(0,6-Math.min(age,64-age))*14;
            RpgUi.art(g,"quest_scroll",x,y,194,78,194,78);
            boolean accepted=plaque.event().equals("accept"),chapter=plaque.event().equals("chapter");
            String icon=accepted?"notice_accept":chapter?"notice_chapter":"notice_finish";
            RpgUi.art(g,icon,x+89,y+57,16,16,16,16);
            String key=NpcClient.JOURNAL.getTranslatedKeyMessage().getString();
            String hint=NpcClient.JOURNAL.isUnbound()?tr("qiying.hud.key_unbound"):tr("qiying.hud.key_hint", key);
            String event=accepted?tr("qiying.hud.new_quest_accepted"):chapter?tr("qiying.hud.chapter_complete"):tr("qiying.hud.quest_complete");
            String title=fit(f,plaque.title(),154);
            hint=fit(f,hint,146);
            event=fit(f,event,154);
            g.drawString(f,event,(w-f.width(event))/2,y+6,0xff643827,false);
            g.drawString(f,title,(w-f.width(title))/2,y+28,0xff42251e,false);
            g.drawString(f,hint,(w-f.width(hint))/2,y+43,0xff81543b,false);
        }
        float progress=QuestBlockClient.progress();
        if(progress>=0) {
            int x=w/2-58,y=h/2+26;
            g.fill(x-2,y-2,x+118,y+8,0xff352318);
            g.renderOutline(x-1,y-1,118,8,RpgUi.BRASS);
            g.fill(x,y,x+(int)(116*progress),y+6,0xff73c8a0);
            String label=tr("qiying.hud.keep_holding")+"  "+(int)(progress*100)+"%";
            g.drawString(f,label,(w-f.width(label))/2,y-13,0xffffe9ad);
        }
    }
}
