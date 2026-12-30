package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.nbt.*;

/** One catalogue per world. Task names are editable, player progress keys never change. */
final class QuestCatalog {
    private final Map<String,NpcConfig.Quest> ids=new LinkedHashMap<>(), keys=new HashMap<>(), handIns=new HashMap<>();
    static final int MAX_CHAPTERS=256;
    static final String ALL="*";
    // These reserved names predate localization and remain stable across client languages.
    static final Set<String> RESERVED_CHAPTERS=Set.of("全部章节","未分章");
    static final String UNCATEGORIZED="未分类";
    static final class Chapter {
        String id=UUID.randomUUID().toString(), title="", prerequisite="";
        boolean plaque=true;
        void clean() {
            id=NpcConfig.key(id); prerequisite=NpcConfig.key(prerequisite);
            title=NpcConfig.text(title,48).strip();
        }
    }
    private final Map<String,Integer> categories=new LinkedHashMap<>();
    QuestCatalog() {
        categories.put("主线",0xffc451);categories.put("支线",0x78d8ff);categories.put("日常",0x98df92);
    }
    Map<String,Integer> categories() {return Collections.unmodifiableMap(categories);}
    static boolean validCategories(Map<String,Integer> types,List<NpcConfig.Quest> tasks) {
        if(types==null || types.size()>128) return false;
        for(var entry:types.entrySet()) {
            var name=entry.getKey();var color=entry.getValue();
            if(name.isBlank() || name.equals(UNCATEGORIZED) || !name.equals(NpcConfig.text(name,32).strip())
                || color==null || color<0 || color>0xffffff) return false;
        }
        return tasks.stream().allMatch(q->q.category.isEmpty() || types.containsKey(q.category));
    }
    int marker(NpcConfig.Quest q) {return q.marker>=0?q.marker:categories.getOrDefault(q.category,0xffc451);}
    Chapter chapter(String id) {return chapters.get(id);}
    boolean chapterDone(String id,CompoundTag states) {
        var list=members(id);
        return chapters.containsKey(id) && !list.isEmpty() && completed(list,states)==list.size();
    }
    record ChapterRow(String id,String title,int completed,int total,String lockedBy) {}
    // Retain only stable keys, never player identities. Offline players are reconciled
    // when their own persistent data is loaded, without editing live player files.
    private final Set<String> retired=new HashSet<>();
    boolean retired(String key) {return retired.contains(key);}
    void purge(CompoundTag playerData) {
        if(retired.isEmpty()) return;
        if(retired.contains(playerData.getString(QuestTracker.KEY))) playerData.remove(QuestTracker.KEY);
        var pending=playerData.getCompound("QiyingFollowups");
        for(var key:List.copyOf(pending.getAllKeys())) if(retired.contains(key) || retired.contains(pending.getString(key))) pending.remove(key);
        for(String bucket:QuestLogic.PLAYER_BUCKETS) {
            var data=playerData.getCompound(bucket);
            for(String key:List.copyOf(data.getAllKeys())) if(retired.contains(key)) data.remove(key);
        }
    }
    private final Map<String,Chapter> chapters=new LinkedHashMap<>();
    private final Map<String,List<NpcConfig.Quest>> members=new HashMap<>();
    List<Chapter> chapters() {return List.copyOf(chapters.values());}
    private List<NpcConfig.Quest> members(String chapter) {return members.getOrDefault(chapter,List.of());}
    String filter(String id) {return id.isEmpty() || chapters.containsKey(id)?id:ALL;}

