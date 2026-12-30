package cn.qszzhiyuan.qiying_npc;

import com.google.gson.Gson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class NpcConfig {
    public static final Gson JSON = new Gson();
    public static final int MAX_JSON = 48_000;
    public String name = "旅人", title = "", appearance = "steve";
    public NpcSkin skin;
    public String vanilla = "minecraft:zombie", geometry = "", animation = "", texture = "";
    public boolean boss = false, hideName, hideTitle;
    public double nameOffset, modelScale=1;
    // An absent field keeps the collision behavior of older worlds.
    public String pushing;
    public List<Stat> attributes=new ArrayList<>();
    public static final class Stat {
        String id="minecraft:generic.attack_damage";
        double value;
        boolean percent;
        void clean() {id=NpcConfig.id(id);value=bound(value,0,-1000000,1000000);}
    }
    public boolean rotate = true, facePlayer = true, returnHome, leashImmune = true;
    public int idleSeconds = 0;
    public double yaw;
    public String protection = "NORMAL";
    public NpcRoute route = new NpcRoute();
    public String finale = "";
    public String color = "PURPLE";
    public String creature = "NORMAL", movement = "GROUND", idle = "animation.steve.idle", walk = "animation.steve.walk", ride, attack;
    public boolean noEffects = false, noSuffocate = false, sunburn = false, aggressive = false, respawn = true;
    public double health = 20, damage = 3, speed = 0.25, range = 2.4, attacks = 1;
    public int cooldown = 30;
    public String head = "", chest = "", legs = "", feet = "", main = "", off = "";
    // Keep the default pose absent so existing profiles near the JSON limit do not grow.
    private HandPose mainPose, offPose;
    public record HandPose(float x, float y, float z, float rx, float ry, float rz) {
        static final HandPose ZERO = new HandPose(0,0,0,0,0,0);
        static final int OFFSET_LIMIT = 64, ANGLE_LIMIT = 360;
        public HandPose {
            x=limit(x,OFFSET_LIMIT); y=limit(y,OFFSET_LIMIT); z=limit(z,OFFSET_LIMIT);
            rx=limit(rx,ANGLE_LIMIT); ry=limit(ry,ANGLE_LIMIT); rz=limit(rz,ANGLE_LIMIT);
        }
        private static float limit(float value,int max) {
            return Float.isFinite(value) && value!=0 ? Math.clamp(value,-max,max) : 0;
        }
        static HandPose orDefault(HandPose pose) { return pose==null ? ZERO : pose; }
    }
    HandPose handPose(boolean offhand) { return HandPose.orDefault(offhand ? offPose : mainPose); }
    void handPose(boolean offhand,HandPose pose) {
        if(HandPose.ZERO.equals(pose)) pose=null;
        if(offhand) offPose=pose;
        else mainPose=pose;
    }
    public boolean drops = true;
    public int deathXp = 0, lootRolls = 1;
    public List<Loot> loot = new ArrayList<>();
    // 旧版自定义编号只能用小写字符，内置编号与旧存档隔离。
    static final String FRIENDLY = "FRIENDLY", NEUTRAL = "NEUTRAL", HOSTILE = "HOSTILE";
    public String faction = NEUTRAL, enemies = "";
    public boolean hostilePlayers = false;

    static boolean preset(String id) {
        return FRIENDLY.equals(id) || NEUTRAL.equals(id) || HOSTILE.equals(id);
    }
    static String factionKey(String id) {
        if (preset(id)) return id;
        return switch (text(id,48).trim()) {
            case "友好" -> FRIENDLY;
            case "中立" -> NEUTRAL;
            case "敌对" -> HOSTILE;
            default -> key(id);
        };
    }
    void selectPreset(String id) {
        faction = id;
        enemies = switch (id) {
            case FRIENDLY -> "敌对";
            case HOSTILE -> "友好";
            default -> "";
        };
        hostilePlayers = HOSTILE.equals(id);
    }
    public boolean natural = false, light = false, unique = false;
    public String biomes = "minecraft:plains";
    public int weight = 10, minLight = 0, maxLight = 15;
    public String opening = "start";
    public String openingQuest="", openingNew="", openingActive="", openingDone="";
    void clearOpeningQuest() {openingQuest=openingNew=openingActive=openingDone="";}
    void remapOpening(String old,String id) {
        if(openingNew.equals(old)) openingNew=id;
        if(openingActive.equals(old)) openingActive=id;
        if(openingDone.equals(old)) openingDone=id;
    }
    public List<Node> dialogue = new ArrayList<>();
    public List<Quest> quests = new ArrayList<>();
    public List<Trade> trades = new ArrayList<>();

    public static NpcConfig fresh() {
        NpcConfig config = new NpcConfig();
        config.dialogue.add(new Node());
        return config;
    }

    static String itemText(String value) {
        return LegacyIds.migrate(Objects.toString(value,"").strip());
    }
    public static class RewardItem {
        public String item = "";
        public int count = 1;
        void cleanItem() { item = itemText(item); count = limit(count, 1, 64); }
    }
    // The first item keeps the item/count fields used by existing saves and NPC templates.
    public static final class Reward extends RewardItem {
        static final int MAX_ITEMS=24;
        public List<RewardItem> additionalItems;
        public String advancement = "";
        public int xp = 0, factionFavor = 0, npcFavor = 0;
        int size() {return 1+(additionalItems==null?0:additionalItems.size());}
        RewardItem entry(int index) {return index==0?this:additionalItems.get(index-1);}
        void addItem() {
            if(size()>=MAX_ITEMS) return;
            if(additionalItems==null) additionalItems=new ArrayList<>();
            additionalItems.add(new RewardItem());
        }
        void removeItem(int index) {
            if(index==0) {
                var first=additionalItems==null || additionalItems.isEmpty()?new RewardItem():additionalItems.removeFirst();
                item=first.item; count=first.count;
            } else additionalItems.remove(index-1);
            if(additionalItems!=null && additionalItems.isEmpty()) additionalItems=null;
        }
        int itemCount() {
            int total=0;
            for(int i=0;i<size();i++) if(!entry(i).item.isBlank()) total++;
            return total;
        }
        boolean hasReward() {
            return itemCount()>0 || !advancement.isBlank() || xp!=0 || factionFavor!=0 || npcFavor!=0;
        }
        void clean() {
            cleanItem();
            if(additionalItems!=null) {
                additionalItems=list(additionalItems,additionalItems.size(),RewardItem::cleanItem);
                additionalItems.removeIf(it->it.item.isEmpty());
                if(additionalItems.isEmpty()) additionalItems=null;
                else if(item.isEmpty()) removeItem(0);
                if(size()>MAX_ITEMS) throw new IllegalArgumentException("Too many reward items");
            }
            advancement=id(advancement); xp=limit(xp,0,5000);
            factionFavor=limit(factionFavor,-1000,1000); npcFavor=limit(npcFavor,-1000,1000);
        }
    }
    public static final class Loot {
        public String item = "minecraft:emerald";
        public int count = 1, chance = 100, weight = 0;
        void clean() { item = itemText(item); count = limit(count, 1, 64); chance = limit(chance, 0, 100); weight = limit(weight, 0, 1000); }
    }
    public static final class Trade {
        public String cost = "minecraft:emerald", result = "minecraft:bread";
        public int costCount = 1, resultCount = 1, uses = 12;
        void clean() { cost = itemText(cost); result = itemText(result); costCount = limit(costCount, 1, 64); resultCount = limit(resultCount, 1, 64); uses = limit(uses, 1, 999); }
    }
    /** The first condition keeps its r4 field names. ACTIVE spans both in-progress states. */
    public static class Gate {
        public String gate = "", when = "ANY";
        static final String[] MASKS = {"NONE","NEW","INCOMPLETE","NEW_INCOMPLETE","READY","NEW_READY",
            "ACTIVE","UNFINISHED","DONE","NEW_DONE","INCOMPLETE_DONE","NOT_READY","READY_DONE",
            "NOT_INCOMPLETE","STARTED","ALL"};
        static final String[] LABELS = {"qiying.state.choose_state","qiying.dialogue.not_accepted","qiying.state.goals_pending","qiying.state.not_taken_or_pending","qiying.condition.ready_to_turn_in","qiying.state.not_taken_or_ready",
            "qiying.condition.accepted","qiying.condition.incomplete","qiying.dialogue.completed","qiying.state.not_taken_or_done","qiying.state.pending_or_done","qiying.state.except_ready","qiying.state.ready_or_done",
            "qiying.state.except_pending","qiying.state.any_after_acceptance","qiying.state.all_states"};
        int mask() { return Math.max(0,java.util.Arrays.asList(MASKS).indexOf(when)); }
        void cleanGate() {
            gate=key(gate);
            if("ANY".equals(when)) gate="";
            else when=MASKS[mask()];
        }
    }
    public enum Comparison {
        AT_LEAST("≥"), AT_MOST("≤"), EQUAL("="), ABOVE(">"), BELOW("<"), DIFFERENT("≠");
        final String symbol;
        Comparison(String symbol) { this.symbol=symbol; }
        boolean matches(int score,int value) {
            return switch(this) {
                case AT_LEAST -> score>=value;
                case AT_MOST -> score<=value;
                case EQUAL -> score==value;
                case ABOVE -> score>value;
                case BELOW -> score<value;
                case DIFFERENT -> score!=value;
            };
        }
    }
    public static final class FavorGate {
        public Comparison comparison=Comparison.AT_LEAST;
        public int value=1;
        boolean valid() { return comparison!=null && value>=-100_000 && value<=100_000; }
        boolean matches(int score) { return valid() && comparison.matches(score,value); }
    }
    public static class Line extends Gate {
        public String sound = "";
        // Null on ordinary lines to keep large old dialogue files within the packet limit.
        public List<Gate> more;
        public FavorGate personalFavor, factionFavor;
        // Keep the saved field name. The same AND/OR switch now combines all conditions.
        public Boolean anyQuest;
        int questCount() { return when.equals("ANY")?0:1+(more==null?0:more.size()); }
        int conditionCount() { return questCount()+(personalFavor==null?0:1)+(factionFavor==null?0:1); }
        void syncConditions() {
            int count=conditionCount();
            if(count<2) anyQuest=null;
            if(count==0 && this instanceof Node n) n.intro=false;
        }
        void clearConditions() {
            gate="";when="ANY";more=null;personalFavor=null;factionFavor=null;
            syncConditions();
        }
        Gate condition(int i) { return i==0?this:more.get(i-1); }
        void addGate(String id) {
            Gate g=this;
            if(questCount()!=0) {
                if(more==null) more=new ArrayList<>();
                g=new Gate(); more.add(g);
            }
            g.gate=id; g.when="NONE";
        }
        void removeGate(int i) {
            if(i==0 && questCount()==1) {
                gate="";when="ANY";
            } else if(i==0) {
                var other=more.removeFirst(); gate=other.gate;when=other.when;
            } else more.remove(i-1);
            if(more!=null && more.isEmpty()) more=null;
            syncConditions();
        }
        boolean validGates(java.util.Set<String> ids) {
            if(personalFavor!=null && !personalFavor.valid() || factionFavor!=null && !factionFavor.valid()) return false;
            var seen=new java.util.HashSet<String>();
            for(int i=0;i<questCount();i++) {
                Gate g=condition(i);
                if(!ids.contains(g.gate) || g.mask()==0 || !seen.add(g.gate)) return false;
            }
            return true;
        }
        void cleanLine() {
            sound=id(sound); cleanGate();
            more=when.equals("ANY")?null:list(more,23,Gate::cleanGate);
            if(more!=null && more.isEmpty()) more=null;
            syncConditions();
        }
    }
    public static final class Node extends Line {
        private static final String OLD_GREETING="你好，旅行者。";
        public boolean intro;
        public String id = "start", text = "", motion = "";
        // Older worlds stored the sample as real text. Allow typing that same line intentionally.
        private Boolean keepGreeting;
        public boolean leave = true;
        public List<Option> options = new ArrayList<>();
        void editText(String value) {
            text=value;
            keepGreeting=OLD_GREETING.equals(value)?true:null;
        }
        boolean hasContent(boolean hasChoices) {
            return !text.isBlank() || !sound.isBlank() || !motion.isBlank() || hasChoices;
        }
        void clean() { cleanLine(); id = key(id); text = text(text, 420); motion = text(motion,160).trim(); options = list(options, 8, Option::clean); }
    }
    boolean legacyGreeting() {
        if(dialogue.size()!=1 || !opening.equals("start") || !openingQuest.isEmpty() || !finale.isBlank()) return false;
        var n=dialogue.getFirst();
        return n.id.equals(opening) && Node.OLD_GREETING.equals(n.text) && !Boolean.TRUE.equals(n.keepGreeting)
            && n.leave && n.options.isEmpty() && n.conditionCount()==0 && n.sound.isBlank() && n.motion.isBlank();
    }
    boolean hasDialogue() {
        return !legacyGreeting() && dialogue.stream().anyMatch(n->n.hasContent(!n.options.isEmpty()));
    }
    public static final class Option extends Line {
        public String commands = "";
        public Boolean console;
        public boolean repeat;
        public Point teleport;
        public String id = java.util.UUID.randomUUID().toString();
        public String label = "继续", next = "", quest = "", action = "NONE";
        // Keep the original single binding intact for old saves and single-task hand-ins.
        public List<String> additionalQuests;
        List<String> taskIds() {
            if(quest.isEmpty()) return List.of();
            if(!action.equals("ACCEPT") || additionalQuests==null) return List.of(quest);
            var ids=new ArrayList<String>(additionalQuests.size()+1);
            ids.add(quest);ids.addAll(additionalQuests);
            return ids;
        }
        void bindTasks(List<String> ids) {
            quest=ids.isEmpty()?"":ids.getFirst();
            additionalQuests=action.equals("ACCEPT") && ids.size()>1?new ArrayList<>(ids.subList(1,ids.size())):null;
        }
        boolean validTasks(java.util.Set<String> ids) {
            return action.equals("NONE") || !quest.isEmpty() && ids.containsAll(taskIds());
        }
        public boolean trade = false;
        public String motion = "";
        public Reward reward = new Reward();
        void clean() {
            cleanLine(); commands=Objects.toString(commands,"").strip();
            if(commands.isEmpty() || !Boolean.TRUE.equals(console)) console=null;
            if (teleport != null) teleport.clean();
            id = key(id); if (id.isBlank()) id = java.util.UUID.randomUUID().toString();
            motion = text(motion,160).trim(); label = text(label, 72); next = key(next); quest = key(quest); action = oneOf(action, "NONE", "ACCEPT", "COMPLETE");
            if(action.equals("NONE")) quest="";
            if(additionalQuests!=null) {
                var ids=new java.util.LinkedHashSet<String>();
                ids.add(quest);
                if(action.equals("ACCEPT")) for(String extra:additionalQuests) ids.add(key(extra));
                ids.remove("");
                bindTasks(List.copyOf(ids));
            }
            if (reward == null) reward = new Reward(); reward.clean(); }
    }
    public static final class Point {
        public String dimension = "minecraft:overworld";
        public double x, y = 64, z;
        // Keep the original coordinates and identity stable for existing progress and guide keys.
        BlockRef bound, picked;
        BlockRef ref() {return bound!=null?bound:BlockRef.fixed(net.minecraft.core.BlockPos.containing(x,y,z));}
        void unbind() {bound=picked=null;}
        void clean() { dimension = id(dimension); }
        boolean valid() {
            return !dimension.isEmpty() && Math.abs(x)<29999984 && Math.abs(z)<29999984 && Math.abs(y)<20000000;
        }
    }
    public static final class Goal {
        public String type = "KILL", target = "minecraft:zombie";
        public int count = 1, radius = 5;
        public String held = "", button = "RIGHT";
        public double seconds;
        public boolean progressBar=true;
        public String hint="", timeUnit="SECONDS";
        public int timeValue;
        public boolean realTime=true, retryOnTimeout=true;
        public String killArea="ANY", areaId="";
        boolean deadline() {return type.equals("LIMIT");}
        boolean killPoint() {return type.equals("KILL") && killArea.equals("POSITION");}
        boolean inRadius(String dimension,double x,double y,double z) {
            if(point==null || !point.dimension.equals(dimension)) return false;
            double dx=x-point.x,dy=y-point.y,dz=z-point.z;
            return dx*dx+dy*dy+dz*dz<=radius*radius;
        }
        boolean location() {return type.equals("POSITION") || type.equals("STRUCTURE") || type.equals("BIOME");}
        boolean waiting() {return type.equals("WAIT");}
        boolean stay() {return location() && timeValue>0;}
        boolean days() {return waiting() && timeUnit.equals("DAYS");}
        long duration() {
            return timeValue*switch(timeUnit) {case "HOURS" -> 3600L;case "MINUTES" -> 60L;default -> 1L;};
        }
        public Point point;
        public Goal() {}
        Goal(String type, String target, int count) { this.type=type; this.target=target; this.count=count; }
        boolean block() { return type.equals("CLICK") || type.equals("PLACE") || type.equals("BREAK"); }
        int ticks() { return (int)Math.ceil(seconds*20); }
        void clean() {
            type = oneOf(type,"INVALID","ITEM","KILL","POSITION","STRUCTURE","BIOME","TALK",
                "CRAFT","ADVANCEMENT","QUEST","PLACE","BREAK","CLICK","WAIT","LIMIT");
            hint=text(hint,180).strip();
            timeUnit=deadline()?oneOf(timeUnit,"SECONDS","MINUTES","HOURS"):oneOf(timeUnit,"SECONDS","MINUTES","DAYS");
            if(!waiting() && timeUnit.equals("DAYS")) timeUnit="SECONDS";
            timeValue=waiting() || deadline() || location()?limit(timeValue,waiting()?1:0,999999):0;
            if(!deadline()) retryOnTimeout=true;
            killArea=type.equals("KILL")?oneOf(killArea,"ANY","POSITION","BIOME","STRUCTURE"):"ANY";
            areaId=killArea.equals("BIOME") || killArea.equals("STRUCTURE")?resourceOrTag(areaId):"";
            count = limit(count,1,switch(type) {case "KILL","ITEM","CRAFT","CLICK","PLACE","BREAK" -> 9999; default -> 1;});
            radius = limit(radius,1,512);
            target = text(target,220).trim();
            if(!block() && !type.equals("POSITION") && !killPoint()) point=null;
            if(point!=null) {
                point.clean();
                if(block()) { point.x=Math.floor(point.x); point.y=Math.floor(point.y); point.z=Math.floor(point.z); }
            }
            button=oneOf(button,"RIGHT","LEFT");
            seconds=type.equals("CLICK")?bound(seconds,0,0,3600):0;
            held=type.equals("CLICK") && held!=null && !held.isBlank()?java.util.Objects.toString(ResourceLocation.tryParse(held.trim()),"invalid item"):"";
            switch(type) {
                case "POSITION","WAIT","LIMIT" -> target="";
                case "TALK" -> {
                    // Older editors copied the picker row into the editable hint.
                    var old=OLD_TALK_HINT.matcher(hint);
                    if(old.matches()) hint="交谈 · "+old.group(1);
                }
                case "QUEST" -> target=NpcConfig.key(target);
                default -> target=resourceOrTag(target);
            }
        }
        private static String resourceOrTag(String value) {
            String key=text(value,220).trim();
            return key.startsWith("#")?"#"+id(key.substring(1)):id(key);
        }
        private static final java.util.regex.Pattern OLD_TALK_HINT=java.util.regex.Pattern.compile(
            "交谈 · (?:[0-9]+[.][0-9] 格|未加载|[a-z0-9_.-]+:[a-z0-9_./-]+)  (.+?)(?:（当前）)?");
        String key() {
            if(deadline()) return "LIMIT"; // One deadline per quest, regardless of duration.
            if(type.equals("KILL") && !killArea.equals("ANY")) {
                String region=point==null?areaId:point.dimension+":"+point.x+":"+point.y+":"+point.z+":"+radius;
                return "KILL:"+target+":"+killArea+":"+region;
            }
            if(waiting()) return "WAIT:"+(realTime?"real":"game")+(days()?":day:":":sec:")+duration();
            String base=type+":"+(point==null ? target : point.dimension+":"+point.x+":"+point.y+":"+point.z);
            if(block()) return base+(point!=null && point.picked!=null?":"+point.picked.entity()+":"+point.picked.pos():"")
                +":"+target+(type.equals("CLICK")?":"+button+":"+held+":"+ticks():"");
            if(point!=null) base+=":"+radius;
            return stay()?base+":stay:"+duration():base;
        }
    }
    public static final class Quest {
        public List<Goal> goals = new ArrayList<>();
        public String id = "quest", title = "旅途委托", description = "", item = "";
        // Never rename this key. Imported quests retain their original profile:id player data.
        public String progressKey="global:"+java.util.UUID.randomUUID();
        public String recipient="", option="", chapter="", followUp="";
        public boolean npcOnly, repeatable, startPlaque=true, finishPlaque=true;
        public String commands="";
        public Boolean console;
        public String category="";
        public int marker=-1;
        Goal deadline() {
            for(var goal:goals) if(goal.deadline()) return goal;
            return null;
        }
        boolean canSubmit(String npc,String choice) {
            return (recipient.isEmpty() || recipient.equals(npc)) && (option.isEmpty() || option.equals(choice));
        }
        public int count = 1;
        public Reward reward = new Reward();
        void clean() { id = key(id); title = text(title, 64); description = text(description, 320);
            commands=Objects.toString(commands,"").strip();
            if(commands.isEmpty() || !Boolean.TRUE.equals(console)) console=null;
            recipient=text(recipient,36); option=key(option); chapter=key(chapter); followUp=key(followUp);
            category=text(category,32).strip();
            if(marker<0 || marker>0xffffff) marker=-1;
            if(!recipient.isEmpty()) npcOnly=true;
            if (goals == null) goals=new ArrayList<>();
            if (item!=null && !item.isBlank()) goals.addFirst(new Goal("ITEM",item,limit(count,1,64)));
            item=""; goals=list(goals,12,Goal::clean);
            if (reward == null) reward = new Reward(); reward.clean(); }
    }
    public record Visual(String appearance, String vanilla, String geometry, String animation, String texture, String idle, int idleSeconds, String walk, String ride, String name, String title, double offset, float scale, HandPose mainPose, HandPose offPose, NpcSkin skin) {
        HandPose handPose(boolean offhand) { return HandPose.orDefault(offhand ? offPose : mainPose); }
    }
    String attackClip() {
        if(attack!=null) return attack;
        if("steve".equals(appearance)) return "animation.steve.attack";
        var preset=NpcPreset.find(geometry);
        return preset!=null && preset.animation.equals(animation)?"attack":"";
    }
    String ridingClip() {
        if(ride!=null) return ride;
        if("steve".equals(appearance)) return "animation.steve.sit";
        return NpcPreset.find(geometry)!=null?"sit":"";
    }
    public Visual visual() { return visual(idle); }
    Visual visual(String idle) { return new Visual(appearance, vanilla, geometry, animation, texture, idle, idleSeconds, walk, ridingClip(), hideName ? "" : name, hideTitle ? "" : title, nameOffset,(float)bound(modelScale,1,.1,20),mainPose,offPose,"steve".equals(appearance)?skin:null); }
    static List<String> sequence(String group) {
        return java.util.Arrays.stream(text(group,1290).split("[,，]")) .map(String::trim).filter(s -> !s.isEmpty()).limit(8).map(s -> text(s,160)).toList();
    }
    public NpcConfig clean() {
        protection=oneOf(protection,"NORMAL","INVINCIBLE","PLAYERS");
        if(pushing==null) pushing=switch(protection) { case "INVINCIBLE" -> "NONE";case "PLAYERS" -> "EXCEPT_PLAYERS";default -> "ALL";};
        pushing=oneOf(pushing,"ALL","NONE","EXCEPT_PLAYERS");
        attributes=list(attributes,32,Stat::clean);
        modelScale=bound(modelScale,1,.1,20);
        openingQuest=key(openingQuest);openingNew=key(openingNew);openingActive=key(openingActive);openingDone=key(openingDone);
        if(route==null) route=new NpcRoute();
        route.clean();
        yaw = Double.isFinite(yaw) ? net.minecraft.util.Mth.wrapDegrees(yaw) : 0;
        nameOffset = bound(nameOffset,0,-16,64);
        finale = String.join(",",sequence(finale));
        name = text(name, 64); if (NpcText.plain(name).isBlank()) name = "NPC"; title = text(title, 60);
        if(NpcText.plain(title).isBlank()) title="";
        appearance = oneOf(appearance, "steve", "vanilla", "geo");
        if (skin!=null && skin.unpack()==null) skin=null;
        vanilla = id(vanilla); geometry = id(geometry); animation = id(animation); texture = id(texture);
        color = oneOf(color, "PURPLE", "PINK", "BLUE", "RED", "GREEN", "YELLOW", "WHITE");
        creature = oneOf(creature, "NORMAL", "UNDEAD", "ARTHROPOD", "AQUATIC", "ILLAGER");
        movement = oneOf(movement, "GROUND", "FLY", "BOTH");
        idle = String.join(",",sequence(idle)); idleSeconds=limit(idleSeconds,0,3600); walk = text(walk, 160).trim(); ride=text(ridingClip(),160).trim();
        attack=text(attackClip(),160).trim();
        health = bound(health, 20, 1, 1024); damage = bound(damage, 3, 0, 100);
        speed = bound(speed, .25, .01, 1); range = bound(range, 2.4, 1, 12); attacks = bound(attacks, 1, .1, 10);
        cooldown = limit(cooldown, 1, 86400); deathXp = limit(deathXp, 0, 5000); lootRolls = limit(lootRolls, 0, 16);
        head = itemText(head); chest = itemText(chest); legs = itemText(legs); feet = itemText(feet); main = itemText(main); off = itemText(off);
        loot = list(loot, 24, Loot::clean); trades = list(trades, 24, Trade::clean);
        faction = factionKey(faction);
        if (preset(faction)) selectPreset(faction);
        else enemies = text(enemies, 512);
        biomes = text(biomes, 1024);
        weight = limit(weight, 1, 1000); minLight = limit(minLight, 0, 15); maxLight = limit(maxLight, minLight, 15);
        opening = key(opening); dialogue = list(dialogue, 24, Node::clean); quests = list(quests, 24, Quest::clean);
        return this;
    }
    public Node node(String id) { return dialogue.stream().filter(n -> n.id.equals(id)).findFirst().orElse(null); }
    public Quest quest(String id) { return quests.stream().filter(q -> q.id.equals(id)).findFirst().orElse(null); }
    public static NpcConfig parse(String json) {
        if (json == null || json.length() > MAX_JSON) return null;
        try { var data = JSON.fromJson(json, NpcConfig.class); return data == null ? null : data.clean(); }
        catch (RuntimeException | StackOverflowError ex) { return null; }
    }
    public static <T> List<T> list(List<T> input, int max, Consumer<T> clean) {
        var result = new ArrayList<T>();
        if (input != null) input.stream().filter(Objects::nonNull).limit(max).forEach(it -> { clean.accept(it); result.add(it); });
        return result;
    }
    public static String text(String s, int max) { return s == null ? "" : s.substring(0, Math.min(s.length(), max)); }
    public static String key(String s) { return text(s, 48).trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.-]", ""); }
    public static String id(String s) {
        if (s == null || s.isBlank()) return "";
        String value = text(LegacyIds.migrate(s.trim()), 220);
        return Objects.toString(ResourceLocation.tryParse(value), "");
    }
    public static String oneOf(String s, String... allowed) { for (String a : allowed) if (a.equals(s)) return a; return allowed[0]; }
    public static int limit(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    public static double bound(double v, double fallback, double min, double max) { return Double.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback; }
    public static ItemStack stack(String id, int amount) {
        var loc = ResourceLocation.tryParse(id);
        if (id.isEmpty() || loc == null) return ItemStack.EMPTY;
        return BuiltInRegistries.ITEM.getOptional(loc).map(item -> {
            var stack = new ItemStack(item, amount);
            stack.limitSize(stack.getMaxStackSize());
            return stack;
        }).orElse(ItemStack.EMPTY);
    }
}
