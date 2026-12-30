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
    // Clientbound panel kinds include multipart responses such as "ponderKnownPart".
    private static final int MAX_PANEL_KIND=32;
    // Journal pages include objective labels for up to six separate profiles.
    private static final int MAX_PANEL=192_000;
    public record ToClient(String kind, int entity, String data) implements CustomPacketPayload {
        static final Type<ToClient> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(QiyingNpc.MOD_ID,"panel"));
        static final StreamCodec<RegistryFriendlyByteBuf, ToClient> CODEC = StreamCodec.of(
            (b,v) -> { b.writeUtf(v.kind,MAX_PANEL_KIND); b.writeVarInt(v.entity); b.writeUtf(v.data,MAX_PANEL); },
            b -> new ToClient(b.readUtf(MAX_PANEL_KIND),b.readVarInt(),b.readUtf(MAX_PANEL)));
        @Override public Type<ToClient> type() { return TYPE; }
    }
    public record ToServer(String kind, int entity, UUID uuid, int number, String data) implements CustomPacketPayload {
        static final Type<ToServer> TYPE = new Type<>(QiyingNpc.id("action"));
        static final StreamCodec<RegistryFriendlyByteBuf, ToServer> CODEC = StreamCodec.of(
            (b,v) -> { b.writeUtf(v.kind,12); b.writeVarInt(v.entity); b.writeUUID(v.uuid); b.writeVarInt(v.number); b.writeUtf(v.data,NpcConfig.MAX_JSON); },
            b -> new ToServer(b.readUtf(12),b.readVarInt(),b.readUUID(),b.readVarInt(),b.readUtf(NpcConfig.MAX_JSON)));
        @Override public Type<ToServer> type() { return TYPE; }
    }
    static final int MAX_EDITOR=4_000_000;
    public record Editor(UUID uuid,UUID profile,int revision,int catalog,boolean allowConsole,NpcConfig config,Map<String,String> names,List<QuestCatalog.Chapter> chapters,Map<String,Integer> categories) {}
    record Draft(int catalog,NpcConfig config,List<QuestCatalog.Chapter> chapters,Map<String,Integer> categories) {}
    record Saved(int npc,int catalog,int entity,UUID uuid) {}
    private record Base(UUID id,int revision,int catalog,String npc,Map<String,String> keys) {
        static Base capture(CustomNpc npc,NpcWorld world) {
            var keys=new HashMap<String,String>();
            for(var q:world.tasks.list()) keys.put(q.id,q.progressKey);
            return new Base(npc.getUUID(),world.revision(npc),world.tasks.revision,NpcConfig.JSON.toJson(world.editorCopy(npc)),keys);
        }
        boolean matchesAfterCatalogChange(CustomNpc target,NpcWorld world) {
            var before=NpcConfig.parse(npc);
            if(before==null) return false;
            NpcEdits.rebase(before,keys,world.tasks);
            return NpcConfig.JSON.toJson(before).equals(NpcConfig.JSON.toJson(world.editorCopy(target)));
        }
    }
    private static final Map<ServerPlayer,Base> bases=new WeakHashMap<>();
    private record Upload(UUID id,int revision,StringBuilder data) {}
    private static final Map<ServerPlayer,Upload> uploads=new WeakHashMap<>();
    static void chunks(String json,int size,Consumer<String> output) {
        for(int i=0;i<json.length();) {
            int end=Math.min(i+size,json.length());
            if(end<json.length() && Character.isHighSurrogate(json.charAt(end-1))) end--;
            output.accept(json.substring(i,end));
            i=end;
        }
    }
    public record Scene(UUID uuid, String name, String title, String text, int token, List<String> options, boolean leave, int personalFavor, int factionFavor, String sound, boolean facePlayer) {}
    record JournalEntry(UUID profile, int revision, String npc, NpcConfig.Quest quest, QuestLogic.Snapshot progress, Map<String,String> names) {}
    record Journal(boolean done, int page, int pages, List<JournalEntry> entries, String status, String statusTitle, String filter, List<QuestCatalog.ChapterRow> chapters,String tracked) {}
    static final UUID EMPTY = new UUID(0,0);
    private static final int PAGE_SIZE = 6;
    // Command lists are only needed in the editor, never in a player journal.
    private static final com.google.gson.Gson JOURNAL_JSON=new com.google.gson.GsonBuilder()
        .addSerializationExclusionStrategy(new com.google.gson.ExclusionStrategy() {
            public boolean shouldSkipField(com.google.gson.FieldAttributes f) {
                return f.getDeclaringClass()==NpcConfig.Quest.class && (f.getName().equals("commands") || f.getName().equals("console"));
            }
            public boolean shouldSkipClass(Class<?> type) {return false;}
        }).create();
    private record Session(UUID npc, int revision, int catalog, String node, int token, long expires, List<Integer> choices) {}
    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();
    public static Consumer<ToClient> client = ignored -> {};
    static Consumer<BlockDisguises.Update> disguises = ignored -> {};
    static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("16");
        r.playToClient(BlockDisguises.Update.TYPE, BlockDisguises.Update.CODEC,
            (msg, ctx) -> disguises.accept(msg));
        r.playToClient(ToClient.TYPE, ToClient.CODEC, (msg, ctx) -> client.accept(msg));
        r.playToServer(ToServer.TYPE, ToServer.CODEC, (msg, ctx) -> { if (ctx.player() instanceof ServerPlayer p) receive(p,msg); });
    }
    static InteractionResult openEditor(ServerPlayer p, CustomNpc npc) {return openEditor(p,npc,false);}
    static InteractionResult openEditor(ServerPlayer p, CustomNpc npc,boolean remote) {
        if (!QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var world = NpcWorld.of(p.server);
        sessions.remove(p);
        String json=editorJson(p,world,npc);
        if(json.length()>MAX_EDITOR) {notify(p,"qiying.too_large");return InteractionResult.FAIL;}
        NpcDirectory.bind(p,npc,remote);
        bases.put(p,Base.capture(npc,world));
        chunks(json,MAX_PANEL,part->PacketDistributor.sendToPlayer(p,new ToClient("editPart",npc.getId(),part)));
        PacketDistributor.sendToPlayer(p,new ToClient("edit",npc.getId(),""));
        return InteractionResult.CONSUME;
    }
    private static String editorJson(ServerPlayer p,NpcWorld world,CustomNpc npc) {
        var c=world.editorCopy(npc);
        c.quests=world.tasks.list();
        var names=new HashMap<String,String>();
        for(var q:c.quests) describe(world,q,names);
        return NpcConfig.JSON.toJson(new Editor(npc.getUUID(),npc.profile(),world.revision(npc),world.tasks.revision,NpcActions.mayConfigureConsole(p),c,names,world.tasks.chapters(),world.tasks.categories()));
    }
    static InteractionResult start(ServerPlayer p, CustomNpc npc) {
        if(!npc.visibleTo(p) || !npc.isAlive() || p.isSpectator() || !npc.config.hasDialogue()) return InteractionResult.PASS;
        var logic=QuestEvents.book(p,npc.profile(),npc.config);
        QuestEvents.checkDeadlines(p);
        var visit=QuestEvents.conversation(p,npc.profile());
        var opening=logic.dialogue(npc.config.opening,visit,o->available(p,npc,logic,o));
        if(opening==null) return InteractionResult.PASS;
        if(npc.isHostile(p)) {notify(p,"qiying.hostile");return InteractionResult.FAIL;}
        QuestEvents.visit(p,visit);
        present(p,npc,logic,opening);
        return InteractionResult.SUCCESS;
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
        for(int i=0;i<r.size();i++) if(!RewardItems.valid(p.registryAccess(),r.entry(i).item)) return false;
        return r.advancement.isBlank() || p.server.getAdvancements().get(ResourceLocation.parse(r.advancement))!=null;
    }
    static boolean fits(NpcConfig c) {
        String json=NpcConfig.JSON.toJson(c);
        return json.length()<=NpcConfig.MAX_JSON-256 && modifiedUtfLength(json)<=64000;
    }
    static String validate(ServerPlayer p,UUID current,NpcConfig c,List<QuestCatalog.Chapter> chapters) {
        var world=NpcWorld.of(p.server);
        boolean allowConsole=NpcActions.mayConfigureConsole(p);
        if(!allowConsole && (NpcActions.hasConsole(c) || NpcActions.hasConsole(world.lookup(current)))) return "qiying.console_permission";
        if(!RewardItems.validInventory(p.registryAccess(),c)) return "qiying.bad_inventory";
        for(var stat:c.attributes) {
            var key=ResourceLocation.tryParse(stat.id);
            if(key==null || !net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.containsKey(key)) return "qiying.bad_attribute";
        }
        if(!c.openingQuest.isEmpty() && c.quest(c.openingQuest)==null) return "qiying.bad_quest";
        var keys=new HashSet<String>();
        var bindings=new HashSet<String>();
        if(!QuestCatalog.validDependencies(c.quests,chapters)) return "qiying.dependency";
        var q = new HashSet<String>(); var d = new HashSet<String>(); var opts=new HashSet<String>();
        for (var it : c.quests) {
            if (it.id.isBlank() || !q.add(it.id)) return "qiying.bad_quest";
            if(!keys.add(it.progressKey) || world.tasks.retired(it.progressKey) || (world.tasks.byKey(it.progressKey)==null &&
                !it.progressKey.matches("global:[a-f0-9-]{36}"))) return "qiying.bad_quest";
            var previous=world.tasks.byKey(it.progressKey);
            if(!it.recipient.isEmpty()) {
                var profile=UUID.fromString(it.recipient);
                if(!world.selectable(profile) && (previous==null || !it.recipient.equals(previous.recipient) || !it.option.equals(previous.option)))
                    return "qiying.delivery";
                var recipient=profile.equals(current)?c:world.lookup(profile);
                if(recipient==null) return "qiying.delivery";
                if(!it.option.isEmpty()) {
                    var target=QuestCatalog.option(recipient,it.option);
                    var existing=world.tasks.byKey(it.progressKey);
                    String expected=existing!=null && recipient!=c?existing.id:it.id;
                    if(target==null || !bindings.add(it.recipient+":"+it.option) ||
                        !(target.action.equals("NONE") || target.action.equals("COMPLETE") && target.quest.equals(expected)))
                        return "qiying.delivery";
                }
            } else if(!it.option.isEmpty()) return "qiying.delivery";
            if(previous!=null && NpcConfig.JSON.toJson(previous).equals(NpcConfig.JSON.toJson(it))) continue;
            if(!allowConsole && (Boolean.TRUE.equals(it.console) || previous!=null && Boolean.TRUE.equals(previous.console))) return "qiying.console_permission";
            if(!NpcActions.valid(it.commands)) return "qiying.bad_command";
            // Each global task is persisted in its own NBT string.
            if(modifiedUtfLength(NpcConfig.JSON.toJson(it))>64000) return "qiying.too_large";
            if(!validReward(p,it.reward)) return "qiying.bad_reward";
            var goals=new HashSet<String>();
            for(var goal:it.goals) {
                if(!QuestEvents.valid(p,goal) || !goals.add(goal.key())) return "qiying.bad_goal";
                if(goal.type.equals("TALK") && !world.selectable(UUID.fromString(goal.target))
                    && (previous==null || previous.goals.stream().noneMatch(g->g.key().equals(goal.key())))) return "qiying.bad_goal";
            }
        }
        for (var it : c.dialogue) if (it.id.isBlank() || !d.add(it.id)) return "qiying.bad_node";
        if (!c.dialogue.isEmpty() && !d.contains(c.opening)) return "qiying.bad_node";
        for (var it : c.dialogue) {
            if(!validLine(it,q)) return "qiying.bad_quest";
            for (var option : it.options) {
                if (!opts.add(option.id) || !option.next.isBlank() && !d.contains(option.next)) return "qiying.bad_node";
                if (!validLine(option,q) || !option.validTasks(q)) return "qiying.bad_quest";
                if (!validReward(p,option.reward)) return "qiying.bad_reward";
                if (option.teleport!=null && QuestEvents.destination(p,option.teleport)==null) return "qiying.bad_position";
                if (!NpcActions.valid(option.commands)) return "qiying.bad_command";
            }
        }
        return null;
    }
    private static void receive(ServerPlayer p, ToServer msg) {
        if(msg.kind.equals("ponderAck")) {PonderPlayback.receipt(p,msg);return;}
        if(msg.kind.equals("ponderKnown")) {PonderPlayback.known(p);return;}
        if (!p.isAlive()) return;
        if(msg.kind.startsWith("copy")) {CopyTool.receive(p,msg);return;}
        if(msg.kind.equals("guide")) {GuideTool.receive(p,msg);return;}
        if(msg.kind.equals("ponder")) {PonderTool.receive(p,msg);return;}
        if(msg.kind.equals("mobile")) {
            if(!QiyingNpc.requireOperator(p) || !BlockRef.create()) return;
            var hit=BlockRef.pick(p);
            if(hit==null || !msg.uuid.equals(hit.ref().entity()) || !Long.toString(hit.ref().pos()).equals(msg.data)) {
                p.displayClientMessage(Component.translatable("qiying.status.block_moved_aim_again"),true);return;
            }
            var held=msg.number()==0?p.getMainHandItem():p.getOffhandItem();
            if(held.is(QiyingNpc.PONDER.get())) PonderTool.open(p,hit);
            else if(held.is(QiyingNpc.GUIDE.get())) GuideTool.mobile(p,hit);
            return;
        }
        if(msg.kind.equals("disguise")) {DisguiseTool.receive(p,msg);return;}
        if (msg.kind.equals("input")) {QuestBlocks.input(p,msg);return;}
        switch(msg.kind) {
            case "journal","journalTick","track","abandon","claim","option" -> QuestEvents.checkDeadlines(p);
        }
        if (msg.kind.equals("journal") || msg.kind.equals("journalTick")) {
            journal(p,msg.number==2,msg.entity,msg.data,"","",msg.kind);return;
        }
        if (msg.kind.equals("claim") || msg.kind.equals("abandon") || msg.kind.equals("track")) { journalAction(p,msg); return; }
        if(msg.kind.equals("route") || msg.kind.equals("routeClose")) {
            RouteTool.receive(p,msg);return;
        }
        if(msg.kind.equals("directory") || msg.kind.equals("goto") || msg.kind.equals("remote")) {
            NpcDirectory.receive(p,msg);return;
        }
        boolean manage=Set.of("targets","save","beginSave","moreSave","delete","reset").contains(msg.kind);
        CustomNpc npc=manage?NpcDirectory.remoteTarget(p,msg):null;
        if(npc==null && p.serverLevel().getEntity(msg.entity) instanceof CustomNpc local && local.getUUID().equals(msg.uuid)
            && local.visibleTo(p) && local.isAlive() && p.distanceToSqr(local)<=64) npc=local;
        if(npc==null) {
            if(!msg.kind.equals("leave") && !msg.kind.equals("option"))
                PacketDistributor.sendToPlayer(p,new ToClient("rejected",msg.entity,NpcConfig.JSON.toJson("qiying.out_of_reach")));
            return;
        }
        if (manage) {
            if (!QiyingNpc.canManage(p)) { reject(p,npc,"qiying.no_permission");return; }
            var world = NpcWorld.of(p.server);
            if (msg.kind.equals("targets")) {
                if(msg.data.equals("TALK")) send(p,"people",npc,world.targets(p));
                else if(msg.data.startsWith("options:")) {
                    try {
                        String[] parts=msg.data.substring(8).split(":",2);
                        var id=UUID.fromString(parts[0]);
                        var recipient=world.selectable(id)?world.lookup(id):null;
                        var task=parts.length==2?world.tasks.byKey(parts[1]):null;
                        send(p,"options",npc,QuestCatalog.options(recipient,task==null?"":task.id));
                    }
                    catch(IllegalArgumentException bad) {reject(p,npc,"qiying.delivery");}
                } else if(msg.data.equals("ADVANCEMENT")) {
                    var rows=p.server.getAdvancements().getAllAdvancements().stream()
                        .filter(a->a.value().display().isPresent()).map(a->a.id()+" · "+a.value().display().get().getTitle().getString()).sorted().toList();
                    send(p,"advancements",npc,rows);
                } else send(p,"structures",npc,p.server.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                    .keySet().stream().map(Object::toString).sorted().toList());
                return;
            }
            var base=bases.get(p);
            boolean staleProfile=world.revision(npc)!=msg.number;
            if(staleProfile && (msg.kind.equals("reset") || msg.kind.equals("delete") || base==null
                || !base.id.equals(msg.uuid) || base.revision!=msg.number || base.catalog==world.tasks.revision)) {
                reject(p,npc,"qiying.stale");return;
            }
            if(msg.kind.equals("reset")) {
                if(!npc.isRouteSource() && npc.resetHome((net.minecraft.server.level.ServerLevel)npc.level())) send(p,"reset",npc,"");
                else reject(p,npc,"qiying.reset_blocked");
                return;
            }
            if(msg.kind.equals("beginSave")) {uploads.put(p,new Upload(msg.uuid,msg.number,new StringBuilder(msg.data)));return;}
            if(msg.kind.equals("moreSave")) {
                var upload=uploads.get(p);
                if(upload==null || !upload.id.equals(msg.uuid) || upload.revision!=msg.number ||
                    upload.data.length()+msg.data.length()>MAX_EDITOR) {
                    uploads.remove(p);reject(p,npc,"qiying.too_large");return;
                }
                upload.data.append(msg.data); return;
            }
            var source=RouteActors.source(npc);
            if(source==null) {reject(p,npc,"qiying.route_origin");return;}
            if(msg.kind.equals("delete")) {
                world.delete(source); send(p,"deleted",npc,""); return;
            }
            var upload=uploads.remove(p);
            if(upload==null || !upload.id.equals(msg.uuid) || upload.revision!=msg.number) {reject(p,npc,"qiying.stale");return;}
            NpcConfig config;
            List<NpcConfig.Quest> tasks;
            List<QuestCatalog.Chapter> chapters;
            Map<String,Integer> categories;
            boolean localOnly,refresh;
            try {
                var draft=NpcConfig.JSON.fromJson(upload.data.toString(),Draft.class);
                localOnly=draft.chapters()==null && draft.categories()==null;
                refresh=draft.catalog()!=world.tasks.revision;
                config=draft.config();
                if(refresh && (!localOnly || base==null || !base.id.equals(msg.uuid) || base.catalog!=draft.catalog()
                    || base.revision!=msg.number || staleProfile && !base.matchesAfterCatalogChange(npc,world)) || staleProfile && !refresh) {
                    reject(p,npc,"qiying.stale");return;
                }
                if(localOnly) {
                    tasks=world.tasks.list();chapters=world.tasks.chapters();categories=world.tasks.categories();
                    if(refresh) NpcEdits.rebase(config,base.keys,world.tasks);
                } else {
                    chapters=draft.chapters();chapters.forEach(QuestCatalog.Chapter::clean);
                    tasks=config.quests;tasks.forEach(NpcConfig.Quest::clean);
                    categories=draft.categories();
                    if(!QuestCatalog.validCategories(categories,tasks)) {reject(p,npc,"qiying.category");return;}
                }
                config.quests=new ArrayList<>();
                config.clean();
                if(!fits(config)) {reject(p,npc,"qiying.too_large");return;}
                config.quests=tasks;
                String error=validate(p,npc.profile(),config,chapters);
                if(error==null) error=config.route.validate(config,(net.minecraft.server.level.ServerLevel)npc.level());
                if(error!=null) {reject(p,npc,error);return;}
                config.quests=new ArrayList<>();
            } catch(RuntimeException | StackOverflowError bad) {reject(p,npc,"qiying.bad_quest");return;}
            if(localOnly) world.update(source,config);
            else {
                String error=world.install(source,config,tasks,chapters,categories);
                if(error!=null) {reject(p,npc,error);return;}
            }
            // Removing the currently edited route retires the clicked personal actor.
            // Continue the same editor session on its now-shared source.
            var current=npc.isRemoved() && !source.isRemoved()?source:npc;
            if(current!=npc) NpcDirectory.bind(p,current,true);
            bases.put(p,Base.capture(current,world));
            if(refresh) {
                chunks(editorJson(p,world,current),MAX_PANEL,part->PacketDistributor.sendToPlayer(p,new ToClient("editPart",current.getId(),part)));
                PacketDistributor.sendToPlayer(p,new ToClient("editRefresh",npc.getId(),Integer.toString(current.getId())));
            } else send(p,"saved",npc,new Saved(world.revision(current),world.tasks.revision,current.getId(),current.getUUID()));
            notify(p,"qiying.saved");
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
            if(!logic.visible(node) || !logic.visible(o) || !available(p,npc,logic,o)) { show(p,npc,npc.config.opening); return; }
            choose(p,npc,node,o);
        }
    }
    static int modifiedUtfLength(String s) {
        int bytes = 0;
        for (int i=0; i<s.length(); i++) { char c=s.charAt(i); bytes += c>2047 ? 3 : c==0 || c>127 ? 2 : 1; }
        return bytes;
    }
    static net.minecraft.nbt.CompoundTag playerData(ServerPlayer p) {
        var root = p.getPersistentData();
        if (!root.contains("PlayerPersisted")) root.put("PlayerPersisted", new net.minecraft.nbt.CompoundTag());
        return root.getCompound("PlayerPersisted");
    }
    static net.minecraft.nbt.CompoundTag bucket(ServerPlayer p, String key) {
        var root = playerData(p);
        if (!root.contains(key)) root.put(key,new net.minecraft.nbt.CompoundTag());
        return root.getCompound(key);
    }
    static void resetView(ServerPlayer p) {
        sessions.remove(p);
        PacketDistributor.sendToPlayer(p,new ToClient("questReset",0,""));
    }
    static boolean talking(ServerPlayer p,CustomNpc npc) {
        var s=sessions.get(p);
        return npc.visibleTo(p) && s!=null && s.npc.equals(npc.getUUID()) && s.revision==npc.revision && s.catalog==NpcWorld.of(p.server).tasks.revision && !p.hasDisconnected()
            && p.isAlive() && p.level()==npc.level() && p.distanceToSqr(npc)<=64
            && s.expires>=p.serverLevel().getGameTime() && !npc.isHostile(p);
    }
    private static boolean available(ServerPlayer p,CustomNpc npc,QuestLogic logic,NpcConfig.Option o) {
        var tasks=NpcWorld.of(p.server).tasks;
        var bound=tasks.bound(npc.profile(),o.id);
        if(bound!=null) return logic.state(bound)==1 && logic.inspect(bound).ready();
        if(o.action.equals("ACCEPT")) return !logic.offers(o).isEmpty();
        if(!o.action.equals("COMPLETE")) return true;
        var q=tasks.get(o.quest);
        return q!=null && q.canSubmit(npc.profile().toString(),o.id);
    }
    private static void show(ServerPlayer p, CustomNpc npc, String id) {
        var logic=QuestEvents.book(p,npc.profile(),npc.config);
        var next=logic.dialogue(id,null,o->available(p,npc,logic,o));
        if(next==null) {send(p,"close",npc,"");return;}
        present(p,npc,logic,next);
    }
    private static void present(ServerPlayer p,CustomNpc npc,QuestLogic logic,QuestLogic.Dialogue dialogue) {
        var n=dialogue.node();
        var choices=dialogue.choices();
        play(npc,n.motion);
        int token = p.getRandom().nextInt();
        sessions.put(p,new Session(npc.getUUID(),npc.revision,NpcWorld.of(p.server).tasks.revision,n.id,token,p.serverLevel().getGameTime()+20*600,choices));
        npc.beginTalk(p);
        String playerName=p.getGameProfile().getName();
        send(p,"scene",npc,new Scene(npc.getUUID(),npc.config.name,npc.config.title,NpcText.dialogue(n.text,playerName),token,
            choices.stream().map(i->NpcText.dialogue(n.options.get(i).label,playerName)).toList(),choices.isEmpty() || n.leave,
            logic.personalFavor(),logic.factionFavor(),n.sound,npc.config.facePlayer));
    }
    static void play(CustomNpc npc,String motions) {
        if(motions.isBlank() || npc.isRouteSource()) return;
        sendMotion(npc,new ToClient("motion",npc.getId(),motions));
    }
    record Strike(String clip,int interval) {}
    static void attack(CustomNpc npc,int interval) {
        String clip=npc.config.attackClip();
        if(clip.isBlank() || npc.config.appearance.equals("vanilla") || npc.isRouteSource()) return;
        sendMotion(npc,new ToClient("attack",npc.getId(),NpcConfig.JSON.toJson(new Strike(clip,interval))));
    }
    private static void sendMotion(CustomNpc npc,ToClient msg) {
        if(npc.owner()==null) PacketDistributor.sendToPlayersTrackingEntity(npc,msg);
        else if(npc.level().getPlayerByUUID(npc.owner()) instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p,msg);
    }
    static void describe(NpcWorld world,NpcConfig.Quest q,Map<String,String> names) {
        describe(world,q,names,null);
    }
    static void describe(NpcWorld world,NpcConfig.Quest q,Map<String,String> names,ServerPlayer viewer) {
        for(var g:q.goals) {
            if(g.type.equals("TALK")) {
                var id=UUID.fromString(g.target);
                targetName(world,id,names);
                if(viewer!=null) names.put("range:"+g.target,world.range(viewer,id).location());
            } else if(g.type.equals("QUEST")) {
                var required=world.tasks.get(g.target);
                if(required!=null) names.put("quest:"+g.target,required.title);
            }
        }
        if(!q.recipient.isEmpty()) {
            var id=UUID.fromString(q.recipient);
            targetName(world,id,names);
            var c=world.lookup(id);
            var option=QuestCatalog.option(c,q.option);
            if(option!=null) names.put(q.option,option.label);
        }
    }
    private static void targetName(NpcWorld world,UUID id,Map<String,String> names) {
        var c=world.lookup(id);
        String name=c==null?"NPC":NpcText.plain(c.name);
        names.put(id.toString(),name);
        if(!world.selectable(id)) names.put("missing:"+id,"1");
    }
    private static void journal(ServerPlayer p,boolean done,int requested,String requestedFilter,String message,String statusTitle,String kind) {
        var states=bucket(p,"QiyingQuest"); var world=NpcWorld.of(p.server);
        String filter=world.tasks.filter(requestedFilter);
        List<JournalEntry> all=new ArrayList<>();
        for(String key:new TreeSet<>(states.getAllKeys())) {
            int raw=states.getInt(key);
            if(done?(!QuestLogic.completed(raw) || QuestLogic.active(raw)):!QuestLogic.active(raw)) continue;
            var q=world.tasks.byKey(key); if(q==null || !filter.equals(QuestCatalog.ALL) && !filter.equals(q.chapter)) continue;
            UUID id=QuestCatalog.issuer(bucket(p,"QiyingIssuers"),q);
            var c=world.lookup(id); if(c==null) continue;
            all.add(new JournalEntry(id,world.tasks.revision,NpcText.plain(c.name),q,null,null));
        }
        int pages=Math.max(1,(all.size()+PAGE_SIZE-1)/PAGE_SIZE),page=Math.clamp(requested,0,pages-1);
        List<JournalEntry> entries=new ArrayList<>();
        for(var entry:all.subList(page*PAGE_SIZE,Math.min(all.size(),(page+1)*PAGE_SIZE))) {
            var q=entry.quest;
            var names=new HashMap<String,String>();
            describe(world,q,names,done?null:p);
            if(!q.option.isBlank() && names.containsKey(q.option))
                names.put(q.option,NpcText.dialogue(names.get(q.option),p.getGameProfile().getName()));
            var snapshot=QuestEvents.book(p,entry.profile,world.lookup(entry.profile)).inspect(q);
            entries.add(new JournalEntry(entry.profile,entry.revision,entry.npc,q,snapshot,names));
        }
        var json=JOURNAL_JSON.toJson(new Journal(done,page,pages,entries,message,statusTitle,filter,world.tasks.summary(states),QuestTracker.tracked(p)));
        if(json.length()>MAX_PANEL) {
            chunks(json,MAX_PANEL,part->PacketDistributor.sendToPlayer(p,new ToClient("journalPart",0,part)));
            json="";
        }
        PacketDistributor.sendToPlayer(p,new ToClient(kind,0,json));
    }
    private static void journalAction(ServerPlayer p,ToServer msg) {
        // Both identifiers are normalized keys. Only the first chooses an action target.
        String[] parts=msg.data.split(":",2);
        String filter=parts.length>1?parts[1]:QuestCatalog.ALL;
        var world=NpcWorld.of(p.server); var c=world.lookup(msg.uuid);
        var q=c==null?null:world.tasks.get(parts[0]);
        String message;
        if(q==null || world.tasks.revision!=msg.number || !msg.uuid.equals(QuestCatalog.issuer(bucket(p,"QiyingIssuers"),q))
            || !QuestLogic.active(bucket(p,"QiyingQuest").getInt(q.progressKey))) message="qiying.status.quest_changed_please_confirm_again";
        else if(msg.kind.equals("track")) {
            boolean track=!q.progressKey.equals(QuestTracker.tracked(p));
            QuestTracker.track(p,track?q:null);
            message=track?"qiying.status.tracking_quest":"qiying.status.tracking_stopped";
        }
        else if(msg.kind.equals("abandon")) {
            if(p.isSpectator()) message="qiying.status.spectators_cannot_abandon_quests";
            else if(QuestEvents.book(p,msg.uuid,c).abandon(q)) {
                QuestBlocks.sync(p);
                QuestTracker.sync(p);
                message="qiying.status.abandoned_quest";
            } else message="qiying.status.quest_changed_please_confirm_again";
        }
        else if(q.npcOnly || !q.recipient.isEmpty()) message="qiying.status.turn_in_to_the_designated_npc";
        else if(!QuestEvents.submit(p,QuestEvents.book(p,msg.uuid,c),q)) message="qiying.status.some_goals_remain_incomplete";
        else {
            finishQuest(p,msg.uuid,c,q); message="qiying.status.claimed_quest";
            p.displayClientMessage(Component.translatable("qiying.completed",q.title),false);
        }
        if(!p.hasDisconnected()) journal(p,false,msg.entity,filter,message,q==null?"":q.title,"journal");
    }
    private static void finishQuest(ServerPlayer p,UUID profile,NpcConfig config,NpcConfig.Quest q) {
        reward(p,profile,config,q.reward);
        QuestEvents.followUp(p,q);
        NpcActions.run(p,q.commands,q.console);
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
        var tasks=NpcWorld.of(p.server).tasks;
        var bound=tasks.bound(npc.profile(),o.id);
        if (bound!=null || !o.action.equals("NONE")) {
            var logic=QuestEvents.book(p,npc.profile(),npc.config);
            if(bound==null && o.action.equals("ACCEPT")) {
                if(!QuestEvents.acceptAll(p,logic,logic.offers(o))) {show(p,npc,n.id);return;}
            } else {
                var q=bound!=null?bound:tasks.get(o.quest);
                if(q==null) { show(p,npc,npc.config.opening); return; }
                if(!q.canSubmit(npc.profile().toString(),o.id) || !QuestEvents.submit(p,logic,q)) {
                    notify(p,logic.state(q)==1?"qiying.requirements":"qiying.not_accepted"); show(p,npc,n.id); return;
                }
                finishQuest(p,npc.profile(),npc.config,q);
                p.displayClientMessage(Component.translatable("qiying.completed",q.title),false);
            }
        }
        play(npc,o.motion);
        if(!o.sound.isBlank()) send(p,"sound",npc,o.sound);
        if (!claimed.getBoolean(key) && r.hasReward()) {
            claimed.putBoolean(key,true); reward(p,npc,r);
        }
        if(effects && (!o.commands.isBlank() || destination!=null)) {
            if(!o.repeat) claimed.putBoolean("effects:"+key,true);
            NpcActions.run(p,o.commands,o.console);
            if(destination!=null && p.isAlive()) {
                var t=o.teleport;
                p.teleportTo(destination,t.x,t.y,t.z,p.getYRot(),p.getXRot());
            }
        }
        if(p.hasDisconnected()) return;
        if(!p.isAlive() || !npc.isAlive() || p.level()!=npc.level() || p.distanceToSqr(npc)>64) {
            send(p,"close",npc,""); return;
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
        RewardItems.give(p,r);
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
