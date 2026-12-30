package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

final class RouteScreen extends Screen {
    private static final String[] MODES={"OFF","PATROL","ROAM","QUEST"};
    private final String[] LABELS={tr("qiying.hud.stay"),tr("qiying.route.patrol"),tr("qiying.route.roam"),tr("qiying.route.quest_route")};
    private final String[] TRIGGERS={tr("qiying.route.accept_b_finish_a"),tr("qiying.condition.ready_to_turn_in"),tr("qiying.route.active_goals_pending"),tr("qiying.route.stay_at_b_after_completion"),tr("qiying.route.stay_at_b_after_acceptance")};
    final int entity;
    private final RouteTool.Panel data;
    private final NpcRoute r;
    private int x,y,w,h,selected,scroll,per,taskPage;
    private boolean picking,saving,confirmDelete;
    private int motionPicker;
    private String status="";
    private final Set<String> invalid=new HashSet<>();
    RouteScreen(int entity,RouteTool.Panel data) {
        super(Component.literal(tr("qiying.route.qiying_pathfinder")));
        this.entity=entity;this.data=data;r=data.route();selected=r.points.size()-1;
    }
    private Button button(int x,int y,int w,String text,Runnable fn) {
        return addRenderableWidget(RpgUi.button(x,y,w,18,text,fn));
    }
    private void layout() {clearWidgets();setFocused(null);init();}
    private void label(int x,int y,int w,String text) {
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.fit(g,text,x,y+5,w,RpgUi.TEXT);
            if(font.width(text)>w && mx>=x && mx<x+w && my>=y && my<y+17)
                setTooltipForNextRenderPass(Component.literal(text));
        });
    }
    private void number(int l,int top,int width,String name,int value,int min,int max,java.util.function.IntConsumer set) {
        int gap=Math.min(font.width(name)+5,Math.max(11,width-28));
        label(l,top,gap-3,name);
        var box=RpgUi.input(l+gap,top,width-gap,17,name);
        box.setMaxLength(9);box.setValue(Integer.toString(value));
        box.setResponder(text->{
            try {
                int i=Integer.parseInt(text);
                if(i<min || i>max) throw new NumberFormatException();
                set.accept(i);invalid.remove(name);box.setTextColor(RpgUi.IVORY);
                if(invalid.isEmpty()) status="";
            } catch(NumberFormatException ex) {
                invalid.add(name);status=name+" "+tr("qiying.route.range")+" "+min+" "+tr("qiying.route.to")+" "+max;box.setTextColor(0xffff7766);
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
        button(x+9,y+25,64,"‹ "+tr("qiying.ui.back"),()->{picking=false;layout();});
        label(x+81,y+25,w-160,tr("qiying.route.select_trigger_quest")+"   "+(taskPage+1)+" / "+pages);
        button(x+w-66,y+25,26,"‹",()->{taskPage--;layout();}).active=taskPage>0;
        button(x+w-36,y+25,26,"›",()->{taskPage++;layout();}).active=taskPage+1<pages;
        for(int i=0;i<limit && taskPage*limit+i<data.tasks().size();i++) {
            var task=data.tasks().get(taskPage*limit+i);
            button(x+10,y+49+i*21,w-20,(task.id().equals(r.quest)?"◆ ":"")+task.title()+" · "+task.id(),
                ()->{r.quest=task.id();picking=false;layout();});
        }
        if(data.tasks().isEmpty()) label(x+12,y+50,w-24,tr("qiying.route.create_and_save_a_quest_in"));
    }
    private void motions() {
        var options=new ArrayList<String>();
        options.add("");
        if(motionPicker==1) options.addAll(List.of("@bow","@hop","@walk"));
        if(minecraft.level.getEntity(entity) instanceof CustomNpc n) options.addAll(NpcClient.motions(n.visual()));
        int limit=Math.max(1,(h-81)/21),pages=(options.size()+limit-1)/limit;
        taskPage=Math.clamp(taskPage,0,pages-1);
        button(x+9,y+25,64,"‹ "+tr("qiying.ui.back"),()->{motionPicker=0;layout();});
        String selectedClip=motionPicker==1?r.arrival:motionPicker==2?r.idleB:r.idleA;
        label(x+81,y+25,w-160,(motionPicker==1?tr("qiying.route.play_once_at_b"):motionPicker==2?tr("qiying.route.idle_at_b"):tr("qiying.route.idle_at_a"))+"  "+(taskPage+1)+"/"+pages);
        button(x+w-66,y+25,26,"‹",()->{taskPage--;layout();}).active=taskPage>0;
        button(x+w-36,y+25,26,"›",()->{taskPage++;layout();}).active=taskPage+1<pages;
        for(int i=0;i<limit && taskPage*limit+i<options.size();i++) {
            String value=options.get(taskPage*limit+i);
            String text=value.isEmpty()?(motionPicker==1?tr("qiying.route.no_action"):tr("qiying.route.use_ai_idle")):NpcEditorScreen.display(value);
            button(x+10,y+49+i*21,w-20,(selectedClip.equals(value)?"◆ ":"")+text,()->{
                if(motionPicker==1) r.arrival=value; else if(motionPicker==2) r.idleB=value; else r.idleA=value;
                motionPicker=0;layout();
            });
        }
    }
    @Override protected void init() {
        w=Math.min(530,width-12);h=Math.min(335,height-10);x=(width-w)/2;y=(height-h)/2;
        if(!invalid.isEmpty()) status=tr("qiying.route.invalid_values_or_coordinates_reverted");
        invalid.clear();
        if(confirmDelete) {
            int center=x+w/2,mid=y+h/2;
            addRenderableOnly((g,mx,my,t)->{
                RpgUi.panel(g,center-125,mid-42,250,84);
                RpgUi.center(g,tr("qiying.route.delete_waypoint", (selected+1)),center,mid-29,RpgUi.GOLD);
                RpgUi.center(g,r.points.get(selected).label(),center,mid-9,RpgUi.TEXT);
            });
            button(center-112,mid+10,108,tr("qiying.dialog.cancel"),this::onClose);
            button(center+4,mid+10,108,tr("qiying.dialog.confirm_delete"),()->{confirmDelete=false;r.points.remove(selected);layout();});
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
            RpgUi.section(g,left,top,lw,tr("qiying.route.waypoints")+"  "+r.points.size()+"/32");
            RpgUi.section(g,right,top,rw,tr("qiying.route.edit_waypoint")+"  "+(selected+1));
        });
        button(left+lw-45,top+1,19,"↑",()->{scroll-=per;layout();}).active=scroll>0;
        button(left+lw-23,top+1,19,"↓",()->{scroll+=per;layout();}).active=scroll+per<r.points.size();
        for(int i=scroll;i<Math.min(scroll+per,r.points.size());i++) {
            int j=i;
            String tag=i==0?"A":i==r.points.size()-1?"B":Integer.toString(i+1);
            button(left+4,top+23+(i-scroll)*20,lw-8,(i==selected?"◆ ":"")+tag+"  "+r.points.get(i).label(),()->{selected=j;layout();});
        }
        if(r.personal()) {
            button(left+4,listEnd-21,lw-8,tr("qiying.route.arrival_at_b")+" · "+NpcEditorScreen.display(r.arrival),()->{motionPicker=1;taskPage=0;layout();})
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.route.play_once_on_arrival_at_b"))));
            int cell=(lw-9)/2;
            button(left+4,listEnd,cell-1,(!r.instant()?"◆ ":"")+tr("qiying.ai.walk"),()->{r.travel="WALK";layout();})
                .setTooltip(Tooltip.create(Component.literal(r.staysAtB()?tr("qiying.route.follow_waypoints_and_stay_at_b"):tr("qiying.route.follow_waypoints_and_retrace_them_on"))));
            button(left+5+cell,listEnd,lw-9-cell,(r.instant()?"◆ ":"")+tr("qiying.route.teleport"),()->{r.travel="TELEPORT";layout();})
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.route.teleport_between_a_and_b_skipping"))));
        }
        button(left+4,bottom-21,lw-8,"＋ "+tr("qiying.route.add_my_position"),this::append).active=r.points.size()<NpcRoute.MAX;
        int l=right+5,b=rw-10;
        int row=top+24,half=b/2;
        var point=r.points.get(selected);
        number(l,row,b/3-2,"X",point.x(),-29999983,29999983,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(i,a.y(),a.z()));});
        number(l+b/3,row,b/3-2,"Y",point.y(),-2048,2048,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(a.x(),i,a.z()));});
        number(l+2*b/3,row,b/3,"Z",point.z(),-29999983,29999983,i->{var a=r.points.get(selected);r.points.set(selected,new NpcRoute.Waypoint(a.x(),a.y(),i));});
        button(l,row+20,half-1,tr("qiying.route.npc_position"),()->{r.points.set(selected,data.here());layout();});
        button(l+half+1,row+20,half-1,tr("qiying.route.my_position"),()->{r.points.set(selected,feet());layout();});
        button(l,row+40,b/3-1,tr("qiying.chapter.up"),()->move(-1)).active=selected>0;
        button(l+b/3,row+40,b/3-1,tr("qiying.chapter.down"),()->move(1)).active=selected+1<r.points.size();
        button(l+2*b/3,row+40,b/3,tr("qiying.ai.delete"),()->{confirmDelete=true;layout();}).active=r.points.size()>1;
        if(r.personal()) {
            var task=data.tasks().stream().filter(q->q.id().equals(r.quest)).findFirst().orElse(null);
            button(l,row+62,b,task==null?tr("qiying.route.select_trigger_quest")+" ›":tr("qiying.dialogue.quest")+" · "+task.title(),()->{taskPage=0;picking=true;layout();});
            int k=Math.max(0,Arrays.asList(NpcRoute.STAGES).indexOf(r.stage));
            var trigger=button(l,row+82,b,TRIGGERS[k]+" ›",()->{r.stage=NpcRoute.STAGES[(k+1)%NpcRoute.STAGES.length];layout();});
            switch(r.stage) {
                case "ACTIVE" -> trigger.setTooltip(Tooltip.create(Component.literal(tr("qiying.route.go_to_b_on_acceptance_stay"))));
                case "DONE" -> trigger.setTooltip(Tooltip.create(Component.literal(tr("qiying.route.stay_at_a_until_completion_then"))));
                case "ACCEPTED" -> trigger.setTooltip(Tooltip.create(Component.literal(tr("qiying.route.move_to_b_on_first_acceptance"))));
            }
            for(int i=0;i<2;i++) {
                boolean atB=i==1;
                String title=atB?tr("qiying.route.idle_at_b"):tr("qiying.route.idle_at_a");
                String value=NpcEditorScreen.display(r.idleAt(atB,tr("qiying.route.use_ai")));
                button(l+i*(half+1),row+102,half-1,(b<202?(atB?"B · ":"A · "):title+" · ")+value,
                    ()->{motionPicker=atB?2:3;taskPage=0;layout();})
                    .setTooltip(Tooltip.create(Component.literal(title+" · "+value+tr("qiying.route.blank_uses_the_idle_animation_from"))));
            }
            if(row+139<bottom) label(l,row+122,b,r.staysAtB()?tr("qiying.route.arrival_help", (r.stage.equals("DONE")?tr("qiying.picker.done"):tr("qiying.dialogue.accept")), (r.instant()?tr("qiying.route.teleport"):tr("qiying.ai.walk"))):
                r.instant()?tr("qiying.route.teleport_both_ways_a_and_b"):tr("qiying.route.walk_both_ways_retrace_route"));
            if(row+157<bottom) label(l,row+140,b,tr("qiying.route.unset_idle_animations_use_ai_settings"));
        } else if(r.enabled()) {
            if(wander) number(l,row+62,b,tr("qiying.route.radius_at_a_blocks"),r.radius,1,48,i->r.radius=i);
            else button(l,row+62,b,r.loop?tr("qiying.route.loop_b_to_a")+" ›":tr("qiying.route.reverse_route")+" ›",()->{r.loop=!r.loop;layout();});
            number(l,row+83,b,tr("qiying.route.pause_s"),r.pause,0,300,i->r.pause=i);
            if(row+119<bottom) label(l,row+103,b,wander?tr("qiying.route.roam_randomly_around_the_first_point"):tr("qiying.route.follow_the_points_in_order"));
        } else {
            label(l,row+64,b,tr("qiying.route.route_off_waypoints_kept"));
        }
        int foot=y+h-25;
        button(x+8,foot,Math.min(108,w/3),tr("qiying.route.add_points"),()->submit(true));
        button(x+w-115,foot,54,tr("qiying.ui.save"),()->submit(false)).active=!saving;
        button(x+w-58,foot,50,tr("qiying.dialog.cancel"),this::onClose);
    }
    private void submit(boolean draft) {
        if(saving || !invalid.isEmpty()) return;
        if(!draft && r.enabled() && !r.mode.equals("ROAM") && r.points.size()<2) {status=tr("qiying.route.set_at_least_two_points_a");return;}
        if(!draft && r.personal() && r.quest.isEmpty()) {status=tr("qiying.route.choose_the_trigger_quest_first");return;}
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(draft?"routeClose":"route",entity,data.uuid(),data.revision(),NpcConfig.JSON.toJson(r)));
        if(draft) {
            minecraft.player.displayClientMessage(Component.literal(tr("qiying.route.sneak_and_right_click_blocks_to")),true);
            minecraft.setScreen(null);
        } else {saving=true;status=tr("qiying.route.saving");}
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
        g.drawString(font,font.plainSubstrByWidth(tr("qiying.route.pathfinder")+"  ·  "+data.name(),w-38),x+27,y+8,RpgUi.GOLD,false);
        String hint=status.isBlank()?(r.personal()?(r.instant()?tr("qiying.route.teleport"):tr("qiying.ai.walk"))+(r.staysAtB()?" A → B":" · "+tr("qiying.route.round_trip")):tr("qiying.route.sneak_right_click_to_mark")):status;
        int space=w-139-Math.min(108,w/3);
        RpgUi.center(g,font.plainSubstrByWidth(hint,space),x+Math.min(108,w/3)+14+space/2,y+h-20,status.isBlank()?RpgUi.MINT:0xff8e221b);
        if(font.width(hint)>space && my>=y+h-34) setTooltipForNextRenderPass(Component.literal(hint));
    }
}
