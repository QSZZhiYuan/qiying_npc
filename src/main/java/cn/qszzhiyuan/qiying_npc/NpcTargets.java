package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Persistent physical instances, separate from historical quest issuer profiles. */
final class NpcTargets {
    private record Site(String dimension,Vec3 position) {}
    private final Map<UUID,Map<UUID,Site>> instances=new HashMap<>();
    record Row(UUID id,String name,String location) {}
    record Range(double distance,String location) {
        static Range unavailable(String label) {return new Range(Double.MAX_VALUE,label);}
        static Range nearby(Vec3 player,Vec3 target,boolean loaded) {
            double distance=player.distanceTo(target);
            return new Range(distance,(loaded?"":"约 ")+String.format(Locale.ROOT,"%.1f 格",distance));
        }
    }
    boolean known(UUID profile) {return instances.containsKey(profile);}
    boolean remember(UUID profile,UUID entity,String dimension,Vec3 pos) {
        var site=new Site(dimension,pos);
        return !site.equals(instances.computeIfAbsent(profile,k->new HashMap<>()).put(entity,site));
    }
    boolean forget(UUID profile,UUID entity) {
        var sites=instances.get(profile);
        if(sites==null || sites.remove(entity)==null) return false;
        if(sites.isEmpty()) instances.remove(profile);
        return true;
    }
    void load(UUID profile,CompoundTag data) {
        for(var tag:data.getList("Instances",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)tag;
            if(t.hasUUID("Id")) remember(profile,t.getUUID("Id"),t.getString("Dim"),
                new Vec3(t.getDouble("X"),t.getDouble("Y"),t.getDouble("Z")));
        }
    }
    void save(UUID profile,CompoundTag data) {
        var sites=instances.get(profile);
        if(sites==null) return;
        var list=new ListTag();
        sites.forEach((id,site)->{
            var t=new CompoundTag();
            t.putUUID("Id",id);t.putString("Dim",site.dimension);
            t.putDouble("X",site.position.x);t.putDouble("Y",site.position.y);t.putDouble("Z",site.position.z);
            list.add(t);
        });
        data.put("Instances",list);
    }
    // Resolve only this profile's instances. Looking up a UUID never forces a chunk to load.
    Range range(ServerPlayer p,UUID profile,RouteActors actors,NpcConfig config) {
        String here=p.level().dimension().location().toString();
        Range best=null;
        if(actors.origins.containsKey(profile) && config.route.personal() && config.route.points.size()>=2) {
            best=here.equals(config.route.dimension)?actors.range(p,profile,config):Range.unavailable(config.route.dimension);
        }
        for(var entry:instances.getOrDefault(profile,Map.of()).entrySet()) {
            var id=entry.getKey();
            if(id.equals(profile) && actors.origins.containsKey(profile)) continue;
            var site=entry.getValue();
            if(!here.equals(site.dimension)) {
                if(best==null) best=Range.unavailable(site.dimension);
                continue;
            }
            var live=p.serverLevel().getEntity(id);
            if(live!=null && (!(live instanceof CustomNpc n) || !n.isAlive() || !n.visibleTo(p) || !n.profile().equals(profile))) continue;
            var candidate=Range.nearby(p.position(),live==null?site.position:live.position(),live!=null);
            if(best==null || candidate.distance<best.distance) best=candidate;
        }
        return best;
    }
}
