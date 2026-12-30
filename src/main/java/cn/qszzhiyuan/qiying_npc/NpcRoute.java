package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** World coordinates are the blocks occupied by the NPC's feet. */
final class NpcRoute {
    static final int MAX=32;
    static final String[] STAGES={"ACTIVE","READY","INCOMPLETE","DONE","ACCEPTED"};
    String mode="OFF", quest="", stage="ACTIVE", dimension="";
    String travel="WALK";
    String arrival="", idleA="", idleB="";
    int radius=6, pause=2;
    boolean loop;
    List<Waypoint> points=new ArrayList<>();

    record Waypoint(int x,int y,int z) {
        Waypoint(BlockPos p) {this(p.getX(),p.getY(),p.getZ());}
        BlockPos pos() {return new BlockPos(x,y,z);}
        String label() {return x+"   "+y+"   "+z;}
    }
    void shift(BlockPos from,BlockPos dest,String dimension) {
        var offset=dest.subtract(from);
        points.replaceAll(w->new Waypoint(w.pos().offset(offset)));
        this.dimension=dimension;
    }
    boolean personal() {return mode.equals("QUEST");}
    boolean staysAtB() {return stage.equals("DONE") || stage.equals("ACCEPTED");}
    boolean instant() {return personal() && "TELEPORT".equals(travel);}
    int endpoint(boolean toB) {return toB?points.size()-1:0;}
    int nextStep(int step,boolean toB) {
        return instant()?endpoint(toB):Math.clamp(step+(toB?1:-1),0,points.size()-1);
    }
    boolean enabled() {return !mode.equals("OFF");}
    boolean atB(QuestLogic book) {
        if(!personal()) return false;
        if(stage.equals("ACCEPTED")) return book.hasAccepted(quest);
        if(stage.equals("DONE")) return book.hasCompleted(quest);
        return book.matches(quest,switch(stage) {
            case "READY" -> 4;
            case "INCOMPLETE" -> 2;
            default -> 6;
        });
    }
    String idleAt(boolean atB,String fallback) {
        String clip=atB?idleB:idleA;
        return personal() && !clip.isBlank()?clip:fallback;
    }
    void clean() {
        idleA=NpcConfig.text(idleA,160).trim();
        arrival=NpcConfig.text(arrival,160).trim();
        idleB=NpcConfig.text(idleB,160).trim();
        mode=NpcConfig.oneOf(mode,"OFF","PATROL","ROAM","QUEST");
        travel=NpcConfig.oneOf(travel,"WALK","TELEPORT");
        stage=NpcConfig.oneOf(stage,STAGES);
        dimension=NpcConfig.id(dimension);quest=NpcConfig.key(quest);
        radius=Math.clamp(radius,1,48);pause=Math.clamp(pause,0,300);
        points=NpcConfig.list(points,MAX,w->{});
    }
    static boolean safeLanding(ServerLevel level,BlockPos pos) {
        if(!level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) return false;
        var body=new net.minecraft.world.phys.AABB(pos.getX()+.2,pos.getY(),pos.getZ()+.2,
            pos.getX()+.8,pos.getY()+1.8,pos.getZ()+.8);
        return level.noCollision(body) && level.getBlockCollisions(null,body.move(0,-.55,0)).iterator().hasNext();
    }
    String validate(NpcConfig c,ServerLevel level) {
        if(!enabled()) return null;
        if(!level.dimension().location().toString().equals(dimension)) return "qiying.route_dimension";
        if(personal() && c.quest(quest)==null) return "qiying.bad_quest";
        if(points.size()<(mode.equals("ROAM")?1:2)) return "qiying.route_short";
        for(var p:points) {
            if(p.y<level.getMinBuildHeight() || p.y>=level.getMaxBuildHeight()-1
                || Math.abs((long)p.x)>=29999984 || Math.abs((long)p.z)>=29999984
                || !level.getWorldBorder().isWithinBounds(p.pos())) return "qiying.bad_position";
        }
        if(instant()) {
            for(boolean toB:new boolean[]{false,true}) {
                var pos=points.get(endpoint(toB)).pos();
                if(level.hasChunkAt(pos) && !safeLanding(level,pos)) return "qiying.route_landing";
            }
        } else if(personal()) {
            // Keep the route editable at the placement site. A blocked start can
            // otherwise leave an invisible source with no reachable personal NPC.
            var a=points.getFirst().pos();
            if(level.hasChunkAt(a) && !level.noCollision(new net.minecraft.world.phys.AABB(
                a.getX()+.2,a.getY(),a.getZ()+.2,a.getX()+.8,a.getY()+1.8,a.getZ()+.8))) return "qiying.route_blocked";
        }
        return null;
    }
}
