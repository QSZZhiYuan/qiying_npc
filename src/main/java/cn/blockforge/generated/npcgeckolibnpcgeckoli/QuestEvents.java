package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

final class QuestEvents {
    static QuestLogic book(ServerPlayer p,UUID id,NpcConfig c) {
        return new QuestLogic(NpcNetwork.bucket(p,"QiyingQuest"),NpcNetwork.bucket(p,"QiyingProgress"),id,c,item->{
            var required=NpcConfig.stack(item,1);
            if(required.isEmpty()) return 0;
            int have=0;
            for(var stack:p.getInventory().items) if(stack.is(required.getItem())) have+=stack.getCount();
            return have;
        });
    }
    static boolean submit(ServerPlayer p,QuestLogic book,NpcConfig.Quest q) {
        if(p.isSpectator()) return false;
        return book.complete(q,g->{
            int left=g.count;
            var item=NpcConfig.stack(g.target,1).getItem();
            for(var stack:p.getInventory().items) if(left>0 && stack.is(item)) {
                int take=Math.min(left,stack.getCount()); stack.shrink(take); left-=take;
            }
            p.getInventory().setChanged();
        });
    }
    static void visit(ServerPlayer p,Predicate<NpcConfig.Goal> matches) {
        if(!p.isAlive() || p.isSpectator()) return;
        var states=NpcNetwork.bucket(p,"QiyingQuest");
        for(String key:states.getAllKeys()) {
            if(states.getInt(key)!=1 || key.indexOf(':')!=36) continue;
            UUID id;
            try { id=UUID.fromString(key.substring(0,36)); } catch(IllegalArgumentException ex) { continue; }
            var c=NpcWorld.of(p.server).lookup(id);
            if(c==null) continue;
            var q=c.quest(key.substring(37));
            if(q!=null) book(p,id,c).advance(q,matches);
        }
    }
    static void kill(LivingDeathEvent event) {
        if(!event.isCanceled() && event.getSource().getEntity() instanceof ServerPlayer p && event.getEntity()!=p) {
            String target=BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()).toString();
            visit(p,g->g.type.equals("KILL") && g.target.equals(target));
        }
    }
    static void tick(PlayerTickEvent.Post e) {
        if(e.getEntity() instanceof ServerPlayer p && p.tickCount%10==0) location(p);
    }
    static void location(ServerPlayer p) {
        var level=p.serverLevel(); var pos=p.blockPosition();
        if(!level.hasChunkAt(pos)) return;
        visit(p,g->switch(g.type) {
            case "POSITION" -> g.point!=null && level.dimension().location().toString().equals(g.point.dimension)
                && p.distanceToSqr(g.point.x,g.point.y,g.point.z)<=g.radius*g.radius;
            case "BIOME" -> {
                boolean tag=g.target.startsWith("#");
                var id=ResourceLocation.tryParse(tag?g.target.substring(1):g.target);
                yield id!=null && (tag?level.getBiome(pos).is(TagKey.create(Registries.BIOME,id)):level.getBiome(pos).is(id));
            }
            case "STRUCTURE" -> structure(p,g.target);
            default -> false;
        });
    }
    private static boolean structure(ServerPlayer p,String target) {
        var level=p.serverLevel(); var pos=p.blockPosition();
        boolean tag=target.startsWith("#");
        var id=ResourceLocation.tryParse(tag?target.substring(1):target);
        if(id==null) return false;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var current=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(current==null) return false;
        for(var entry:current.getAllReferences().entrySet()) {
            var type=entry.getKey();
            if(tag?!registry.wrapAsHolder(type).is(TagKey.create(Registries.STRUCTURE,id)):!id.equals(registry.getKey(type))) continue;
            for(long ref:entry.getValue()) {
                var chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));
                if(chunk==null) continue;
                var start=chunk.getStartForStructure(type);
                if(start!=null && start.isValid() && start.getBoundingBox().isInside(pos)) return true;
            }
        }
        return false;
    }
    static ServerLevel destination(ServerPlayer p,NpcConfig.Point point) {
        if(point==null || !point.valid()) return null;
        var dim=ResourceLocation.tryParse(point.dimension);
        var level=dim==null?null:p.server.getLevel(ResourceKey.create(Registries.DIMENSION,dim));
        return level!=null && point.y>=level.getMinBuildHeight() && point.y<level.getMaxBuildHeight()
            && level.getWorldBorder().isWithinBounds(point.x,point.z)?level:null;
    }
    static boolean valid(ServerPlayer p,NpcConfig.Goal goal) {
        String target=goal.target;
        if(goal.type.equals("TALK")) {
            try { return UUID.fromString(target).toString().equals(target); } catch(IllegalArgumentException ex) { return false; }
        }
        if(goal.type.equals("POSITION")) return destination(p,goal.point)!=null;
        boolean tag=target.startsWith("#");
        var id=ResourceLocation.tryParse(tag?target.substring(1):target);
        if(id==null || id.getPath().isEmpty()) return false;
        var access=p.server.registryAccess();
        return switch(goal.type) {
            case "ITEM" -> !tag && !NpcConfig.stack(target,1).isEmpty();
            case "KILL" -> !tag && BuiltInRegistries.ENTITY_TYPE.containsKey(id);
            case "STRUCTURE" -> tag?access.registryOrThrow(Registries.STRUCTURE).getTag(TagKey.create(Registries.STRUCTURE,id)).isPresent()
                :access.registryOrThrow(Registries.STRUCTURE).containsKey(id);
            case "BIOME" -> tag?access.registryOrThrow(Registries.BIOME).getTag(TagKey.create(Registries.BIOME,id)).isPresent()
                :access.registryOrThrow(Registries.BIOME).containsKey(id);
            default -> false;
        };
    }
}
