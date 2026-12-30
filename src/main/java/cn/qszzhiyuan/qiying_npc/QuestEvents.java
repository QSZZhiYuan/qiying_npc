package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

final class QuestEvents {
    static QuestLogic book(ServerPlayer p,UUID id,NpcConfig c) {
        return new QuestLogic(NpcNetwork.bucket(p,"QiyingQuest"),NpcNetwork.bucket(p,"QiyingProgress"),
            NpcNetwork.bucket(p,"QiyingFavor"),id,c,item->{
            var required=NpcConfig.stack(item,1);
            if(required.isEmpty()) return 0;
            int have=0;
            for(var stack:p.getInventory().items) if(stack.is(required.getItem())) have+=stack.getCount();
            return have;
        }).global(NpcWorld.of(p.server).tasks,NpcNetwork.bucket(p,"QiyingIssuers"),target->{
            var a=p.server.getAdvancements().get(ResourceLocation.parse(target));
            return a!=null && p.getAdvancements().getOrStartProgress(a).isDone();
        }).pastAttempts(NpcNetwork.bucket(p,QuestLogic.PAST_ATTEMPTS));
    }
    private static final Map<ServerPlayer,UUID> sessions=new WeakHashMap<>();
    private static QuestTimers.Now now(ServerPlayer p) {
        var level=p.server.overworld();
        return QuestTimers.Now.sample(level.getGameTime(),level.getDayTime(),sessions.computeIfAbsent(p,k->UUID.randomUUID()),
            p.level().dimension().location().toString());
    }
    static boolean accept(ServerPlayer p,QuestLogic book,NpcConfig.Quest q) {
        return acceptAll(p,book,List.of(q));
    }
    static boolean acceptAll(ServerPlayer p,QuestLogic book,List<NpcConfig.Quest> quests) {
        var accepted=quests.stream().filter(book::accept).toList();
        if(accepted.isEmpty()) return false;
        var start=now(p);
        for(var q:accepted) {
            book.sample(q,start,g->inside(p,g));
            p.displayClientMessage(net.minecraft.network.chat.Component.translatable("qiying.accepted",q.title),false);
        }
        location(p);
        QuestBlocks.sync(p);
        QuestTracker.accept(p,accepted);
        return true;
    }
    static void followUp(ServerPlayer p,NpcConfig.Quest completed) {
        var catalog=NpcWorld.of(p.server).tasks;
        var next=catalog.get(completed.followUp);
        if(next!=null) NpcNetwork.bucket(p,"QiyingFollowups").putString(completed.progressKey,next.progressKey);
        pending(p);
    }
    // The previous issuer owns the new journal entry even for hand-in at another NPC.
    // A chapter lock can delay acceptance. Retain stable keys, never replay past rewards.
    private static void pending(ServerPlayer p) {
        var pending=NpcNetwork.playerData(p).getCompound("QiyingFollowups");
        if(pending.isEmpty()) return;
        var world=NpcWorld.of(p.server);
        for(String key:List.copyOf(pending.getAllKeys())) {
            var source=world.tasks.byKey(key);
            var target=world.tasks.byKey(pending.getString(key));
            if(source==null || target==null || !source.followUp.equals(target.id)) {pending.remove(key);continue;}
            var id=QuestCatalog.issuer(NpcNetwork.bucket(p,"QiyingIssuers"),source);
            var cfg=world.lookup(id);
            if(cfg==null) {pending.remove(key);continue;}
            var book=book(p,id,cfg);
            if(!book.completed(source) || book.locked(target) || book.state(target)==1 || book.completed(target) && !target.repeatable || accept(p,book,target)) pending.remove(key);
        }
    }
    static boolean submit(ServerPlayer p,QuestLogic book,NpcConfig.Quest q) {
        if(p.isSpectator()) return false;
        if(book.expire(q)) {
            timeout(p,q);
            return false;
        }
        boolean replay=book.completed(q);
        boolean done=book.complete(q,g->{
            int left=g.count;
            var item=NpcConfig.stack(g.target,1).getItem();
            for(var stack:p.getInventory().items) if(left>0 && stack.is(item)) {
                int take=Math.min(left,stack.getCount()); stack.shrink(take); left-=take;
            }
            p.getInventory().setChanged();
        });
        if(done) {QuestBlocks.sync(p);QuestTracker.complete(p,q,replay);}
        return done;
    }
    static void active(ServerPlayer p,java.util.function.BiConsumer<QuestLogic,NpcConfig.Quest> action) {
        if(!p.isAlive() || p.isSpectator()) return;
        var states=NpcNetwork.bucket(p,"QiyingQuest");
        var world=NpcWorld.of(p.server);
        for(String key:states.getAllKeys()) {
            if(!QuestLogic.active(states.getInt(key))) continue;
            var q=world.tasks.byKey(key);
            if(q==null) continue;
            var id=QuestCatalog.issuer(NpcNetwork.bucket(p,"QiyingIssuers"),q);
            var c=world.lookup(id);
            if(c!=null) action.accept(book(p,id,c),q);
        }
    }
    static void visit(ServerPlayer p,Predicate<NpcConfig.Goal> matches) {
        active(p,(logic,q)->logic.advance(q,matches));
    }
    static Predicate<NpcConfig.Goal> conversation(ServerPlayer p,UUID profile) {
        String target=profile.toString();
        return g->g.type.equals("TALK")?g.target.equals(target):g.location() && inside(p,g);
    }
    static void craft(net.neoforged.neoforge.event.entity.player.PlayerEvent.ItemCraftedEvent event) {
        var stack=event.getCrafting();
        if(!(event.getEntity() instanceof ServerPlayer p) || stack.isEmpty()) return;
        String item=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        active(p,(logic,q)->logic.advance(q,g->g.type.equals("CRAFT") && g.target.equals(item),stack.getCount()));
    }
    static void kill(LivingDeathEvent event) {
        if(!event.isCanceled() && event.getSource().getEntity() instanceof ServerPlayer p && event.getEntity()!=p) {
            String target=BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()).toString();
            var victim=event.getEntity();
            if(victim.level() instanceof ServerLevel level)
                visit(p,g->g.type.equals("KILL") && g.target.equals(target)
                    && (g.killArea.equals("ANY") || inside(level,victim,g,g.killArea,g.areaId)));
        }
    }
    static void tick(PlayerTickEvent.Post e) {
        if(e.getEntity() instanceof ServerPlayer p) {
            boolean playing=p.isAlive() && !p.isSpectator();
            boolean periodic=p.tickCount%10==0;
            updateTimers(p,playing,periodic);
            if(playing && periodic) {
                pending(p);
                location(p);
                QuestBlocks.sync(p);
                QuestTracker.sync(p);
            }
            QuestBlocks.tick(p);
        }
    }
    static void checkDeadlines(ServerPlayer p) {updateTimers(p,false,false);}
    private static void timeout(ServerPlayer p,NpcConfig.Quest q) {
        // Keep block interactions and pending breaks for other active quests intact.
        QuestBlocks.sync(p);
        QuestTracker.sync(p);
        p.displayClientMessage(Component.translatable(q.deadline().retryOnTimeout?"qiying.timeout_retry":"qiying.timeout_locked",q.title),false);
    }
    private static void updateTimers(ServerPlayer p,boolean playing,boolean periodic) {
        var states=NpcNetwork.bucket(p,"QiyingQuest");
        if(states.isEmpty()) return;
        var world=NpcWorld.of(p.server);
        QuestTimers.Now sample=null;
        // Expiry can remove active keys. Collect only due quests, then end them after iteration.
        List<NpcConfig.Quest> due=null;
        for(var key:states.getAllKeys()) {
            if(!QuestLogic.active(states.getInt(key))) continue;
            var q=world.tasks.byKey(key);
            if(q==null) continue;
            boolean timed=false;
            for(var g:q.goals) {
                if(g.deadline()) {
                    var data=NpcNetwork.bucket(p,"QiyingProgress").getCompound(key);
                    if(QuestTimers.remaining(data,g,System.currentTimeMillis())==0) {
                        if(due==null) due=new ArrayList<>();
                        due.add(q);
                    }
                } else if(playing && (g.stay() || periodic && g.waiting())) timed=true;
            }
            if(!timed) continue;
            var id=QuestCatalog.issuer(NpcNetwork.bucket(p,"QiyingIssuers"),q);
            var cfg=world.lookup(id);
            if(cfg==null) continue;
            if(sample==null) sample=now(p);
            book(p,id,cfg).sample(q,sample,g->inside(p,g));
        }
        if(due!=null) for(var q:due) {
            var id=QuestCatalog.issuer(NpcNetwork.bucket(p,"QiyingIssuers"),q);
            var cfg=world.lookup(id);
            if(cfg!=null && book(p,id,cfg).expire(q)) timeout(p,q);
        }
    }
    static void location(ServerPlayer p) {
        visit(p,g->g.location() && inside(p,g));
    }
    private static boolean inside(ServerPlayer p,NpcConfig.Goal g) {
        return inside(p.serverLevel(),p,g,g.type,g.target);
    }
    private static boolean inside(ServerLevel level,Entity entity,NpcConfig.Goal g,String type,String target) {
        var pos=entity.blockPosition();
        if(!level.hasChunkAt(pos)) return false;
        return switch(type) {
            case "POSITION" -> g.inRadius(level.dimension().location().toString(),entity.getX(),entity.getY(),entity.getZ());
            case "BIOME" -> {
                boolean tag=target.startsWith("#");
                var id=ResourceLocation.tryParse(tag?target.substring(1):target);
                yield id!=null && (tag?level.getBiome(pos).is(TagKey.create(Registries.BIOME,id)):level.getBiome(pos).is(id));
            }
            case "STRUCTURE" -> structure(level,pos,target);
            default -> false;
        };
    }
    private static boolean structure(ServerLevel level,BlockPos pos,String target) {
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
        if(goal.waiting() || goal.deadline()) return goal.timeValue>0;
        if(goal.type.equals("POSITION")) return destination(p,goal.point)!=null;
        if(goal.type.equals("QUEST")) return !target.isEmpty();
        if(goal.type.equals("KILL")) {
            var mob=ResourceLocation.tryParse(target);
            if(mob==null || !BuiltInRegistries.ENTITY_TYPE.containsKey(mob)) return false;
            if(goal.killArea.equals("ANY")) return true;
            if(goal.killPoint()) return destination(p,goal.point)!=null;
            return validRegion(p,goal.killArea,goal.areaId);
        }
        if(goal.location()) return validRegion(p,goal.type,target);
        boolean tag=target.startsWith("#");
        var id=ResourceLocation.tryParse(tag?target.substring(1):target);
        if(id==null || id.getPath().isEmpty()) return false;
        return switch(goal.type) {
            case "CLICK","BREAK","PLACE" -> !tag && destination(p,goal.point)!=null
                && BuiltInRegistries.BLOCK.getOptional(id).filter(b->!b.defaultBlockState().isAir()).isPresent()
                && (goal.held.isEmpty() || !NpcConfig.stack(goal.held,1).isEmpty());
            case "ADVANCEMENT" -> !tag && p.server.getAdvancements().get(id)!=null;
            case "ITEM","CRAFT" -> !tag && !NpcConfig.stack(target,1).isEmpty();
            default -> false;
        };
    }
    private static boolean validRegion(ServerPlayer p,String type,String target) {
        boolean tag=target.startsWith("#");
        var id=ResourceLocation.tryParse(tag?target.substring(1):target);
        if(id==null || id.getPath().isEmpty()) return false;
        var access=p.server.registryAccess();
        return switch(type) {
            case "STRUCTURE" -> tag?access.registryOrThrow(Registries.STRUCTURE).getTag(TagKey.create(Registries.STRUCTURE,id)).isPresent()
                :access.registryOrThrow(Registries.STRUCTURE).containsKey(id);
            case "BIOME" -> tag?access.registryOrThrow(Registries.BIOME).getTag(TagKey.create(Registries.BIOME,id)).isPresent()
                :access.registryOrThrow(Registries.BIOME).containsKey(id);
            default -> false;
        };
    }
}
