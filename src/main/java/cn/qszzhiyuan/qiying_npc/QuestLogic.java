package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import java.util.function.*;
import net.minecraft.nbt.CompoundTag;

/** All progress belongs to one player. The issuer's profile survives respawns. */
final class QuestLogic {
    static final String PAST_ATTEMPTS="QiyingPastAttempts";
    static final List<String> PLAYER_BUCKETS=List.of("QiyingQuest","QiyingProgress","QiyingIssuers",PAST_ATTEMPTS);
    private final CompoundTag states, progress, favor;
    private final UUID profile;
    private final NpcConfig config;
    private final ToIntFunction<String> inventory;
    private Function<String,NpcConfig.Quest> lookup;
    private Predicate<String> advancement=id->false;
    private Predicate<NpcConfig.Goal> pendingVisit;
    private QuestCatalog catalog;
    private final LongSupplier clock;
    private static final int TIMEOUT_LOCK=4;
    private CompoundTag issuers=new CompoundTag();
    private CompoundTag pastAttempts;
    QuestLogic global(QuestCatalog tasks,CompoundTag acceptedFrom,Predicate<String> hasAdvancement) {
        catalog=tasks; lookup=tasks::get; issuers=acceptedFrom; advancement=hasAdvancement;
        return this;
    }
    QuestLogic pastAttempts(CompoundTag attempts) {
        pastAttempts=attempts;
        return this;
    }

