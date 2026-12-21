package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

final class GuideScreen extends ToolScreen {
    private final GuideTool.Panel panel;
    private static GuideTool.Trail trail;
    private static GuidePath path;
    private static boolean preview;
    private record Spark(double distance,Particle particle) {}
    private static final List<Spark> sparks=new ArrayList<>();
    private static void extinguish() {
        for(var spark:sparks) spark.particle.remove();
        sparks.clear();
    }
    private static final StringBuilder parts=new StringBuilder();
    GuideScreen(GuideTool.Panel panel) {super("祈樱 · 目标指引");this.panel=panel;}
    static void clear() {parts.setLength(0);trail=null;path=null;extinguish();}
    static void receive(String kind,String data) {
        if(kind.equals("trail") || kind.equals("trailDraft")) {
            extinguish();
            preview=kind.equals("trailDraft");
            trail=data.isEmpty()?null:NpcConfig.JSON.fromJson(data,GuideTool.Trail.class);
            path=trail==null?null:new GuidePath(trail.points());
            return;
        }
        if(kind.equals("guidePart")) {parts.append(data);return;}
        var panel=NpcConfig.JSON.fromJson(parts.toString(),GuideTool.Panel.class);parts.setLength(0);
        Minecraft.getInstance().setScreen(new GuideScreen(panel));
    }
    private void act(String action) {send("guide",-1,panel.revision(),action);}
    @Override void content() {
        var cur=panel.selected();int l=x+13,full=w-26,half=(full-4)/2,bottom=y+h-59;
        if(cur==null) {
            text(y+31,"选择目标后右键起点、终点，转弯处可加点。");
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
        if(bottom>y+166) text(y+140,"草稿显示全程。玩家追踪时，走过的路线会逐步消失。");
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
    private static void emit(Minecraft mc,Vec3 pos,double distance,DustParticleOptions color) {
        if(!mc.level.hasChunkAt(BlockPos.containing(pos))) return;
        double h=floor(mc.level,pos.x,pos.y,pos.z);
        var particle=mc.particleEngine.createParticle(color,pos.x,h+.105,pos.z,0,0,0);
        if(particle!=null) {
            particle.setLifetime(7);
            sparks.add(new Spark(distance,particle));
        }
    }
    static void tick(Minecraft mc) {
        if(path==null || path.end==null || mc.level==null || mc.player==null
            || !mc.level.dimension().location().toString().equals(trail.dimension())) {extinguish();return;}
        if(mc.isPaused()) return;
        Vec3 player=mc.player.position();
        double cut=preview?0:path.progress(player);
        // Vanilla dust outlives the emission interval. Remove only our own passed particles every tick.
        sparks.removeIf(s->{
            if(s.distance<cut) s.particle.remove();
            return !s.particle.isAlive();
        });
        if(mc.player.tickCount%4!=0) return;
        int rgb=trail.color();
        var color=new Vector3f((rgb>>16&255)/255f,(rgb>>8&255)/255f,(rgb&255)/255f);
        var dust=new DustParticleOptions(color,.65f);
        var bright=new DustParticleOptions(new Vector3f(1f,.98f,.79f),1f);
        int budget=220,phase=mc.player.tickCount/4%9;
        for(var segment:path.segments) {
            if(segment.offset()+segment.length()<=cut) continue;
            double center=Math.clamp(player.subtract(segment.start()).dot(segment.direction()),0,segment.length());
            if(player.distanceToSqr(segment.at(center))>48*48) continue;
            double from=Math.max(0,Math.max(cut-segment.offset(),center-48));
            double to=Math.min(segment.length(),center+48);
            // Keep samples anchored to the path, even when the player moves a fraction of a block.
            for(double d=Math.ceil(from*3)/3;d<to;d+=1.0/3) {
                var pos=segment.at(d);
                if(player.distanceToSqr(pos)>48*48) continue;
                double along=segment.offset()+d;
                emit(mc,pos,along,Math.round(along*3)%9==phase?bright:dust);
                if(--budget<=0) return;
            }
        }
        if(player.distanceToSqr(path.end)<=48*48) emit(mc,path.end,path.length,bright);
    }
}
