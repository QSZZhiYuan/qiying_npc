package cn.qszzhiyuan.qiying_npc;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.pathfinder.Path;

/** Server-side ground navigation. A quest traverses the same waypoints in reverse on its return. */
final class RouteGoal extends Goal {
    private final CustomNpc actor;
    private int index, direction=1, wait, retry, failures;
    private BlockPos roam;
    private boolean moving,arrived;
    RouteGoal(CustomNpc actor) {
        this.actor=actor;
        setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
    }
    void reset() {
        if(arrived) actor.atDestination(false);
        arrived=false;
        index=wait=retry=failures=0;direction=1;roam=null;moving=false;
    }
    void save(CompoundTag t) {
        t.putBoolean("AtB",arrived);
        t.putInt("Step",index);t.putBoolean("Reverse",direction<0);
    }
    void load(CompoundTag t) {
        reset();
        index=Math.clamp(t.getInt("Step"),0,Math.max(0,actor.config.route.points.size()-1));
        direction=t.getBoolean("Reverse")?-1:1;
        arrived=t.getBoolean("AtB") && actor.config.route.personal() && actor.goingToB;
        if(arrived) actor.atDestination(true);
    }
    @Override public boolean canUse() {
        var r=actor.config.route;
        return r.enabled() && !actor.naturalInstance && !actor.isRouteSource() && !r.points.isEmpty()
            && r.dimension.equals(actor.level().dimension().location().toString())
            && actor.getTarget()==null && !actor.routePaused();
    }
    @Override public boolean canContinueToUse() {return canUse();}
    @Override public boolean requiresUpdateEveryTick() {return true;}
    @Override public void stop() {if(!actor.isPassenger()) actor.getNavigation().stop();retry=0;moving=false;}
    boolean moving() {return moving && !actor.getNavigation().isDone();}
    private void advance(NpcRoute r) {
        int last=r.points.size()-1;
        if(r.mode.equals("ROAM")) roam=null;
        else if(r.personal()) index=r.nextStep(index,direction>0);
        else if(r.loop) index=(index+1)%(last+1);
        else {
            if(index>=last) direction=-1;
            else if(index==0) direction=1;
            index=Math.clamp(index+direction,0,last);
        }
        wait=r.personal()?0:r.pause*20;
        failures=retry=0;
    }
    private void finish(NpcRoute r) {
        actor.getNavigation().stop();
        moving=false;
        if(r.personal() && actor.goingToB && index==r.endpoint(true) && !arrived) {
            arrived=true;
            actor.atDestination(true);
            NpcNetwork.play(actor,r.arrival);
        }
        if(!r.personal() || index!=r.endpoint(direction>0)) advance(r);
    }
    private void teleport(NpcRoute r) {
        index=r.endpoint(actor.goingToB);
        var point=r.points.get(index).pos();
        var target=Vec3.atBottomCenterOf(point);
        actor.getNavigation().stop();
        moving=false;
        var delta=target.subtract(actor.position());
        if(delta.horizontalDistanceSqr()>.04 || delta.y<-.1 || delta.y>.55) {
            if(retry-->0) return;
            retry=10;
            var level=(ServerLevel)actor.level();
            if(!level.isPositionEntityTicking(point) || !NpcRoute.safeLanding(level,point)) return;
            actor.stopRiding();
            actor.setDeltaMovement(Vec3.ZERO);
            actor.fallDistance=0;
            actor.teleportTo(target.x,target.y,target.z);
        }
        retry=0;
        finish(r);
    }
    @Override public void tick() {
        var r=actor.config.route;
        var nav=actor.getNavigation();
        if(r.personal()) {
            int desired=actor.goingToB?1:-1;
            if(arrived && desired<0) {arrived=false;actor.atDestination(false);}
            if(direction!=desired) {
                direction=desired;
                index=r.nextStep(index,actor.goingToB);
                wait=retry=failures=0;
                nav.stop();
                moving=false;
            }
            if(r.instant()) {teleport(r);return;}
        }
        if(wait>0) {wait--;return;}
        boolean wandering=r.mode.equals("ROAM");
        BlockPos center=r.points.getFirst().pos();
        if(wandering && roam==null) {
            if(!inside(actor.blockPosition(),center,r.radius)) roam=center;
            else {
                var rng=actor.getRandom();
                for(int i=0;i<8;i++) {
                    var pos=center.offset(rng.nextInt(2*r.radius+1)-r.radius,0,rng.nextInt(2*r.radius+1)-r.radius);
                    if(!inside(pos,center,r.radius) || !actor.level().hasChunkAt(pos)) continue;
                    for(int dy=3;dy>=-4;dy--) {
                        var foot=pos.above(dy);
                        if(actor.level().getBlockState(foot.below()).isFaceSturdy(actor.level(),foot.below(),net.minecraft.core.Direction.UP)
                            && actor.level().getFluidState(foot).isEmpty()
                            && actor.level().noCollision(actor,actor.getBoundingBox().move(Vec3.atBottomCenterOf(foot).subtract(actor.position())))) {
                            roam=foot;break;
                        }
                    }
                    if(roam!=null) break;
                }
                if(roam==null) {wait=20;return;}
            }
        }
        BlockPos point=wandering?roam:r.points.get(index).pos();
        double dx=actor.getX()-point.getX()-.5,dz=actor.getZ()-point.getZ()-.5;
        if(dx*dx+dz*dz<.37 && Math.abs(actor.getY()-point.getY())<1.1) {
            finish(r);
            return;
        }
        if(!nav.isDone() || retry-->0) return;
        retry=15;
        // The block overload refuses an unloaded destination. The set overload
        // searches only the loaded area around the actor, allowing a partial walk.
        Path path;
        if(actor.level().hasChunkAt(point)) path=nav.createPath(point,0);
        else if(r.personal()) path=nav.createPath(java.util.Set.of(point),0);
        else return;
        if(path!=null && wandering && inside(actor.blockPosition(),center,r.radius)) {
            for(int i=0;i<path.getNodeCount();i++) if(!inside(path.getNodePos(i),center,r.radius)) {path=null;break;}
        }
        if(path!=null && (path.getNodeCount()>1 || path.canReach()) && nav.moveTo(path,1.0)) {
            moving=true;failures=0;
        } else {
            moving=false;
            if(wandering) {roam=null;wait=10;}
            else if(!r.personal() && ++failures>=4) advance(r);
        }
    }
    private static boolean inside(BlockPos p,BlockPos center,int radius) {
        double x=p.getX()-center.getX(),z=p.getZ()-center.getZ();
        return x*x+z*z<=radius*radius;
    }
}
