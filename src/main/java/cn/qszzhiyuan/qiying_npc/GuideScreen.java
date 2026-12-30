package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

final class GuideScreen extends ToolScreen {
    private final GuideTool.Panel panel;
    private static GuideTool.Trail trail;
    private static GuidePath path;
    private static boolean preview,moving;
    private record Spark(double distance,Particle particle) {}
    private static final List<Spark> sparks=new ArrayList<>();
    private static void extinguish() {
        for(var spark:sparks) spark.particle.remove();
        sparks.clear();
    }
    private static final StringBuilder parts=new StringBuilder();
    GuideScreen(GuideTool.Panel panel) {super(tr("qiying.guide.qiying_objective_guide"));this.panel=panel;}
    static void clear() {parts.setLength(0);trail=null;path=null;extinguish();}
    static void receive(String kind,String data) {
        if(kind.equals("trail") || kind.equals("trailDraft")) {
            extinguish();
            preview=kind.equals("trailDraft");
            trail=data.isEmpty()?null:NpcConfig.JSON.fromJson(data,GuideTool.Trail.class);
            moving=trail!=null && trail.points().stream().anyMatch(s->s.anchor()!=null && s.anchor().moving());
            path=trail==null?null:new GuidePath(trail.points());
            return;
        }
        if(kind.equals("guidePart")) {parts.append(data);return;}
        var panel=NpcConfig.JSON.fromJson(parts.toString(),GuideTool.Panel.class);parts.setLength(0);
        Minecraft.getInstance().setScreen(new GuideScreen(panel));
    }
    private void act(String action) {send("guide",-1,panel.revision(),action);}
    private static String label(GuideTool.Target t) {
        String style=t.mode()==null?"":tr(t.mode().labelKey);
        if(t.highlighted()) style+=style.isEmpty()?tr("qiying.guide.block_highlight"):tr("qiying.guide.highlight");
        return (t.saved()?"◆ "+style+" · ":"")+t.title()+" · "+t.task()+"  /  "+(t.index()+1)+"  "+NpcLabels.goal(t.goal(),t.names());
    }
    @Override void content() {
        var cur=panel.selected();int l=x+13,full=w-26,half=(full-4)/2,bottom=y+h-59;
        if(cur==null) {
            text(y+31,tr("qiying.guide.select_a_goal_particle_trail_arrow"));
            list(y+53,y+h-37,panel.targets(),GuideScreen::label,
                t->send("guide",t.index(),panel.revision(),t.task()));
            button(x+w-64,y+h-26,54,tr("qiying.ui.close"),this::onClose);return;
        }
        var path=panel.trail();var points=path.points();
        boolean direct=path.mode()==GuideTool.Mode.DIRECT,compact=h<275;
        int third=(full-8)/3,quarter=(full-12)/4;
        text(y+31,cur.title()+"    ·    "+NpcLabels.goal(cur.goal(),cur.names()));
        for(var mode:GuideTool.Mode.values()) {
            var b=button(l+mode.ordinal()*(third+4),y+(compact?48:55),third,(path.mode()==mode?"◆ ":"")+tr(mode.labelKey),
                ()->{if(path.mode()!=mode) act(mode.name());});
            b.setTooltip(Tooltip.create(Component.literal(switch(mode) {
                case PARTICLES -> tr("qiying.guide.right_click_blocks_in_order_to");
                case DIRECT -> tr("qiying.guide.the_arrow_in_front_of_the");
                case BOTH -> tr("qiying.guide.particles_follow_the_trail_the_arrow");
            })));
        }
        int info=y+(compact?68:83),row=y+(compact?99:128);
        String block=path.highlight()==null?tr("qiying.guide.no_highlighted_block"):(path.carrier()==null?tr("qiying.guide.highlighted_block")+"    ":tr("qiying.guide.contraption_local")+"    ")+BlockPos.of(path.highlight()).toShortString();
        text(info,path.dimension()+"    ·    "+points.size()+" / "+GuideTool.LIMIT+" "+tr("qiying.guide.waypoints"));
        if(!points.isEmpty()) {
            var pos=points.getLast();
            String label=pos.anchor()!=null && pos.anchor().moving()?tr("qiying.guide.end_local"):tr("qiying.guide.destination");
            text(info+(compact?15:19),String.format(Locale.ROOT,"%s    %.2f    %.2f    %.2f",label,pos.x(),pos.y(),pos.z()));
        } else text(info+(compact?15:19),path.highlight()!=null?block:direct?tr("qiying.guide.no_destination"):tr("qiying.guide.no_waypoints"));
        button(l,row,quarter,tr("qiying.guide.goal_position"),()->act("goal")).active=cur.goal().point!=null;
        button(l+quarter+4,row,quarter,tr("qiying.goal.my_position"),()->act("here"));
        button(l+2*(quarter+4),row,quarter,tr("qiying.guide.undo_last"),()->act("undo")).active=!points.isEmpty();
        button(l+3*(quarter+4),row,quarter,tr("qiying.guide.clear_trail"),()->ask(tr("qiying.guide.clear_every_waypoint_takes_effect_on"),()->act("clear"))).active=!points.isEmpty();
        int options=row+(compact?22:28);
        button(l+18,options,(path.arrow()?third:full)-18,tr("qiying.guide.color")+"  ›",()->act("color"));
        addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,l+8,options+9,path.color()));
        if(path.arrow()) {
            button(l+third+4,options,third,tr("qiying.guide.arrow")+" "+tr(path.size().labelKey)+"  ›",()->act("size"));
            String radius=path.hideWithin()==.5?"0.5":Integer.toString((int)path.hideWithin());
            button(l+2*(third+4),options,third,radius+" "+tr("qiying.guide.blocks_to_hide")+"  ›",()->act("hide"))
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.guide.affects_only_the_arrow_the_objective"))));
        }
        int glow=options+(compact?22:28);
        button(l,glow,third,path.highlight()==null?tr("qiying.guide.pick_highlight"):"◆ "+tr("qiying.guide.change_highlight"),()->{act("pickBlock");onClose();})
            .setTooltip(Tooltip.create(Component.literal(block+tr("qiying.guide.pick_help"))));
        button(l+third+4,glow,third,tr("qiying.guide.highlight_goal"),()->act("goalBlock")).active=cur.goal().point!=null;
        button(l+2*(third+4),glow,third,tr("qiying.guide.clear_highlight"),()->act("clearBlock")).active=path.highlight()!=null;
        if(bottom>glow+43 && !points.isEmpty()) text(glow+22,block);
        button(l,bottom,half,direct?tr("qiying.guide.pick_destination_in_world"):tr("qiying.route.add_points"),this::onClose);
        button(l+half+4,bottom,half,tr("qiying.guide.save_guide"),()->{
            if(path.empty() && cur.saved()) ask(tr("qiying.guide.delete_this_saved_guide"),this::save);
            else save();
        }).active=!path.empty() || cur.saved();
        button(l,y+h-26,full,tr("qiying.guide.discard_draft_and_return_to_goals"),()->act("cancel"));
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
        double h=moving?pos.y:floor(mc.level,pos.x,pos.y,pos.z);
        var particle=mc.particleEngine.createParticle(color,pos.x,h+.105,pos.z,0,0,0);
        if(particle!=null) {
            particle.setLifetime(7);
            sparks.add(new Spark(distance,particle));
        }
    }
    private static boolean active(Minecraft mc) {
        return path!=null && mc.level!=null && mc.player!=null && mc.player.isAlive()
            && !mc.player.isSpectator() && mc.level.dimension().location().toString().equals(trail.dimension());
    }
    static GuideTool.Trail arrow(Minecraft mc) {
        return trail!=null && trail.arrow() && !trail.points().isEmpty() && !mc.options.hideGui && active(mc)?trail:null;
    }
    static GuideTool.Trail highlight(Minecraft mc) {
        return trail!=null && trail.highlight()!=null && active(mc)?trail:null;
    }
    static void tick(Minecraft mc) {
        if(!active(mc) || trail.points().isEmpty() || trail.mode()==GuideTool.Mode.DIRECT) {extinguish();return;}
        if(mc.isPaused()) return;
        if(moving) {
            if(mc.player.tickCount%4!=0) return;
            extinguish();
            var steps=new ArrayList<GuideTool.Step>();
            for(var s:trail.points()) {
                if(s.anchor()==null || !s.anchor().moving()) steps.add(s);
                else {
                    var v=BlockRef.create()?CreateTargetClient.waypoint(s,1,true):null;
                    steps.add(v==null?null:new GuideTool.Step(v.x,v.y,v.z));
                }
            }
            path=new GuidePath(steps);
        }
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
        if(path.end!=null && player.distanceToSqr(path.end)<=48*48) emit(mc,path.end,path.length,bright);
    }
}
