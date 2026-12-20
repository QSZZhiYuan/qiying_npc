package cn.qszzhiyuan.qiying_npc;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

public final class NpcNetwork {
    // Journal pages include objective labels for up to six separate profiles.
    private static final int MAX_PANEL=192_000;
    public record ToClient(String kind, int entity, String data) implements CustomPacketPayload {
        static final Type<ToClient> TYPE = new Type<>(QiyingNpc.id("panel"));
        static final StreamCodec<RegistryFriendlyByteBuf, ToClient> CODEC = StreamCodec.of(
            (b,v) -> { b.writeUtf(v.kind,12); b.writeVarInt(v.entity); b.writeUtf(v.data,MAX_PANEL); },
            b -> new ToClient(b.readUtf(12),b.readVarInt(),b.readUtf(MAX_PANEL)));
        @Override public Type<ToClient> type() { return TYPE; }
    }
    public record ToServer(String kind, int entity, UUID uuid, int number, String data) implements CustomPacketPayload {
        static final Type<ToServer> TYPE = new Type<>(QiyingNpc.id("action"));
        static final StreamCodec<RegistryFriendlyByteBuf, ToServer> CODEC = StreamCodec.of(
            (b,v) -> { b.writeUtf(v.kind,12); b.writeVarInt(v.entity); b.writeUUID(v.uuid); b.writeVarInt(v.number); b.writeUtf(v.data,NpcConfig.MAX_JSON); },
            b -> new ToServer(b.readUtf(12),b.readVarInt(),b.readUUID(),b.readVarInt(),b.readUtf(NpcConfig.MAX_JSON)));
        @Override public Type<ToServer> type() { return TYPE; }
    }
    public record Editor(UUID uuid, int revision, NpcConfig config) {}
    public record Scene(UUID uuid, String name, String title, String text, int token, List<String> options, boolean leave, String favor, String sound) {}
    record JournalEntry(UUID profile, int revision, String npc, NpcConfig.Quest quest, QuestLogic.Snapshot progress, Map<String,String> names) {}
    record Journal(boolean done, int page, int pages, List<JournalEntry> entries, String status) {}
    static final UUID EMPTY = new UUID(0,0);
    private static final int PAGE_SIZE = 6;
    private record Session(UUID npc, int revision, String node, int token, long expires, List<Integer> choices) {}
    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();
    public static Consumer<ToClient> client = ignored -> {};
    static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("4");
        r.playToClient(ToClient.TYPE, ToClient.CODEC, (msg, ctx) -> client.accept(msg));
        r.playToServer(ToServer.TYPE, ToServer.CODEC, (msg, ctx) -> { if (ctx.player() instanceof ServerPlayer p) receive(p,msg); });
    }
    static InteractionResult openEditor(ServerPlayer p, CustomNpc npc) {
        if (!QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var world = NpcWorld.of(p.server);
        sessions.remove(p);
        send(p, "edit", npc, new Editor(npc.getUUID(), world.revision(npc), world.editorCopy(npc)));
        return InteractionResult.CONSUME;
    }
    static void start(ServerPlayer p, CustomNpc npc) {
        if (!npc.visibleTo(p) || !npc.isAlive() || npc.isHostile(p)) { notify(p,"qiying.hostile"); return; }
        QuestEvents.visit(p,g->g.type.equals("TALK") && g.target.equals(npc.profile().toString()));
        QuestEvents.location(p);
        show(p,npc,npc.config.opening);
    }
    static void send(ServerPlayer p, String kind, CustomNpc npc, Object data) {
        String json = NpcConfig.JSON.toJson(data);
        if (json.length() <= MAX_PANEL) PacketDistributor.sendToPlayer(p,new ToClient(kind,npc.getId(),json));
        else notify(p,"qiying.too_large");
    }
    private static void notify(ServerPlayer p, String key) { p.displayClientMessage(Component.translatable(key),false); }
    private static void reject(ServerPlayer p, CustomNpc npc, String key) { send(p,"rejected",npc,key); }
    private static boolean validLine(NpcConfig.Line line,Set<String> ids) {
        return line.validGates(ids);
    }
    private static boolean validReward(ServerPlayer p,NpcConfig.Reward r) {
        return (r.item.isBlank() || !NpcConfig.stack(r.item,1).isEmpty())
            && (r.advancement.isBlank() || p.server.getAdvancements().get(ResourceLocation.parse(r.advancement))!=null);
    }
    private static String validate(ServerPlayer p,NpcConfig c) {
        var q = new HashSet<String>(); var d = new HashSet<String>(); var opts=new HashSet<String>();
        for (var it : c.quests) {
            if (it.id.isBlank() || !q.add(it.id)) return "qiying.bad_quest";
            if(!validReward(p,it.reward)) return "qiying.bad_reward";
            var goals=new HashSet<String>();
            for(var goal:it.goals) if(!QuestEvents.valid(p,goal) || !goals.add(goal.key())) return "qiying.bad_goal";
        }
        for (var it : c.dialogue) if (it.id.isBlank() || !d.add(it.id)) return "qiying.bad_node";
        if (!c.dialogue.isEmpty() && !d.contains(c.opening)) return "qiying.bad_node";
        for (var it : c.dialogue) {
            if(!validLine(it,q)) return "qiying.bad_quest";
            for (var option : it.options) {
                if (!opts.add(option.id) || !option.next.isBlank() && !d.contains(option.next)) return "qiying.bad_node";
                if (!validLine(option,q) || !option.action.equals("NONE") && !q.contains(option.quest)) return "qiying.bad_quest";
                if (!validReward(p,option.reward)) return "qiying.bad_reward";
                if (option.teleport!=null && QuestEvents.destination(p,option.teleport)==null) return "qiying.bad_position";
                if (option.commands.lines().count()>12) return "qiying.bad_command";
            }
        }
        return null;
    }
    private static void receive(ServerPlayer p, ToServer msg) {
        if (!p.isAlive()) return;
        if (msg.kind.equals("journal")) { journal(p,msg.number==2,msg.entity,""); return; }
        if (msg.kind.equals("claim")) { claim(p,msg); return; }
        if(msg.kind.equals("route") || msg.kind.equals("routeClose")) {
            RouteTool.receive(p,msg);return;
        }
        var ent = p.serverLevel().getEntity(msg.entity);
        if (!(ent instanceof CustomNpc npc) || !npc.getUUID().equals(msg.uuid) || !npc.visibleTo(p) || !npc.isAlive() || p.distanceToSqr(npc) > 64) {
            if(msg.kind.equals("save") || msg.kind.equals("delete"))
                PacketDistributor.sendToPlayer(p,new ToClient("rejected",msg.entity,NpcConfig.JSON.toJson("qiying.out_of_reach")));
            return;
        }
        if (msg.kind.equals("targets") || msg.kind.equals("save") || msg.kind.equals("delete")) {
            if (!QiyingNpc.canManage(p)) { reject(p,npc,"qiying.no_permission");return; }
            var world = NpcWorld.of(p.server);
            if (msg.kind.equals("targets")) {
                var rows=msg.data.equals("TALK")?world.targets(npc):p.server.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                    .keySet().stream().map(Object::toString).sorted().toList();
                send(p,msg.data.equals("TALK")?"people":"structures",npc,rows);
                return;
            }
            if (world.revision(npc) != msg.number) { reject(p,npc,"qiying.stale"); return; }
            var source=RouteActors.source(npc);
            if(source==null) {reject(p,npc,"qiying.route_origin");return;}
            if(msg.kind.equals("delete")) {
                world.delete(source); send(p,"deleted",npc,""); return;
            }
            var config = NpcConfig.parse(msg.data);
            if (config == null || NpcConfig.JSON.toJson(config).length() > NpcConfig.MAX_JSON - 256 || modifiedUtfLength(NpcConfig.JSON.toJson(config)) > 64_000) { reject(p,npc,"qiying.too_large"); return; }
            String error = validate(p,config);
            if (error != null) { reject(p,npc,error); return; }
            String routeError=config.route.validate(config,p.serverLevel());
            if(routeError!=null) {reject(p,npc,routeError);return;}
            world.update(source,config); send(p,"saved",npc,world.revision(npc)); notify(p,"qiying.saved");
        } else if (msg.kind.equals("option") || msg.kind.equals("leave")) {
            var s = sessions.get(p);
            if (s==null || s.token!=msg.number || !talking(p,npc)) {
                send(p,"close",npc,"");return;
            }
            if(msg.kind.equals("leave")) { sessions.remove(p); play(npc,npc.config.finale); return; }
            var node = npc.config.node(s.node);
            int index;
            try { index = Integer.parseInt(msg.data); } catch (NumberFormatException e) { return; }
            if (node == null || index < 0 || index >= s.choices.size()) return;
            sessions.remove(p);
            var logic=QuestEvents.book(p,npc.profile(),npc.config);
            var o=node.options.get(s.choices.get(index));
            if(!logic.visible(node) || !logic.visible(o)) { show(p,npc,npc.config.opening); return; }
            choose(p,npc,node,o);
        }
    }
    static int modifiedUtfLength(String s) {
        int bytes = 0;
        for (int i=0; i<s.length(); i++) { char c=s.charAt(i); bytes += c>2047 ? 3 : c==0 || c>127 ? 2 : 1; }
        return bytes;
    }
    private static net.minecraft.nbt.CompoundTag playerData(ServerPlayer p) {
        var root = p.getPersistentData();
        if (!root.contains("PlayerPersisted")) root.put("PlayerPersisted", new net.minecraft.nbt.CompoundTag());
        return root.getCompound("PlayerPersisted");
    }
    static net.minecraft.nbt.CompoundTag bucket(ServerPlayer p, String key) {
        var root = playerData(p);
        if (!root.contains(key)) root.put(key,new net.minecraft.nbt.CompoundTag());
        return root.getCompound(key);
    }
    static boolean talking(ServerPlayer p,CustomNpc npc) {
        var s=sessions.get(p);
        return npc.visibleTo(p) && s!=null && s.npc.equals(npc.getUUID()) && s.revision==npc.revision && !p.hasDisconnected()
            && p.isAlive() && p.level()==npc.level() && p.distanceToSqr(npc)<=64
            && s.expires>=p.serverLevel().getGameTime() && !npc.isHostile(p);
    }
    private static void show(ServerPlayer p, CustomNpc npc, String id) {
        var logic=QuestEvents.book(p,npc.profile(),npc.config);
        var n=logic.resolve(id);
        if(n!=null) play(npc,n.motion);
        var choices=logic.choices(n);
        int token = p.getRandom().nextInt();
        sessions.put(p,new Session(npc.getUUID(),npc.revision,n==null?"":n.id,token,p.serverLevel().getGameTime()+20*600,choices));
        npc.beginTalk(p);
        int personal = bucket(p,"QiyingFavor").getInt("npc:"+npc.profile());
        int faction = bucket(p,"QiyingFavor").getInt("faction:"+npc.config.faction);
        send(p,"scene",npc,new Scene(npc.getUUID(),npc.config.name,npc.config.title,n == null ? "…" : n.text,token,
            choices.stream().map(i->n.options.get(i).label).toList(),choices.isEmpty() || n.leave,
            Component.translatable("qiying.reputation", personal, faction).getString(),n==null?"":n.sound));
    }
    private static void play(CustomNpc npc,String motions) {
        if(!motions.isBlank()) PacketDistributor.sendToPlayersTrackingEntity(npc,new ToClient("motion",npc.getId(),motions));
    }
    private static void journal(ServerPlayer p,boolean done,int requested,String message) {
        var states=bucket(p,"QiyingQuest"); var world=NpcWorld.of(p.server);
        List<JournalEntry> all=new ArrayList<>();
        for(String key:new TreeSet<>(states.getAllKeys())) {
            if(states.getInt(key)!=(done?2:1) || key.indexOf(':')!=36) continue;
            UUID id;
            try { id=UUID.fromString(key.substring(0,36)); } catch(IllegalArgumentException e) { continue; }
            var c=world.lookup(id); if(c==null) continue;
            var q=c.quest(key.substring(37)); if(q==null) continue;
            all.add(new JournalEntry(id,world.version(id),c.name,q,null,null));
        }
        int pages=Math.max(1,(all.size()+PAGE_SIZE-1)/PAGE_SIZE),page=Math.clamp(requested,0,pages-1);
        List<JournalEntry> entries=new ArrayList<>();
        for(var entry:all.subList(page*PAGE_SIZE,Math.min(all.size(),(page+1)*PAGE_SIZE))) {
            var q=entry.quest;
            var names=new HashMap<String,String>();
            for(var g:q.goals) if(g.type.equals("TALK")) {
                try {
                    var other=world.lookup(UUID.fromString(g.target));
                    if(other!=null) names.put(g.target,other.name);
                } catch(IllegalArgumentException ignored) {}
            }
            var snapshot=QuestEvents.book(p,entry.profile,world.lookup(entry.profile)).inspect(q);
            entries.add(new JournalEntry(entry.profile,entry.revision,entry.npc,q,snapshot,names));
        }
        PacketDistributor.sendToPlayer(p,new ToClient("journal",0,NpcConfig.JSON.toJson(new Journal(done,page,pages,entries,message))));
    }
    private static void claim(ServerPlayer p,ToServer msg) {
        var world=NpcWorld.of(p.server); var c=world.lookup(msg.uuid);
        var q=c==null?null:c.quest(msg.data); var states=bucket(p,"QiyingQuest"); String key=msg.uuid+":"+msg.data;
        String message;
        if(q==null || world.version(msg.uuid)!=msg.number || states.getInt(key)!=1) message="任务已变更，请重新确认";
        else if(q.npcOnly) message="请向委托人交付";
        else if(!QuestEvents.submit(p,QuestEvents.book(p,msg.uuid,c),q)) message="尚有目标未完成";
        else {
            reward(p,msg.uuid,c,q.reward); message="已领取 · "+q.title;
            p.displayClientMessage(Component.translatable("qiying.completed",q.title),false);
        }
        journal(p,false,msg.entity,message);
    }
    private static void choose(ServerPlayer p, CustomNpc npc, NpcConfig.Node n, NpcConfig.Option o) {
        if(p.isSpectator()) { send(p,"close",npc,""); return; }
        var claimed = bucket(p,"QiyingOptions");
        String key = npc.profile() + ":" + o.id;
        var r = o.reward;
        boolean effects=o.repeat || !claimed.getBoolean("effects:"+key);
        var destination=QuestEvents.destination(p,o.teleport);
        if(effects && o.teleport!=null && destination==null) {
            notify(p,"qiying.bad_position"); show(p,npc,n.id); return;
        }
        if (!o.action.equals("NONE")) {
            var q = npc.config.quest(o.quest);
            var logic=QuestEvents.book(p,npc.profile(),npc.config);
            if(q==null) { show(p,npc,npc.config.opening); return; }
            if(o.action.equals("ACCEPT") && logic.accept(q)) {
                QuestEvents.location(p);
                p.displayClientMessage(Component.translatable("qiying.accepted", q.title),false);
            }
            if(o.action.equals("COMPLETE")) {
                if(!QuestEvents.submit(p,logic,q)) {
                    notify(p,logic.state(q)==1?"qiying.requirements":"qiying.not_accepted"); show(p,npc,n.id); return;
                }
                reward(p,npc,q.reward); p.displayClientMessage(Component.translatable("qiying.completed",q.title),false);
            }
        }
        play(npc,o.motion);
        if(!o.sound.isBlank()) send(p,"sound",npc,o.sound);
        if (!claimed.getBoolean(key) && (!r.item.isBlank() || !r.advancement.isBlank() || r.xp != 0 || r.factionFavor != 0 || r.npcFavor != 0)) {
            claimed.putBoolean(key,true); reward(p,npc,r);
        }
        if(effects && (!o.commands.isBlank() || destination!=null)) {
            if(!o.repeat) claimed.putBoolean("effects:"+key,true);
            for(String line:o.commands.lines().toList()) if(!line.isBlank()) {
                p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(2),line.strip());
            }
            if(destination!=null && p.isAlive()) {
                var t=o.teleport;
                p.teleportTo(destination,t.x,t.y,t.z,p.getYRot(),p.getXRot());
            }
            if(!p.isAlive() || !npc.isAlive() || p.level()!=npc.level() || p.distanceToSqr(npc)>64) {
                send(p,"close",npc,""); return;
            }
        }
        if (o.trade) {
            if (npc.getOffers().isEmpty()) notify(p,"qiying.no_trade");
            else if (npc.getTradingPlayer() != null && npc.getTradingPlayer() != p) notify(p,"qiying.busy");
            else {
                PlayerTrades.defer(p,npc,o.next);
                npc.setTradingPlayer(p); npc.openTradingScreen(p,npc.label(),1); return;
            }
        }
        if (!o.next.isBlank()) show(p,npc,o.next); else { play(npc,npc.config.finale); send(p,"close",npc,""); }
    }
    static void continueAfterTrade(ServerPlayer p, CustomNpc npc, String node) {
        if (!npc.visibleTo(p) || !npc.isAlive() || npc.isHostile(p)) return;
        if (node.isBlank()) play(npc,npc.config.finale); else show(p,npc,node);
    }
    private static void reward(ServerPlayer p, CustomNpc npc, NpcConfig.Reward r) { reward(p,npc.profile(),npc.config,r); }
    private static void reward(ServerPlayer p, UUID profile, NpcConfig config, NpcConfig.Reward r) {
        var stack = NpcConfig.stack(r.item,r.count);
        if (!stack.isEmpty() && !p.getInventory().add(stack)) p.drop(stack,false);
        if (r.xp > 0) p.giveExperiencePoints(r.xp);
        var id = ResourceLocation.tryParse(r.advancement);
        if (!r.advancement.isBlank() && id != null) {
            var a = p.server.getAdvancements().get(id);
            if (a != null) for (String criterion : a.value().criteria().keySet()) p.getAdvancements().award(a,criterion);
        }
        var favor = bucket(p,"QiyingFavor");
        change(favor,"npc:"+profile,r.npcFavor);
        if (!config.faction.isBlank()) change(favor,"faction:"+config.faction,r.factionFavor);
    }
    private static void change(net.minecraft.nbt.CompoundTag tag,String key,int diff) { if (diff != 0) tag.putInt(key,NpcConfig.limit(tag.getInt(key)+diff,-100_000,100_000)); }
}
