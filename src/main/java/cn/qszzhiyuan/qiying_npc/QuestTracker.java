package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** One stable quest key per character. Only publish changed progress to its owner. */
final class QuestTracker {
    static final String KEY="QiyingTrackedQuest";
    record Board(String chapter,String title,int color,List<NpcConfig.Goal> goals,List<Integer> counts,List<Integer> elapsed,
                 Map<String,String> names,boolean ready,String recipient) {}
    record Plaque(String event,String title) {}
    private static final Map<ServerPlayer,Board> last=new WeakHashMap<>();
    static String tracked(ServerPlayer p) {return NpcNetwork.playerData(p).getString(KEY);}
    static void track(ServerPlayer p,NpcConfig.Quest task) {
        var data=NpcNetwork.playerData(p);
        if(task==null) data.remove(KEY);else data.putString(KEY,task.progressKey);
        sync(p);
    }
    static void accept(ServerPlayer p,List<NpcConfig.Quest> accepted) {
        track(p,accepted.getLast());
        for(var q:accepted) if(q.startPlaque) plaque(p,"接取任务",q.title);
    }
    static void complete(ServerPlayer p,NpcConfig.Quest q,boolean replay) {
        sync(p);
        if(q.finishPlaque) plaque(p,"完成任务",q.title);
        var catalog=NpcWorld.of(p.server).tasks;
        var ch=catalog.chapter(q.chapter);
        if(!replay && ch!=null && ch.plaque && catalog.chapterDone(ch.id,NpcNetwork.bucket(p,"QiyingQuest"))) plaque(p,"章节完成",ch.title);
    }
    private static void plaque(ServerPlayer p,String event,String title) {
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("plaque",0,NpcConfig.JSON.toJson(new Plaque(event,title))));
    }
    private static void clear(ServerPlayer p) {
        GuideTool.sync(p,null,List.of());
        if(!last.containsKey(p) || last.get(p)!=null) {
            last.put(p,null);
            PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("tracking",0,""));
        }
    }
    static void sync(ServerPlayer p) {
        String key=tracked(p);
        var world=NpcWorld.of(p.server);
        var q=world.tasks.byKey(key);
        if(q==null || !QuestLogic.active(NpcNetwork.bucket(p,"QiyingQuest").getInt(key))) {
            if(!key.isEmpty()) NpcNetwork.playerData(p).remove(KEY);
            clear(p);
            return;
        }
        var id=QuestCatalog.issuer(NpcNetwork.bucket(p,"QiyingIssuers"),q);
        var config=world.lookup(id);
        if(config==null) {clear(p);return;}
        var snapshot=QuestEvents.book(p,id,config).inspect(q);
        GuideTool.sync(p,q,snapshot.counts());
        var ch=world.tasks.chapter(q.chapter);
        var names=new HashMap<String,String>();
        NpcNetwork.describe(world,q,names,p);
        var board=new Board(ch==null?"未分章":ch.title,q.title,world.tasks.marker(q),q.goals,snapshot.counts(),snapshot.elapsed(),names,snapshot.ready(),
            !q.recipient.isEmpty()?names.getOrDefault(q.recipient,"指定 NPC"):q.npcOnly?"NPC":"任务日志");
        if(!board.equals(last.put(p,board))) PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("tracking",0,NpcConfig.JSON.toJson(board)));
    }
}