    QuestLogic(CompoundTag states, CompoundTag progress, UUID profile, NpcConfig config, ToIntFunction<String> inventory) {
        this(states, progress, new CompoundTag(), profile, config, inventory);
    }
    QuestLogic(CompoundTag states, CompoundTag progress, CompoundTag favor, UUID profile, NpcConfig config, ToIntFunction<String> inventory) {
        this(states,progress,favor,profile,config,inventory,System::currentTimeMillis);
    }
    QuestLogic(CompoundTag states,CompoundTag progress,CompoundTag favor,UUID profile,NpcConfig config,
               ToIntFunction<String> inventory,LongSupplier clock) {
        this.clock=clock;
        this.favor=favor; lookup=config::quest;
        this.states=states; this.progress=progress; this.profile=profile; this.config=config; this.inventory=inventory;
    }
    int personalFavor() { return favor.getInt("npc:"+profile); }
    int factionFavor() { return config.faction.isBlank()?0:favor.getInt("faction:"+config.faction); }
    String key(NpcConfig.Quest q) { return q.progressKey; }
    // Existing worlds use 1 for active and 2 for completed. A replay keeps both bits.
    static boolean active(int raw) {return (raw&1)!=0;}
    static boolean completed(int raw) {return (raw&2)!=0;}
    boolean hasCompleted(String id) {
        var q=lookup.apply(id);
        return q!=null && completed(q);
    }
    boolean hasAccepted(String id) {
        var q=lookup.apply(id);
        if(q==null) return false;
        int raw=states.getInt(key(q));
        return active(raw) || completed(raw) || (raw&TIMEOUT_LOCK)!=0
            || pastAttempts!=null && pastAttempts.getBoolean(key(q));
    }
    boolean completed(NpcConfig.Quest q) {return completed(states.getInt(key(q)));}
    int state(NpcConfig.Quest q) { return active(states.getInt(key(q)))?1:completed(q)?2:0; }
    boolean locked(NpcConfig.Quest q) {return (states.getInt(key(q))&TIMEOUT_LOCK)!=0;}
    boolean canAccept(NpcConfig.Quest q) {return !locked(q) && state(q)!=1 && (q.repeatable || !completed(q)) && unlocked(q);}
    List<NpcConfig.Quest> offers(NpcConfig.Option option) {
        if(!option.action.equals("ACCEPT")) return List.of();
        return option.taskIds().stream().map(lookup).filter(Objects::nonNull).filter(this::canAccept).toList();
    }
    boolean unlocked(NpcConfig.Quest q) {return catalog==null || catalog.unlocked(q,states);}
    private long remaining(NpcConfig.Quest q,NpcConfig.Goal limit) {
        var data=progress.getCompound(key(q));
        long now=clock.getAsLong();
        // An administrator may add a time limit to an already active quest.
        if(!data.contains("LimitStart")) {
            QuestTimers.beginLimit(data,now);
            progress.put(key(q),data);
        }
        return QuestTimers.remaining(data,limit,now);
    }
    boolean expire(NpcConfig.Quest q) {
        var limit=q.deadline();
        if(limit==null || state(q)!=1 || remaining(q,limit)>0) return false;
        endRound(q);
        if(!limit.retryOnTimeout) states.putInt(key(q),states.getInt(key(q))|TIMEOUT_LOCK);
        return true;
    }
    boolean abandon(NpcConfig.Quest q) {
        var limit=q.deadline();
        if(state(q)!=1 || limit!=null && remaining(q,limit)==0) return false;
        endRound(q);
        return true;
    }
    private void endRound(NpcConfig.Quest q) {
        if(completed(q)) {
            states.putInt(key(q),2);
            var data=progress.getCompound(key(q));
            if(data.hasUUID("PriorIssuer")) issuers.putUUID(key(q),data.getUUID("PriorIssuer"));
        } else {
            // Preserve the first departure without keeping an active journal entry or its objectives.
            if(pastAttempts==null) pastAttempts=new CompoundTag();
            pastAttempts.putBoolean(key(q),true);
            states.remove(key(q));
            issuers.remove(key(q));
        }
        progress.remove(key(q));
    }
    boolean accept(NpcConfig.Quest q) {
        if(!canAccept(q)) return false;
        boolean replay=completed(q), timed=q.deadline()!=null;
        progress.remove(key(q));
        if(replay || timed) {
            var data=new CompoundTag();
            var prior=replay?QuestCatalog.issuer(issuers,q):null;
            if(prior!=null) data.putUUID("PriorIssuer",prior);
            if(timed) QuestTimers.beginLimit(data,clock.getAsLong());
            progress.put(key(q),data);
        }
        states.putInt(key(q),replay?3:1);
        if(pastAttempts!=null) pastAttempts.remove(key(q));
        issuers.putUUID(key(q),profile);
        return true;
    }
    void advance(NpcConfig.Quest q, Predicate<NpcConfig.Goal> matches) {
        advance(q,matches,1);
    }
    void advance(NpcConfig.Quest q, Predicate<NpcConfig.Goal> matches,int amount) {
        if(state(q)!=1) return;
        var data=progress.getCompound(key(q));
        for(var g:q.goals) {
            if(g.deadline() || g.waiting() || g.stay() || g.type.equals("ITEM") || g.type.equals("QUEST") || g.type.equals("ADVANCEMENT")) continue;
            String id=g.key(); int before=data.getInt(id);
            if(before<g.count && matches.test(g)) {
                data.putInt(id,Math.min(g.count,before+amount));
                progress.put(key(q),data);
            }
        }
    }
    void sample(NpcConfig.Quest q,QuestTimers.Now now,Predicate<NpcConfig.Goal> inside) {
        if(state(q)!=1) return;
        var data=progress.getCompound(key(q));
        for(var g:q.goals) if((g.stay() || g.waiting()) && data.getInt(g.key())==0) {
            QuestTimers.sample(data,g,now,g.waiting() || inside.test(g));
            if(!progress.contains(key(q))) progress.put(key(q),data);
        }
    }
    record Snapshot(List<Integer> counts,List<Long> elapsed,boolean ready) {}
    Snapshot inspect(NpcConfig.Quest q) {
        var data=progress.getCompound(key(q));
        List<Integer> counts=new ArrayList<>();
        List<Long> elapsed=new ArrayList<>();
        boolean ready=true;
        for(var g:q.goals) {
            if(g.deadline()) {
                long left=state(q)==1?remaining(q,g):0;
                boolean valid=left>0 || state(q)==2;
                counts.add(valid?1:0);
                elapsed.add(g.duration()-left);
                if(!valid) ready=false;
                continue;
            }
            int count=state(q)==2?g.count:switch(g.type) {
                case "ITEM" -> inventory.applyAsInt(g.target);
                case "QUEST" -> {
                    var required=lookup.apply(g.target);
                    yield required!=null && completed(required)?1:0;
                }
                case "ADVANCEMENT" -> advancement.test(g.target)?1:0;
                default -> pendingVisit!=null && !g.stay() && state(q)==1 && pendingVisit.test(g)
                    ? g.count : data.getInt(g.key());
            };
            counts.add(Math.min(g.count,count));
            elapsed.add(!g.waiting() && !g.stay()?0:count>=g.count?g.duration():QuestTimers.elapsed(data,g));
            if(count<g.count) ready=false;
        }
        return new Snapshot(counts,elapsed,ready);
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
            int mask=g.mask();
            // Existing generated "new" accept links also offer a fresh round after completion.
            if(line instanceof NpcConfig.Option o && "ACCEPT".equals(o.action) && o.taskIds().contains(g.gate) && (mask&1)!=0) {
                var q=lookup.apply(g.gate);
                if(q!=null && q.repeatable) mask|=8;
            }
            if(matches(g.gate,mask)==any) return any;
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
    record Dialogue(NpcConfig.Node node,List<Integer> choices) {}
    // Preview the visit so a TALK goal can unlock its own hand-in on the first click.
    // Do not write progress until there is a real opening for this player.
    Dialogue dialogue(String id,Predicate<NpcConfig.Goal> visit,Predicate<NpcConfig.Option> available) {
        if(!config.hasDialogue()) return null;
        pendingVisit=visit;
        try {
            var node=resolve(id);
            if(node==null) return null;
            var visible=choices(node).stream().filter(i->available.test(node.options.get(i))).toList();
            return node.hasContent(!visible.isEmpty())?new Dialogue(node,visible):null;
        } finally {
            pendingVisit=null;
        }
    }
}
