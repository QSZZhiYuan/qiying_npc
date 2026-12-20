package cn.blockforge.generated.npcgeckolibnpcgeckoli;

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

    static void projectile(ProjectileImpactEvent event) {
        if(event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() instanceof CustomNpc n
            && event.getProjectile().getOwner() instanceof ServerPlayer p && !n.visibleTo(p)) event.setCanceled(true);
    }
    static CustomNpc source(CustomNpc n) {
        if(n.owner==null) return n;
        var level=(ServerLevel)n.level();
        var origin=NpcWorld.of(level.getServer()).actors.origins.get(n.profile());
        if(origin!=null && !level.hasChunkAt(origin)) level.getChunkAt(origin);
        return level.getEntity(n.profile()) instanceof CustomNpc source && source.isRouteSource()?source:null;
    }
    void change(CustomNpc npc,boolean enabled) {
        if(npc.naturalInstance) return;
        UUID id=npc.profile();
        if(enabled) origins.put(id,npc.blockPosition());
        else if(origins.remove(id)!=null) {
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
        var p=level.getServer().getPlayerList().getPlayer(actor.owner);
        if(p==null) return;
        var t=progress(p,actor.profile());
        t.remove("Pos");t.remove("Stock");
        t.putLong("DeadUntil",actor.config.respawn?level.getGameTime()+20L*actor.config.cooldown:Long.MAX_VALUE);
    }
    private static void remember(ServerPlayer p,CustomNpc n) {
        if(!n.isAlive() || n.isRemoved()) return;
        var t=progress(p,n.profile());
        t.putLong("Pos",n.blockPosition().asLong());
        t.putInt("Path",n.config.route.points.hashCode());
        t.putFloat("Health",n.getHealth());
        n.writeTravel(t);
        n.saveStock(t);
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
            var p=(ServerPlayer)level.getPlayerByUUID(n.owner);
            if(n.isRemoved()) return true;
            if(p==null || p.level()!=level || !nearby(p,n.blockPosition()) || !level.isPositionEntityTicking(n.blockPosition())) {
                if(p!=null) remember(p,n);
                retire(n);return true;
            }
            if(n.isAlive()) {
                n.goingToB=n.config.route.atB(QuestEvents.book(p,n.profile(),n.config));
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
                var pos=resume?BlockPos.of(t.getLong("Pos")):r.points.getFirst().pos();
                if(!nearby(p,pos) && !nearby(p,r.points.getFirst().pos()) && !nearby(p,r.points.getLast().pos())) continue;
                boolean toB=r.atB(QuestEvents.book(p,id,c));
                // No chunk tickets. If a journey left simulation distance, resume at
                // the matching endpoint when its owner visits that side of the route.
                if(!nearby(p,pos) || !level.isPositionEntityTicking(pos)) {
                    pos=(toB?r.points.getLast():r.points.getFirst()).pos();
                    if(!nearby(p,pos) || !level.isPositionEntityTicking(pos)) continue;
                    resume=false;
                }
                var n=GeneratedMod.NPC.get().create(level);
                if(n==null) continue;
                n.owner=p.getUUID();n.profile=id;n.revision=world.version(id);n.goingToB=toB;
                n.anchor=r.points.getFirst().pos();
                n.configure(c,true,true);
                n.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,(float)c.yaw,0);
                if(!level.noCollision(n)) {
                    if(!(level.getEntity(id) instanceof CustomNpc master) || !nearby(p,master.blockPosition())) continue;
                    n.moveTo(master.getX(),master.getY(),master.getZ(),master.getYRot(),0);
                    resume=false;
                }
                if(resume) n.readTravel(t);
                else if(toB && pos.equals(r.points.getLast().pos())) {
                    var atEnd=new CompoundTag();atEnd.putInt("Step",r.points.size()-1);n.readTravel(atEnd);
                }
                if(t.contains("Pos") && t.getFloat("Health")>0) n.setHealth(Math.min(t.getFloat("Health"),n.getMaxHealth()));
                n.loadStock(t);
                if(level.addFreshEntity(n)) live.put(key,n);
            }
        }
    }
}
