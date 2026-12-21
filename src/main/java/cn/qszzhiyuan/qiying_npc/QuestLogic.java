package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import java.util.function.*;
import net.minecraft.nbt.CompoundTag;

/** All progress belongs to one player. The issuer's profile survives respawns. */
final class QuestLogic {
    private final CompoundTag states, progress, favor;
    private final UUID profile;
    private final NpcConfig config;
    private final ToIntFunction<String> inventory;
    private Function<String,NpcConfig.Quest> lookup;
    private Predicate<String> advancement=id->false;
    private QuestCatalog catalog;
    private CompoundTag issuers=new CompoundTag();
    QuestLogic global(QuestCatalog tasks,CompoundTag acceptedFrom,Predicate<String> hasAdvancement) {
        catalog=tasks; lookup=tasks::get; issuers=acceptedFrom; advancement=hasAdvancement;
        return this;
    }

    QuestLogic(CompoundTag states, CompoundTag progress, UUID profile, NpcConfig config, ToIntFunction<String> inventory) {
        this(states, progress, new CompoundTag(), profile, config, inventory);
    }
    QuestLogic(CompoundTag states, CompoundTag progress, CompoundTag favor, UUID profile, NpcConfig config, ToIntFunction<String> inventory) {
        this.favor=favor; lookup=config::quest;
        this.states=states; this.progress=progress; this.profile=profile; this.config=config; this.inventory=inventory;
    }
    int personalFavor() { return favor.getInt("npc:"+profile); }
    int factionFavor() { return config.faction.isBlank()?0:favor.getInt("faction:"+config.faction); }
    String key(NpcConfig.Quest q) { return q.progressKey; }
    int state(NpcConfig.Quest q) { return states.getInt(key(q)); }
    boolean unlocked(NpcConfig.Quest q) {return catalog==null || catalog.unlocked(q,states);}
    boolean abandon(NpcConfig.Quest q) {
        if(state(q)!=1) return false;
        states.remove(key(q));
        progress.remove(key(q));
        issuers.remove(key(q));
        return true;
    }
    boolean accept(NpcConfig.Quest q) {
        if(state(q)!=0 || !unlocked(q)) return false;
        states.putInt(key(q),1);
        issuers.putUUID(key(q),profile);
        progress.remove(key(q));
        return true;
    }
    void advance(NpcConfig.Quest q, Predicate<NpcConfig.Goal> matches) {
        advance(q,matches,1);
    }
    void advance(NpcConfig.Quest q, Predicate<NpcConfig.Goal> matches,int amount) {
        if(state(q)!=1) return;
        var data=progress.getCompound(key(q));
        for(var g:q.goals) {
            if(g.type.equals("ITEM") || g.type.equals("QUEST") || g.type.equals("ADVANCEMENT")) continue;
            String id=g.key(); int before=data.getInt(id);
            if(before<g.count && matches.test(g)) {
                data.putInt(id,Math.min(g.count,before+amount));
                progress.put(key(q),data);
            }
        }
    }
    record Snapshot(List<Integer> counts,boolean ready) {}
    Snapshot inspect(NpcConfig.Quest q) {
        var data=progress.getCompound(key(q));
        List<Integer> counts=new ArrayList<>();
        boolean ready=true;
        for(var g:q.goals) {
            int count=state(q)==2?g.count:switch(g.type) {
                case "ITEM" -> inventory.applyAsInt(g.target);
                case "QUEST" -> {
                    var required=lookup.apply(g.target);
                    yield required!=null && state(required)==2?1:0;
                }
                case "ADVANCEMENT" -> advancement.test(g.target)?1:0;
                default -> data.getInt(g.key());
            };
            counts.add(Math.min(g.count,count));
            if(count<g.count) ready=false;
        }
        return new Snapshot(counts,ready);
    }
    boolean complete(NpcConfig.Quest q, Consumer<NpcConfig.Goal> consume) {
        if(state(q)!=1 || !inspect(q).ready) return false;
        // Duplicate goal keys are rejected before saving. Check every goal before taking anything.
        states.putInt(key(q),2);
        for(var goal:q.goals) if(goal.type.equals("ITEM")) consume.accept(goal);
        progress.remove(key(q));
        return true;
    }
    boolean matches(String quest,int mask) {
        var q=lookup.apply(quest);
        if(q==null) return false;
        return switch(state(q)) {
            case 0 -> (mask & 1)!=0;
            case 1 -> (mask & 6)==6 || ((mask & 6)!=0 && (mask & (inspect(q).ready?4:2))!=0);
            case 2 -> (mask & 8)!=0;
            default -> false;
        };
    }
    boolean visible(NpcConfig.Line line) {
        if(line.conditionCount()==0) return true;
        boolean any=Boolean.TRUE.equals(line.anyQuest);
        if(line.personalFavor!=null && line.personalFavor.matches(personalFavor())==any) return any;
        if(line.factionFavor!=null && line.factionFavor.matches(factionFavor())==any) return any;
        for(int i=0;i<line.questCount();i++) {
            var g=line.condition(i);
            if(matches(g.gate,g.mask())==any) return any;
        }
        return !any;
    }
    NpcConfig.Node resolve(String id) {
        var requested=config.node(id);
        if(id.equals(config.opening)) {
            var task=lookup.apply(config.openingQuest);
            if(task!=null) {
                var rule=config.node(switch(state(task)) {
                    case 1 -> config.openingActive;
                    case 2 -> config.openingDone;
                    default -> config.openingNew;
                });
                if(rule!=null && visible(rule)) return rule;
            }
            for(var n:config.dialogue) if(n.intro && n.conditionCount()>0 && visible(n)) return n;
        }
        if(requested!=null && visible(requested)) return requested;
        var fallback=config.node(config.opening);
        return fallback!=null && visible(fallback)?fallback:null;
    }
    List<Integer> choices(NpcConfig.Node n) {
        List<Integer> indices=new ArrayList<>();
        if(n!=null && visible(n)) for(int i=0;i<n.options.size();i++) if(visible(n.options.get(i))) indices.add(i);
        return indices;
    }
}