    // An empty prerequisite is still a draft. It must never silently unlock a later chapter.
    private Chapter blocker(String id,CompoundTag states) {
        var chapter=chapters.get(id);
        for(int depth=0;chapter!=null && !chapter.prerequisite.isEmpty() && depth<chapters.size();depth++) {
            chapter=chapters.get(chapter.prerequisite);
            if(chapter==null) break;
            var required=members(chapter.id);
            if(required.isEmpty() || required.stream().anyMatch(q->!QuestLogic.completed(states.getInt(q.progressKey)))) return chapter;
        }
        return null;
    }
    boolean unlocked(NpcConfig.Quest q,CompoundTag states) {
        return q.chapter.isEmpty() || chapters.containsKey(q.chapter) && blocker(q.chapter,states)==null;
    }
    List<ChapterRow> summary(CompoundTag states) {
        var rows=new ArrayList<ChapterRow>();
        for(var chapter:chapters.values()) {
            var locked=blocker(chapter.id,states);
            var list=members(chapter.id);
            rows.add(new ChapterRow(chapter.id,chapter.title,completed(list,states),list.size(),locked==null?"":locked.title));
        }
        var loose=members("");
        if(!loose.isEmpty()) rows.add(new ChapterRow("","",completed(loose,states),loose.size(),""));
        return rows;
    }
    private static int completed(List<NpcConfig.Quest> list,CompoundTag states) {
        return (int)list.stream().filter(q->QuestLogic.completed(states.getInt(q.progressKey))).count();
    }
    int revision;
    NpcConfig.Quest get(String id) {return ids.get(id);}
    NpcConfig.Quest byKey(String key) {return keys.get(key);}
    NpcConfig.Quest bound(UUID profile,String option) {return handIns.get(profile+":"+option);}
    List<NpcConfig.Quest> list() {return List.copyOf(ids.values());}
    private void add(NpcConfig.Quest q) {
        members.computeIfAbsent(q.chapter,k->new ArrayList<>()).add(q);
        ids.put(q.id,q);keys.put(q.progressKey,q);
        if(!q.option.isEmpty()) handIns.put(q.recipient+":"+q.option,q);
    }
    void replace(List<NpcConfig.Quest> tasks) {
        replace(tasks,chapters());
    }
    void replace(List<NpcConfig.Quest> tasks,List<Chapter> groups) {
        replace(tasks,groups,new LinkedHashMap<>(categories));
    }
    void replace(List<NpcConfig.Quest> tasks,List<Chapter> groups,Map<String,Integer> types) {
        categories.clear();categories.putAll(types);
        var deleted=new HashSet<>(keys.keySet());
        for(var task:tasks) deleted.remove(task.progressKey);
        retired.addAll(deleted);
        ids.clear();keys.clear();handIns.clear();members.clear();chapters.clear();
        groups.forEach(ch->chapters.put(ch.id,ch));
        tasks.forEach(this::add);
        revision++;
    }
    void save(CompoundTag root) {
        var types=new ListTag();
        categories.forEach((name,color)->{
            var tag=new CompoundTag();tag.putString("Name",name);tag.putInt("Color",color);types.add(tag);
        });
        root.put("QuestCategories",types);
        var tasks=new ListTag();
        ids.values().forEach(q->tasks.add(StringTag.valueOf(NpcConfig.JSON.toJson(q))));
        var groups=new ListTag();
        chapters.values().forEach(ch->groups.add(StringTag.valueOf(NpcConfig.JSON.toJson(ch))));
        var removed=new ListTag();
        retired.stream().sorted().forEach(key->removed.add(StringTag.valueOf(key)));
        root.put("DeletedQuestKeys",removed);
        root.put("QuestChapters",groups);
        root.put("QuestCatalog",tasks);
        root.putInt("QuestRevision",revision);
    }
    void load(CompoundTag root) {
        revision=root.getInt("QuestRevision");
        if(root.contains("QuestCategories")) {
            categories.clear();
            for(var item:root.getList("QuestCategories",Tag.TAG_COMPOUND)) {
                var type=(CompoundTag)item;categories.put(type.getString("Name"),type.getInt("Color"));
            }
        }
        for(var row:root.getList("DeletedQuestKeys",Tag.TAG_STRING)) retired.add(row.getAsString());
        for(var row:root.getList("QuestChapters",Tag.TAG_STRING)) {
            var chapter=NpcConfig.JSON.fromJson(row.getAsString(),Chapter.class);
            chapter.clean();chapters.put(chapter.id,chapter);
        }
        for(var row:root.getList("QuestCatalog",Tag.TAG_STRING)) {
            var q=NpcConfig.JSON.fromJson(row.getAsString(),NpcConfig.Quest.class);
            q.clean();add(q);
        }
    }
    boolean migrate(UUID profile,NpcConfig c) {
        if(c.quests.isEmpty()) return false;
        for(var q:List.copyOf(c.quests)) if(retired.contains(profile+":"+q.id)) NpcEdits.deleteQuest(c,q);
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
    static boolean validDependencies(List<NpcConfig.Quest> tasks) {
        return validDependencies(tasks,List.of());
    }
    // A chapter node depends on every member. Its successor's quests depend on
    // that node, so a quest goal pointing into a locked successor is also a cycle.
    static boolean validDependencies(List<NpcConfig.Quest> tasks,List<Chapter> groups) {
        if(groups.size()>MAX_CHAPTERS) return false;
        var prerequisites=new HashMap<String,String>();
        var titles=new HashSet<>(RESERVED_CHAPTERS);
        var edges=new HashMap<String,List<String>>();
        for(var ch:groups) {
            if(ch.id.isBlank() || !NpcConfig.key(ch.id).equals(ch.id) || ch.title.isBlank()
                || !titles.add(ch.title.strip()) || prerequisites.put(ch.id,ch.prerequisite)!=null) return false;
            var deps=new ArrayList<String>();
            if(!ch.prerequisite.isEmpty()) deps.add("@"+ch.prerequisite);
            edges.put("@"+ch.id,deps);
        }
        for(var q:tasks) {
            var deps=new ArrayList<String>();
            if(!q.chapter.isEmpty()) {
                var parent=prerequisites.get(q.chapter);
                if(parent==null) return false;
                edges.get("@"+q.chapter).add(q.id);
                if(!parent.isEmpty()) deps.add("@"+parent);
            }
            for(var g:q.goals) if(g.type.equals("QUEST")) deps.add(g.target);
            if(edges.put(q.id,deps)!=null) return false;
        }
        // Automatic acceptance does not lock independent dialogue offers. Include
        // its order here to reject broken chains and cycles through prerequisites.
        for(var q:tasks) if(!q.followUp.isEmpty()) {
            var after=edges.get(q.followUp);
            if(after==null) return false;
            after.add(q.id);
        }
        var remaining=new HashMap<String,Integer>();
        var unlocks=new HashMap<String,List<String>>();
        var ready=new ArrayDeque<String>();
        edges.forEach((id,deps)->{
            for(var dep:deps) unlocks.computeIfAbsent(dep,k->new ArrayList<>()).add(id);
            if(deps.isEmpty()) ready.add(id);
            remaining.put(id,deps.size());
        });
        int visited=0;
        while(!ready.isEmpty()) {
            visited++;
            for(var next:unlocks.getOrDefault(ready.remove(),List.of()))
                if(remaining.merge(next,-1,Integer::sum)==0) ready.add(next);
        }
        return visited==edges.size();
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
