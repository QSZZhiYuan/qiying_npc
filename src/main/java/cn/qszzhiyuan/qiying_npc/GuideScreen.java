package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

final class GuideScreen extends ToolScreen {
    private final GuideTool.Panel panel;
    private static GuideTool.Trail trail;
    private static final StringBuilder parts=new StringBuilder();
    GuideScreen(GuideTool.Panel panel) {super("祈樱 · 目标指引");this.panel=panel;}
    static void clear() {parts.setLength(0);trail=null;}
    static void receive(String kind,String data) {
        if(kind.equals("trail")) {trail=data.isEmpty()?null:NpcConfig.JSON.fromJson(data,GuideTool.Trail.class);return;}
        if(kind.equals("guidePart")) {parts.append(data);return;}
        var panel=NpcConfig.JSON.fromJson(parts.toString(),GuideTool.Panel.class);parts.setLength(0);
        Minecraft.getInstance().setScreen(new GuideScreen(panel));
    }
    private void act(String action) {send("guide",-1,panel.revision(),action);}
    @Override void content() {
        var cur=panel.selected();int l=x+13,full=w-26,half=(full-4)/2,bottom=y+h-59;
        if(cur==null) {
            text(y+31,"选择任务目标，再按顺序右键沿途方块。");
            list(y+53,y+h-37,panel.targets(),t->(t.count()>0?"◆ ":"")+t.title()+" · "+t.task()+"  /  "+(t.index()+1)+"  "+NpcLabels.goal(t.goal(),t.names()),
                t->send("guide",t.index(),panel.revision(),t.task()));
            button(x+w-64,y+h-26,54,"关闭",this::onClose);return;
        }
        var path=panel.trail();var points=path.points();
        text(y+31,cur.title()+"    ·    "+NpcLabels.goal(cur.goal(),cur.names()));
        text(y+51,path.dimension()+"    ·    "+points.size()+" / "+GuideTool.LIMIT+" 个路点");
        if(!points.isEmpty()) {
            var pos=points.getLast();text(y+70,String.format(Locale.ROOT,"末点    %.2f    %.2f    %.2f",pos.x(),pos.y(),pos.z()));
        } else text(y+70,"右键方块添加路点，右键空气返回。");
        button(l,y+93,half,"撤回末点",()->act("undo")).active=!points.isEmpty();
        button(l+half+4,y+93,half,"清空路点",()->ask("清空这条指引的全部路点？保存后生效。",()->act("clear"))).active=!points.isEmpty();
        button(l+19,y+116,full-19,"粒子颜色   ›",()->act("color"));
        addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,l+8,y+125,path.color()));
        if(bottom>y+166) text(y+140,"指引仅对追踪此任务、尚未完成本目标的玩家显示。");
        button(l,bottom,half,"继续取点",this::onClose);
        button(l+half+4,bottom,half,"保存指引",()->{
            if(points.isEmpty() && cur.count()>0) ask("删除已保存的整条指引？",this::save);
            else save();
        }).active=!points.isEmpty() || cur.count()>0;
        button(l,y+h-26,full,"放弃草稿并返回目标列表",()->act("cancel"));
    }
    private void save() {act("save");minecraft.setScreen(null);}
    // Sample the local collision surface at each particle, not just at waypoints.
    static double floor(net.minecraft.world.level.Level level,double x,double y,double z) {
        var pos=BlockPos.containing(x,y,z);double best=y,diff=1.01;
        for(int i=-2;i<=1;i++) {
            double h=Ground.top(level,pos.offset(0,i,0),x-pos.getX(),z-pos.getZ(),0);
            if(Math.abs(h-y)<diff) {best=h;diff=Math.abs(h-y);}
        }
        return best;
    }
    static void tick(Minecraft mc) {
        if(trail==null || mc.level==null || mc.player==null || mc.player.tickCount%4!=0 || trail.points().isEmpty()
            || !mc.level.dimension().location().toString().equals(trail.dimension())) return;
        var points=trail.points();int rgb=trail.color();
        var color=new Vector3f((rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f);
        var dust=new DustParticleOptions(color,.65f);
        var bright=new DustParticleOptions(new Vector3f(1f,.98f,.79f),1f);
        int budget=220;double phase=(mc.player.tickCount/4%9)/9.0;
        for(int i=0;i<points.size();i++) {
            var a=points.get(i);var b=points.get(Math.min(i+1,points.size()-1));
            var start=new Vec3(a.x(),a.y(),a.z());var delta=new Vec3(b.x(),b.y(),b.z()).subtract(start);
            double len=delta.length();var dir=delta.normalize();
            double nearest=Math.clamp(mc.player.position().subtract(start).dot(dir),0,len);
            if(mc.player.position().distanceToSqr(start.add(dir.scale(nearest)))>48*48) continue;
            for(double d=Math.max(0,Math.floor((nearest-48)*3)/3);d<=Math.min(len,nearest+48);d+=1.0/3) {
                var p=start.add(dir.scale(d));
                if(p.distanceToSqr(mc.player.position())>48*48 || !mc.level.hasChunkAt(BlockPos.containing(p))) continue;
                double h=floor(mc.level,p.x,p.y,p.z);
                mc.level.addParticle(len==0 || Math.abs(d%3-phase*3)<.2?bright:dust,true,p.x,h+.105,p.z,0,0,0);
                if(--budget<=0) return;
            }
        }
    }
}
