package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * A manual NPC with a personal route retains one inert, untracked source in the
 * world. Each nearby player tracks a different server mob, with normal entity
 * interaction range, pathfinding, facing, dialogue and merchant handling.
 */
final class RouteActors {
    private record Key(UUID profile,UUID player) {}
    private final Map<Key,CustomNpc> live=new HashMap<>();
    final Map<UUID,BlockPos> origins=new HashMap<>();

    NpcTargets.Range range(ServerPlayer p,UUID profile,NpcConfig config) {
        var actor=live.get(new Key(profile,p.getUUID()));
        if(actor!=null && actor.isAlive() && actor.level()==p.level() && actor.visibleTo(p))
            return NpcTargets.Range.nearby(p.position(),actor.position(),true);
        var saved=NpcNetwork.bucket(p,"QiyingRoutes").getCompound(profile.toString());
        if(saved.getLong("DeadUntil")>p.level().getGameTime()) return NpcTargets.Range.unavailable("qiying.distance.temporarily_unavailable");
        var r=config.route;
        var pos=resumePosition(saved,r,r.atB(QuestEvents.book(p,profile,config)));
        return NpcTargets.Range.nearby(p.position(),pos,false);
    }

    static void projectile(ProjectileImpactEvent event) {
        if(event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() instanceof CustomNpc n
            && event.getProjectile().getOwner() instanceof ServerPlayer p && !n.visibleTo(p)) event.setCanceled(true);
    }
    static CustomNpc source(CustomNpc n) {
        if(n.owner()==null) return n;
        var level=(ServerLevel)n.level();
        var origin=NpcWorld.of(level.getServer()).actors.origins.get(n.profile());
        if(origin!=null && !level.hasChunkAt(origin)) level.getChunkAt(origin);
        return level.getEntity(n.profile()) instanceof CustomNpc source && source.isRouteSource()?source:null;
    }
    void change(CustomNpc npc,boolean enabled) {
        if(npc.naturalInstance) return;
        UUID id=npc.profile();
        if(enabled) origins.put(id,npc.blockPosition());
        else disable(id);
    }
    void disable(UUID id) {
        if(origins.remove(id)!=null) {
            live.entrySet().removeIf(entry->{
                if(!entry.getKey().profile.equals(id)) return false;
                retire(entry.getValue());
                return true;
            });
        }
    }
    private static void retire(CustomNpc n) {
        if(n.getTradingPlayer() instanceof ServerPlayer p) p.closeContainer();
        n.setTradingPlayer(null);
        if(!n.isRemoved()) n.discard();
    }
    private static CompoundTag progress(ServerPlayer p,UUID id) {
        var bucket=NpcNetwork.bucket(p,"QiyingRoutes");
        if(!bucket.contains(id.toString())) bucket.put(id.toString(),new CompoundTag());
        return bucket.getCompound(id.toString());
    }
    static void leave(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p)) return;
        var actors=NpcWorld.of(p.server).actors;
        actors.live.entrySet().removeIf(entry->{
            if(!entry.getKey().player.equals(p.getUUID())) return false;
            var n=entry.getValue();
            remember(p,n);
            retire(n);
            return true;
        });
    }
    static void died(CustomNpc actor,ServerLevel level) {
        var p=level.getServer().getPlayerList().getPlayer(actor.owner());
        if(p==null) return;
        var t=progress(p,actor.profile());
        t.remove("Pos");t.remove("Stock");t.remove("AtB");
        t.putLong("DeadUntil",actor.config.respawn?level.getGameTime()+20L*actor.config.cooldown:Long.MAX_VALUE);
    }
    private static void remember(ServerPlayer p,CustomNpc n) {
        if(!n.isAlive() || n.isRemoved() || !p.getUUID().equals(n.owner())) return;
        var t=progress(p,n.profile());
        savePosition(t,n.position(),n.config.route);
        t.putFloat("Health",n.getHealth());
        n.writeTravel(t);
        n.saveStock(t);
    }
    static void savePosition(CompoundTag t,Vec3 pos,NpcRoute route) {
        t.putLong("Pos",BlockPos.containing(pos).asLong());
        t.putDouble("X",pos.x);t.putDouble("Y",pos.y);t.putDouble("Z",pos.z);
        t.putInt("Path",route.points.hashCode());
    }
    static Vec3 resumePosition(CompoundTag t,NpcRoute r,boolean toB) {
        if(r.instant()) return Vec3.atBottomCenterOf(r.points.get(r.endpoint(toB)).pos());
        if(!t.contains("Pos") || t.getInt("Path")!=r.points.hashCode())
            return Vec3.atBottomCenterOf(r.points.getFirst().pos());
        var pos=BlockPos.of(t.getLong("Pos"));
        if(t.contains("X") && t.contains("Y") && t.contains("Z")) {
            var exact=new Vec3(t.getDouble("X"),t.getDouble("Y"),t.getDouble("Z"));
            if(pos.equals(BlockPos.containing(exact))) return exact;
        }
        return Vec3.atBottomCenterOf(pos);
    }
    private static boolean nearby(ServerPlayer p,BlockPos pos) {
        return p.distanceToSqr(pos.getX()+.5,pos.getY(),pos.getZ()+.5)<128*128;
    }
    void tick(ServerLevel level,NpcWorld world) {
        if(origins.isEmpty() && live.isEmpty()) return;
        String dim=level.dimension().location().toString();
        live.entrySet().removeIf(entry->{
            var n=entry.getValue();
            if(n.level()!=level) return false;
            var key=entry.getKey();
            if(!key.player.equals(n.owner()) || !key.profile.equals(n.profile())) {retire(n);return true;}
            var p=level.getServer().getPlayerList().getPlayer(key.player);
            if(p==null) p=(ServerPlayer)level.getPlayerByUUID(key.player);
            if(n.isRemoved()) return true;
            if(p==null || p.level()!=level || !nearby(p,n.blockPosition()) || !level.isPositionEntityTicking(n.blockPosition())) {
                if(p!=null) remember(p,n);
                retire(n);return true;
            }
            if(n.isAlive()) {
                var route=n.config.route;
                n.goingToB=route.atB(QuestEvents.book(p,n.profile(),n.config));
                // An instant trip to an unloaded endpoint resumes there when its owner arrives.
                // Walking always keeps the actual last position, even if B loads before A.
                if(route.instant() && n.getTarget()==null && !n.routePaused()) {
                    var dest=route.points.get(route.endpoint(n.goingToB)).pos();
                    if(!nearby(p,dest) || !level.isPositionEntityTicking(dest)) {
                        remember(p,n);
                        if(!n.goingToB) progress(p,n.profile()).remove("AtB");
                        retire(n);
                        return true;
                    }
                }
                if(level.getGameTime()%20==0) remember(p,n);
            }
            return false;
        });
        for(var id:origins.keySet()) {
            var c=world.lookup(id);
            if(c==null || !c.route.personal() || c.route.points.size()<2 || !dim.equals(c.route.dimension)) continue;
            var r=c.route;
            for(var p:level.players()) {
                var key=new Key(id,p.getUUID());
                if(live.containsKey(key) || !p.isAlive()) continue;
                var t=NpcNetwork.bucket(p,"QiyingRoutes").getCompound(id.toString());
                if(t.getLong("DeadUntil")>level.getGameTime()) continue;
                boolean resume=t.contains("Pos") && t.getInt("Path")==r.points.hashCode();
                if(!r.instant()) {
                    var saved=resume?BlockPos.of(t.getLong("Pos")):r.points.getFirst().pos();
                    if(!nearby(p,saved) || !level.isPositionEntityTicking(saved)) continue;
                } else if(!nearby(p,r.points.getFirst().pos()) && !nearby(p,r.points.getLast().pos())) continue;
                boolean toB=r.atB(QuestEvents.book(p,id,c));
                var location=resumePosition(t,r,toB);
                var pos=BlockPos.containing(location);
                if(r.instant() && (!nearby(p,pos) || !level.isPositionEntityTicking(pos) || !NpcRoute.safeLanding(level,pos))) continue;
                var n=QiyingNpc.NPC.get().create(level);
                if(n==null) continue;
                n.assignOwner(p);n.profile=id;n.revision=world.version(id);n.goingToB=toB;
                n.anchor=r.points.getFirst().pos();
                n.configure(c,true,true);
                n.moveTo(location.x,location.y,location.z,(float)c.yaw,0);
                if(!level.noCollision(n)) {
                    // A new obstruction at the saved position must not send a walker to the other endpoint.
                    if(r.instant() || !level.noCollision(n,n.getBoundingBox().move(0,1,0))) continue;
                    n.moveTo(location.x,location.y+1,location.z,(float)c.yaw,0);
                }
                if(r.instant()) {
                    var atEnd=new CompoundTag();
                    atEnd.putInt("Step",r.endpoint(toB));
                    atEnd.putBoolean("Reverse",!toB);
                    atEnd.putBoolean("AtB",resume && toB && t.getBoolean("AtB"));
                    n.readTravel(atEnd);
                } else if(resume) n.readTravel(t);
                if(t.contains("Pos") && t.getFloat("Health")>0) n.setHealth(Math.min(t.getFloat("Health"),n.getMaxHealth()));
                n.loadStock(t);
                if(level.addFreshEntity(n)) live.put(key,n);
            }
        }
    }
}
