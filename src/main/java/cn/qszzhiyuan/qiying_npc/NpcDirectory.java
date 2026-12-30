package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** The directory contains logical route characters, never another player's route position. */
final class NpcDirectory {
    record Row(UUID id,String name,String title,String dimension,int x,int y,int z,double distance,String kind) {}
    private static final Map<ServerPlayer,UUID> remote=new WeakHashMap<>();

    private static Map<UUID,CustomNpc> loaded(ServerPlayer p) {
        var result=new LinkedHashMap<UUID,CustomNpc>();
        for(var level:p.server.getAllLevels()) for(var entity:level.getAllEntities()) {
            if(!(entity instanceof CustomNpc n) || !n.isAlive() || n.isRemoved()) continue;
            if(n.owner()==null && !n.isRouteSource()) result.put(n.getUUID(),n);
            else result.merge(n.profile(),n,(old,next)->{
                if(old.visibleTo(p) || next.visibleTo(p)) return old.visibleTo(p)?old:next;
                return old.isRouteSource()?old:next;
            });
        }
        return result;
    }
    private static Vec3 position(ServerPlayer p,CustomNpc npc) {
        if(npc.visibleTo(p)) return npc.position();
        var route=npc.config.route;
        if(route.points.size()<2) return Vec3.atBottomCenterOf(npc.anchor==null?npc.blockPosition():npc.anchor);
        var saved=NpcNetwork.bucket(p,"QiyingRoutes").getCompound(npc.profile().toString());
        return RouteActors.resumePosition(saved,route,route.atB(QuestEvents.book(p,npc.profile(),npc.config)));
    }
    static List<Row> rows(ServerPlayer p) {
        var entries=new ArrayList<Row>();
        loaded(p).forEach((id,n)->{
            Vec3 target=position(p,n);
            var pos=BlockPos.containing(target);
            entries.add(new Row(id,NpcText.plain(n.config.name),NpcText.plain(n.config.title),n.level().dimension().location().toString(),
                pos.getX(),pos.getY(),pos.getZ(),p.level()==n.level()?p.position().distanceTo(target):-1,
                n.naturalInstance?"qiying.spawn.natural_spawning":n.config.route.personal()?"qiying.directory.personal_route":"qiying.directory.manually_placed"));
        });
        entries.sort(Comparator.comparingDouble((Row r)->r.distance<0?Double.MAX_VALUE:r.distance)
            .thenComparing(Row::dimension).thenComparing(Row::name).thenComparing(Row::id));
        return entries;
    }
    static InteractionResult open(ServerPlayer p) {
        if(!QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        remote.remove(p);
        var rows=rows(p);
        for(int i=0;i<rows.size();i+=100) {
            var part=rows.subList(i,Math.min(i+100,rows.size()));
            PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("dirPart",i,NpcConfig.JSON.toJson(part)));
        }
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("directory",rows.size(),""));
        return InteractionResult.CONSUME;
    }
    static void bind(ServerPlayer p,CustomNpc npc,boolean fromDirectory) {
        if(fromDirectory) remote.put(p,npc.getUUID());
        else remote.remove(p);
    }
    static CustomNpc remoteTarget(ServerPlayer p,NpcNetwork.ToServer msg) {
        if(!msg.uuid().equals(remote.get(p)) || !QiyingNpc.canManage(p)) return null;
        for(var level:p.server.getAllLevels()) if(level.getEntity(msg.uuid()) instanceof CustomNpc n
            && n.getId()==msg.entity() && n.isAlive() && (n.visibleTo(p) || n.isRouteSource())) return n;
        return null;
    }
    static void receive(ServerPlayer p,NpcNetwork.ToServer msg) {
        if(!QiyingNpc.requireOperator(p)) return;
        if(msg.kind().equals("directory")) {open(p);return;}
        var npc=loaded(p).get(msg.uuid());
        if(npc==null) {error(p,"qiying.directory.npc_unloaded_refresh_the_list");return;}
        if(msg.kind().equals("remote")) {
            var target=npc.visibleTo(p)?npc:RouteActors.source(npc);
            if(target==null) {error(p,"qiying.directory.original_npc_not_loaded_refresh_later");return;}
            NpcNetwork.openEditor(p,target,true);
            return;
        }
        var level=(ServerLevel)npc.level();
        var target=position(p,npc);
        var origin=BlockPos.containing(target);
        // Look for a standable spot beside the character and turn to face it.
        for(int radius:new int[]{2,1,3,0}) for(int dy:new int[]{0,1,-1,2,-2})
            for(int x=-radius;x<=radius;x++) for(int z=-radius;z<=radius;z++) {
                if(Math.max(Math.abs(x),Math.abs(z))!=radius) continue;
                var pos=origin.offset(x,dy,z);
                if(!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) continue;
                var dest=DismountHelper.findSafeDismountLocation(EntityType.PLAYER,level,pos,true);
                if(dest==null || !level.getFluidState(pos).isEmpty() || !level.noCollision(p,p.getBoundingBox().move(dest.subtract(p.position())))) continue;
                float yaw=(float)Math.toDegrees(Math.atan2(dest.x-target.x,target.z-dest.z));
                if(p.teleportTo(level,dest.x,dest.y,dest.z,Set.of(),yaw,0)) {
                    p.fallDistance=0;
                    PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("dirClose",0,""));
                    return;
                }
            }
        error(p,"qiying.directory.no_safe_spot_nearby");
    }
    private static void error(ServerPlayer p,String message) {
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("dirError",0,message));
    }
}
