package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import java.util.*;
import java.util.function.*;
import net.minecraft.nbt.CompoundTag;

/** All progress belongs to one player. The issuer's profile survives respawns. */
final class QuestLogic {
    private final CompoundTag states, progress;
    private final UUID profile;
    private final NpcConfig config;
    private final ToIntFunction<String> inventory;

    QuestLogic(CompoundTag states, CompoundTag progress, UUID profile, NpcConfig config, ToIntFunction<String> inventory) {
        this.states=states; this.progress=progress; this.profile=profile; this.config=config; this.inventory=inventory;
    }
    String key(NpcConfig.Quest q) { return profile+":"+q.id; }
    int state(NpcConfig.Quest q) { return states.getInt(key(q)); }
    boolean accept(NpcConfig.Quest q) {
        if(state(q)!=0) return false;
        states.putInt(key(q),1);
        progress.remove(key(q));
        return true;
    }
    void advance(NpcConfig.Quest q, Predicate<NpcConfig.Goal> matches) {
        if(state(q)!=1) return;
        var data=progress.getCompound(key(q));
        for(var g:q.goals) {
            if(g.type.equals("ITEM")) continue;
            String id=g.key(); int before=data.getInt(id);
            if(before<g.count && matches.test(g)) {
                data.putInt(id,before+1);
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
            int count=state(q)==2?g.count:g.type.equals("ITEM")?inventory.applyAsInt(g.target):data.getInt(g.key());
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
        var q=config.quest(quest);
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
        for(int i=0;i<line.conditionCount();i++) {
            var g=line.condition(i);
            if(matches(g.gate,g.mask())==any) return any;
        }
        return !any;
    }
    NpcConfig.Node resolve(String id) {
        var requested=config.node(id);
        if(id.equals(config.opening)) {
            for(var n:config.dialogue) if(n.intro && !n.when.equals("ANY") && visible(n)) return n;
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
