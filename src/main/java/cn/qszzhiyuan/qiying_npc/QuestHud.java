package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;

final class QuestHud {
    private static QuestTracker.Board board;
    private static final List<String> objectives=new ArrayList<>();
    private static final ArrayDeque<QuestTracker.Plaque> queue=new ArrayDeque<>();
    private static int age;
    static void clear() {board=null;objectives.clear();queue.clear();age=0;}
    static void receive(String data) {
        board=data.isEmpty()?null:NpcConfig.JSON.fromJson(data,QuestTracker.Board.class);
        objectives.clear();
        if(board==null) return;
        for(var g:board.goals()) {
            String label=NpcLabels.goal(g,board.names());
            if(g.point!=null) {
                var p=g.point;
                String xyz=(int)Math.floor(p.x)+", "+(int)Math.floor(p.y)+", "+(int)Math.floor(p.z);
                label=(g.block()?label.split("  ",2)[0]:"到达")+"  ("+xyz+")";
            }
            objectives.add(label);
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
            int count=objectives.size();
            int rows=count+(board.ready()?1:0);
            int top=Math.max(45,Math.min(h/4,h-66-rows*12));
            int desired=Math.max(118,Math.max(f.width(board.chapter())+12,f.width(board.title())+25));
            if(board.ready()) desired=Math.max(desired,f.width("可交付 · "+board.recipient())+14);
            for(int i=0;i<count;i++) {
                int score=f.width(board.counts().get(i)+"/"+board.goals().get(i).count);
                desired=Math.max(desired,f.width(objectives.get(i))+score+20);
            }
            float scale=Math.min(1,(h-top-34f)/(33+12*rows));
            g.pose().pushPose();g.pose().translate(5,top,0);g.pose().scale(scale,scale,1);
            int span=Math.min(desired,(int)(Math.min(224,w/2-12)/scale));
            g.fillGradient(0,0,span,31+rows*12,0x87221913,0x46140804);
            g.fill(0,0,1,31+rows*12,0xffb98845);
            g.drawString(f,fit(f,board.chapter(),span-12),7,4,0xffffdd93);
            g.fill(6,15,span-4,16,0x8eb88a4d);
            RpgUi.diamond(g,11,23,board.color());
            g.drawString(f,fit(f,board.title(),span-25),20,19,0xfffff5da);
            for(int i=0;i<count;i++) {
                var goal=board.goals().get(i);int n=board.counts().get(i);
                String score=n+"/"+goal.count;
                int y=32+i*12,rx=span-6-f.width(score);
                int tint=n==goal.count?0xffa6e8ad:0xfff3e8cf;
                g.drawString(f,fit(f,objectives.get(i),rx-13),8,y,tint);
                g.drawString(f,score,rx,y,tint);
            }
            if(board.ready()) g.drawString(f,fit(f,"可交付 · "+board.recipient(),span-14),8,32+count*12,0xffffdc83);
            g.pose().popPose();
        }
        if(!queue.isEmpty()) {
            var plaque=queue.getFirst();
            String title=fit(f,plaque.title(),w-70);
            int width=Math.max(154,f.width(title)+42),x=(w-width)/2,y=5-Math.max(0,6-Math.min(age,64-age))*7;
            RpgUi.frame(g,x,y,width,38);
            RpgUi.center(g,"◇  "+plaque.event()+"  ◇",w/2,y+7,RpgUi.GOLD);
            RpgUi.center(g,title,w/2,y+21,RpgUi.TEXT);
        }
        float progress=QuestBlockClient.progress();
        if(progress>=0) {
            int x=w/2-58,y=h/2+26;
            g.fill(x-2,y-2,x+118,y+8,0xff352318);
            g.renderOutline(x-1,y-1,118,8,RpgUi.BRASS);
            g.fill(x,y,x+(int)(116*progress),y+6,0xff73c8a0);
            String label="保持按住  "+(int)(progress*100)+"%";
            g.drawString(f,label,(w-f.width(label))/2,y-13,0xffffe9ad);
        }
    }
}
