package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

final class RouteScreen extends Screen {
    private static final String[] MODES={"OFF","PATROL","ROAM","QUEST"};
    private static final String[] LABELS={"停留","定点巡逻","范围漫游","任务往返"};
    private static final String[] STAGES={"ACTIVE","READY","INCOMPLETE","DONE"};
    private static final String[] TRIGGERS={"接取去 B，完成回 A","达标待交付","已接取未达标","完成后常驻 B"};
    final int entity;
    private final RouteTool.Panel data;
    private final NpcRoute r;
    private int x,y,w,h,selected,scroll,per,taskPage;
    private boolean picking,saving,confirmDelete;
    private int motionPicker;
    private String status="";
    private final Set<String> invalid=new HashSet<>();
    RouteScreen(int entity,RouteTool.Panel data) {
        super(Component.literal("祈樱 · 寻路"));
        this.entity=entity;this.data=data;r=data.route();selected=r.points.size()-1;
    }
    private Button button(int x,int y,int w,String text,Runnable fn) {
        return addRenderableWidget(RpgUi.button(x,y,w,18,text,fn));
    }
    private void layout() {clearWidgets();setFocused(null);init();}
    private void label(int x,int y,int w,String text) {
        addRenderableOnly((g,mx,my,t)->g.drawString(font,font.plainSubstrByWidth(text,w),x,y+5,RpgUi.TEXT,false));
    }
    private void number(int l,int top,int width,String name,int value,int min,int max,java.util.function.IntConsumer set) {
        int gap=font.width(name)+5;
        label(l,top,gap,name);
        var box=RpgUi.input(l+gap,top,width-gap,17,name);
        box.setMaxLength(9);box.setValue(Integer.toString(value));
        box.setResponder(text->{
            try {
                int i=Integer.parseInt(text);
                if(i<min || i>max) throw new NumberFormatException();
                set.accept(i);invalid.remove(name);box.setTextColor(RpgUi.IVORY);
                if(invalid.isEmpty()) status="";
            } catch(NumberFormatException ex) {
                invalid.add(name);status=name+" 范围 "+min+" 至 "+max;box.setTextColor(0xffff7766);
            }
        });
        addRenderableWidget(box);
    }
    private NpcRoute.Waypoint feet() {return new NpcRoute.Waypoint(minecraft.player.blockPosition());}
    private void move(int delta) {
        Collections.swap(r.points,selected,selected+delta);selected+=delta;layout();
    }
    private void append() {
        r.points.add(feet());selected=r.points.size()-1;scroll=Math.max(0,selected-per+1);layout();
    }
    private void taskPicker() {
        int limit=Math.max(1,(h-81)/21),pages=Math.max(1,(data.tasks().size()+limit-1)/limit);
        taskPage=Math.clamp(taskPage,0,pages-1);
        button(x+9,y+25,64,"‹ 返回",()->{picking=false;layout();});
        label(x+81,y+25,w-160,"选择触发任务   "+(taskPage+1)+" / "+pages);
        button(x+w-66,y+25,26,"‹",()->{taskPage--;layout();}).active=taskPage>0;
        button(x+w-36,y+25,26,"›",()->{taskPage++;layout();}).active=taskPage+1<pages;
        for(int i=0;i<limit && taskPage*limit+i<data.tasks().size();i++) {
            var task=data.tasks().get(taskPage*limit+i);
            button(x+10,y+49+i*21,w-20,(task.id().equals(r.quest)?"◆ ":"")+task.title()+" · "+task.id(),
                ()->{r.quest=task.id();picking=false;layout();});
        }
        if(data.tasks().isEmpty()) label(x+12,y+50,w-24,"请先用 NPC 编辑器创建任务并保存。");
    }
    private void motions() {
        var options=new ArrayList<String>();
        options.add("");
        if(motionPicker==1) options.addAll(List.of("@bow","@hop","@walk"));
        if(minecraft.level.getEntity(entity) instanceof CustomNpc n) options.addAll(NpcClient.motions(n.visual()));
        int limit=Math.max(1,(h-81)/21),pages=(options.size()+limit-1)/limit;
        taskPage=Math.clamp(taskPage,0,pages-1);
        button(x+9,y+25,64,"‹ 返回",()->{motionPicker=0;layout();});
        String selectedClip=motionPicker==1?r.arrival:motionPicker==2?r.idleB:r.idleA;
        label(x+81,y+25,w-160,(motionPicker==1?"到达 B 播放一次":motionPicker==2?"B 点待机":"A 点待机")+"  "+(taskPage+1)+"/"+pages);
        button(x+w-66,y+25,26,"‹",()->{taskPage--;layout();}).active=taskPage>0;
        button(x+w-36,y+25,26,"›",()->{taskPage++;layout();}).active=taskPage+1<pages;
        for(int i=0;i<limit && taskPage*limit+i<options.size();i++) {
            String value=options.get(taskPage*limit+i);
            String text=value.isEmpty()?(motionPicker==1?"无动作":"沿用 AI 待机"):NpcEditorScreen.display(value);
            button(x+10,y+49+i*21,w-20,(selectedClip.equals(value)?"◆ ":"")+text,()->{
                if(motionPicker==1) r.arrival=value; else if(motionPicker==2) r.idleB=value; else r.idleA=value;
                motionPicker=0;layout();
            });
        }
    }
    @Override protected void init() {
        w=Math.min(530,width-12);h=Math.min(335,height-10);x=(width-w)/2;y=(height-h)/2;
        if(!invalid.isEmpty()) status="已还原无效坐标或数值";
        invalid.clear();
        if(confirmDelete) {
            int center=x+w/2,mid=y+h/2;
            addRenderableOnly((g,mx,my,t)->{
                RpgUi.panel(g,center-125,mid-42,250,84);
                RpgUi.center(g,"删除路点 "+(selected+1)+"？",center,mid-29,RpgUi.GOLD);
                RpgUi.center(g,r.points.get(selected).label(),center,mid-9,RpgUi.TEXT);
            });
            button(center-112,mid+10,108,"取消",this::onClose);
            button(center+4,mid+10,108,"确认删除",()->{confirmDelete=false;r.points.remove(selected);layout();});
            return;
        }
        if(motionPicker!=0) {motions();return;}
        if(picking) {taskPicker();return;}
        for(int i=0;i<4;i++) {
            int k=i,cell=(w-14)/4;
            button(x+8+cell*i,y+23,cell-2,(MODES[i].equals(r.mode)?"◆ ":"")+LABELS[i],()->{r.mode=MODES[k];status="";layout();});
        }
        int top=y+46,bottom=y+h-36,left=x+8,lw=(w-19)*42/100,right=left+lw+4,rw=w-lw-20;
        boolean wander=r.mode.equals("ROAM");
        int listEnd=bottom-(r.personal()?42:0);
        per=Math.max(1,(listEnd-top-45)/20);
        selected=Math.clamp(selected,0,r.points.size()-1);
        scroll=Math.clamp(scroll,0,Math.max(0,r.points.size()-per));
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.panel(g,left,top,lw,bottom-top);RpgUi.panel(g,right,top,rw,bottom-top);
            RpgUi.section(g,left,top,lw,"路点  "+r.points.size()+"/32");
            RpgUi.section(g,right,top,rw,"编辑路点  "+(selected+1));
        });
        button(left+lw-45,top+1,19,"↑",()->{scroll-=per;layout();}).active=scroll>0;
        button(left+lw-23,top+1,19,"↓",()->{scroll+=per;layout();}).active=scroll+per<r.points.size();
        for(int i=scroll;i<Math.min(scroll+per,r.points.size());i++) {
            int j=i;
            String tag=i==0?"A":i==r.points.size()-1?"B":Integer.toString(i+1);
            button(left+4,top+23+(i-scroll)*20,lw-8,(i==selected?"◆ ":"")+tag+"  "+r.points.get(i).label(),()->{selected=j;layout();});
        }
        if(r.personal()) {
            button(left+4,listEnd-21,lw-8,"抵达 B · "+NpcEditorScreen.display(r.arrival),()->{motionPicker=1;taskPage=0;layout();})
                .setTooltip(Tooltip.create(Component.literal("抵达 B 后播放一次，再进入 B 点待机。选无动作可直接切换。")));
            int cell=(lw-9)/2;
            button(left+4,listEnd,cell-1,(!r.instant()?"◆ ":"")+"步行",()->{r.travel="WALK";layout();})
                .setTooltip(Tooltip.create(Component.literal("去程依次走过路点，返程沿原路走回。离开模拟范围会暂停。")));
            button(left+5+cell,listEnd,lw-9-cell,(r.instant()?"◆ ":"")+"瞬移",()->{r.travel="TELEPORT";layout();})
                .setTooltip(Tooltip.create(Component.literal("在 A、B 点之间直接瞬移，跳过中间路点。")));
        }
        button(left+4,bottom-21,lw-8,"＋ 加入脚下位置",this::append).active=r.points.size()<NpcRoute.MAX;
        int l=right+5,b=rw-10;
        int row=top+24,half=b/2;
        var point=r.points.get(selected);
        number(l,row,b/3-2,"X",point.x(),-29999983,29999983,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(i,a.y(),a.z()));});
        number(l+b/3,row,b/3-2,"Y",point.y(),-2048,2048,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(a.x(),i,a.z()));});
        number(l+2*b/3,row,b/3,"Z",point.z(),-29999983,29999983,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(a.x(),a.y(),i));});
        button(l,row+20,half-1,"用 NPC 位置",()->{r.points.set(selected,data.here());layout();});
        button(l+half+1,row+20,half-1,"用脚下位置",()->{r.points.set(selected,feet());layout();});
        button(l,row+40,b/3-1,"上移",()->move(-1)).active=selected>0;
        button(l+b/3,row+40,b/3-1,"下移",()->move(1)).active=selected+1<r.points.size();
        button(l+2*b/3,row+40,b/3,"删除",()->{confirmDelete=true;layout();}).active=r.points.size()>1;
        if(r.personal()) {
            var task=data.tasks().stream().filter(q->q.id().equals(r.quest)).findFirst().orElse(null);
            button(l,row+62,b,task==null?"选择触发任务 ›":"任务 · "+task.title(),()->{taskPage=0;picking=true;layout();});
            int k=Math.max(0,Arrays.asList(STAGES).indexOf(r.stage));
            var trigger=button(l,row+82,b,TRIGGERS[k]+" ›",()->{r.stage=STAGES[(k+1)%STAGES.length];layout();});
            if(k==0) trigger.setTooltip(Tooltip.create(Component.literal("接取后前往 B，达标待交付时留在 B，提交完成后返回 A。点击切换条件。")));
            if(k==3) trigger.setTooltip(Tooltip.create(Component.literal("交付前留在 A，完成后前往 B。重复接取时继续留在 B，重置任务后回 A。")));
            for(int i=0;i<2;i++) {
                boolean atB=i==1;
                String title=atB?"B 点待机":"A 点待机";
                String value=NpcEditorScreen.display(r.idleAt(atB,"沿用 AI"));
                button(l+i*(half+1),row+102,half-1,(b<202?(atB?"B · ":"A · "):title+" · ")+value,
                    ()->{motionPicker=atB?2:3;taskPage=0;layout();})
                    .setTooltip(Tooltip.create(Component.literal(title+" · "+value+"，留空时沿用 AI 页的待机设置。")));
            }
            if(row+139<bottom) label(l,row+122,b,k==3?"完成任务后"+(r.instant()?"瞬移":"步行")+"到 B，抵达后切换待机。":
                r.instant()?"瞬移往返 · 仅使用 A、B 两点":"步行往返 · 按路点顺序原路返回");
            if(row+157<bottom) label(l,row+140,b,"未单独设置的待机沿用 AI 页配置。");
        } else if(r.enabled()) {
            if(wander) number(l,row+62,b,"A 点半径（格）",r.radius,1,48,i->r.radius=i);
            else button(l,row+62,b,r.loop?"循环 · B 到 A ›":"折返 · 原路返回 ›",()->{r.loop=!r.loop;layout();});
            number(l,row+83,b,"停留时间（秒）",r.pause,0,300,i->r.pause=i);
            if(row+119<bottom) label(l,row+103,b,wander?"以第一个路点为中心，随机选择落脚点。":"按左侧路点顺序行走。");
        } else {
            label(l,row+64,b,"停用路线，保留路点。");
        }
        int foot=y+h-25;
        button(x+8,foot,Math.min(108,w/3),"继续取点",()->submit(true));
        button(x+w-115,foot,54,"保存",()->submit(false)).active=!saving;
        button(x+w-58,foot,50,"取消",this::onClose);
    }
    private void submit(boolean draft) {
        if(saving || !invalid.isEmpty()) return;
        if(!draft && r.enabled() && !r.mode.equals("ROAM") && r.points.size()<2) {status="至少需要 A、B 两个路点";return;}
        if(!draft && r.personal() && r.quest.isEmpty()) {status="请先选择触发任务";return;}
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(draft?"routeClose":"route",entity,data.uuid(),data.revision(),NpcConfig.JSON.toJson(r)));
        if(draft) {
            minecraft.player.displayClientMessage(Component.literal("潜行右键方块追加路点，右键空气返回并保存"),true);
            minecraft.setScreen(null);
        } else {saving=true;status="正在保存…";}
    }
    void rejected(String key) {status=Component.translatable(key).getString();saving=false;}
    @Override public void onClose() {
        if(confirmDelete) {confirmDelete=false;layout();return;}
        if(motionPicker!=0) {motionPicker=0;layout();return;}
        if(picking) {picking=false;layout();return;}
        if(!saving) PacketDistributor.sendToServer(new NpcNetwork.ToServer("routeClose",entity,data.uuid(),data.revision(),""));
        super.onClose();
    }
    @Override public boolean isPauseScreen() {return false;}
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(confirmDelete) return false;
        if(picking || motionPicker!=0) taskPage+=dy<0?1:-1;
        else scroll+=dy<0?1:-1;
        layout();return true;
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t) {
        RpgUi.desk(g,width,height);RpgUi.frame(g,x,y,w,h);
        RpgUi.art(g,"seal",x+7,y+4,16,16,16,16);
        g.drawString(font,font.plainSubstrByWidth("寻路  ·  "+data.name(),w-38),x+27,y+8,RpgUi.GOLD,false);
        String hint=status.isBlank()?(r.personal()?(r.instant()?"瞬移":"步行")+(r.stage.equals("DONE")?" A → B":"往返"):"潜行右键取点"):status;
        int space=w-139-Math.min(108,w/3);
        RpgUi.center(g,font.plainSubstrByWidth(hint,space),x+Math.min(108,w/3)+14+space/2,y+h-20,status.isBlank()?RpgUi.MINT:0xff8e221b);
        if(font.width(hint)>space && my>=y+h-34) setTooltipForNextRenderPass(Component.literal(hint));
    }
}
