package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.nbt.*;

/** One catalogue per world. Task names are editable, player progress keys never change. */
final class QuestCatalog {
    private final Map<String,NpcConfig.Quest> ids=new LinkedHashMap<>(), keys=new HashMap<>(), handIns=new HashMap<>();
    int revision;
    NpcConfig.Quest get(String id) {return ids.get(id);}
    NpcConfig.Quest byKey(String key) {return keys.get(key);}
    NpcConfig.Quest bound(UUID profile,String option) {return handIns.get(profile+":"+option);}
    List<NpcConfig.Quest> list() {return List.copyOf(ids.values());}
    private void add(NpcConfig.Quest q) {
        ids.put(q.id,q);keys.put(q.progressKey,q);
        if(!q.option.isEmpty()) handIns.put(q.recipient+":"+q.option,q);
    }
    void replace(List<NpcConfig.Quest> tasks) {
        ids.clear();keys.clear();handIns.clear();
        tasks.forEach(this::add);
        revision++;
    }
    void save(CompoundTag root) {
        var tasks=new ListTag();
        ids.values().forEach(q->tasks.add(StringTag.valueOf(NpcConfig.JSON.toJson(q))));
        root.put("QuestCatalog",tasks);
        root.putInt("QuestRevision",revision);
    }
    void load(CompoundTag root) {
        revision=root.getInt("QuestRevision");
        for(var row:root.getList("QuestCatalog",Tag.TAG_STRING)) {
            var q=NpcConfig.JSON.fromJson(row.getAsString(),NpcConfig.Quest.class);
            q.clean();add(q);
        }
    }
    boolean migrate(UUID profile,NpcConfig c) {
        if(c.quests.isEmpty()) return false;
        var rename=new HashMap<String,String>();
        for(var q:c.quests) {
            String old=q.id;
            q.progressKey=profile+":"+old;
            var existing=byKey(q.progressKey);
            if(existing!=null) q.id=existing.id;
            else {
                int n=2;
                while(ids.containsKey(q.id)) {
                    String suffix="_"+n++;
                    q.id=NpcConfig.text(old,48-suffix.length())+suffix;
                }
                add(q);
            }
            if(!old.equals(q.id)) rename.put(old,q.id);
        }
        NpcEdits.remap(c,rename);
        c.quests.clear();
        revision++;
        return true;
    }
    static UUID issuer(CompoundTag issuers,NpcConfig.Quest q) {
        if(issuers.hasUUID(q.progressKey)) return issuers.getUUID(q.progressKey);
        if(q.progressKey.indexOf(':')==36) return UUID.fromString(q.progressKey.substring(0,36));
        return null;
    }
    // Topological traversal rejects self-references, missing prerequisites and dependency cycles.
    static boolean validDependencies(List<NpcConfig.Quest> tasks) {
        var remaining=new HashMap<String,Integer>();
        var unlocks=new HashMap<String,List<String>>();
        var ready=new ArrayDeque<String>();
        for(var q:tasks) {
            int n=0;
            for(var g:q.goals) if(g.type.equals("QUEST")) {
                unlocks.computeIfAbsent(g.target,k->new ArrayList<>()).add(q.id); n++;
            }
            if(n==0) ready.add(q.id);
            remaining.put(q.id,n);
        }
        int visited=0;
        while(!ready.isEmpty()) {
            visited++;
            for(var next:unlocks.getOrDefault(ready.remove(),List.of()))
                if(remaining.merge(next,-1,Integer::sum)==0) ready.add(next);
        }
        return visited==tasks.size();
    }
    static NpcConfig.Option option(NpcConfig c,String id) {
        if(c!=null) for(var node:c.dialogue) for(var o:node.options) if(o.id.equals(id)) return o;
        return null;
    }
    static List<String> options(NpcConfig c,String task) {
        var rows=new ArrayList<String>();
        if(c!=null) for(var n:c.dialogue) for(var o:n.options)
            if(o.action.equals("NONE") || o.action.equals("COMPLETE") && o.quest.equals(task)) rows.add(o.id+" · "+n.id+" / "+o.label);
        return rows;
    }
}
