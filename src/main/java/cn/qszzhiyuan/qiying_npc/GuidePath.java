package cn.qszzhiyuan.qiying_npc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Distances along the recorded polyline, in blocks. Each viewer has their own cursor. */
final class GuidePath {
    record Segment(Vec3 start, Vec3 direction, double length, double offset) {
        Vec3 at(double distance) {return start.add(direction.scale(distance));}
        double project(Vec3 player) {
            Vec3 delta=player.subtract(start);
            // Project onto the floor plan so jumping and individual stair steps do not move the cut.
            double horizontal=direction.horizontalDistanceSqr();
            double distance=horizontal<1e-8 ? delta.dot(direction)
                :(delta.x*direction.x+delta.z*direction.z)/horizontal;
            return Math.clamp(distance,0,length);
        }
    }
    final List<Segment> segments=new ArrayList<>();
    final Vec3 end;
    final double length;
    private double previous=Double.NaN;

    GuidePath(List<GuideTool.Step> points) {
        Vec3 last=null;
        double total=0;
        for(var step:points) {
            // An unloaded contraption leaves a gap, not a line to its local coordinates.
            if(step==null) {last=null;continue;}
            var next=step.position();
            if(last!=null) {
                var delta=next.subtract(last);
                double len=delta.length();
                if(len>1e-4) {
                    segments.add(new Segment(last,delta.scale(1/len),len,total));
                    total+=len;
                }
            }
            last=next;
        }
        end=last;
        length=total;
    }
    double progress(Vec3 player) {
        double nearest=Double.POSITIVE_INFINITY, along=0;
        for(var segment:segments) {
            double d=segment.project(player);
            double distance=player.distanceToSqr(segment.at(d));
            double candidate=segment.offset+d;
            // At a crossing prefer the branch the viewer is already following.
            if(distance<nearest-1e-7 || Math.abs(distance-nearest)<=1e-7 && Math.abs(candidate-previous)<Math.abs(along-previous)) {
                nearest=distance;
                along=candidate;
            }
        }
        previous=along;
        return along;
    }
}
