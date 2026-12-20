package cn.blockforge.generated.npcgeckolibnpcgeckoli;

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
    public String vanilla = "minecraft:zombie", geometry = "", animation = "", texture = "";
    public boolean boss = false, hideName, hideTitle;
    public double nameOffset;
    public boolean rotate = true, facePlayer = true, returnHome;
    public double yaw;
    public String protection = "NORMAL";
    public NpcRoute route = new NpcRoute();
    public String finale = "";
    public String color = "PURPLE";
    public String creature = "NORMAL", movement = "GROUND", idle = "animation.steve.idle", walk = "animation.steve.walk";
    public boolean noEffects = false, noSuffocate = false, sunburn = false, aggressive = false, respawn = true;
    public double health = 20, damage = 3, speed = 0.25, range = 2.4, attacks = 1;
    public int cooldown = 30;
    public String head = "", chest = "", legs = "", feet = "", main = "", off = "";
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
    public List<Node> dialogue = new ArrayList<>();
    public List<Quest> quests = new ArrayList<>();
    public List<Trade> trades = new ArrayList<>();

    public static NpcConfig fresh() {
        NpcConfig config = new NpcConfig();
        config.dialogue.add(new Node());
        return config;
    }

    public static final class Reward {
        public String item = "", advancement = "";
        public int count = 1, xp = 0, factionFavor = 0, npcFavor = 0;
        void clean() { item = id(item); advancement = id(advancement); count = limit(count, 1, 64); xp = limit(xp, 0, 5000);
            factionFavor = limit(factionFavor, -1000, 1000); npcFavor = limit(npcFavor, -1000, 1000); }
    }
    public static final class Loot {
        public String item = "minecraft:emerald";
        public int count = 1, chance = 100, weight = 0;
        void clean() { item = id(item); count = limit(count, 1, 64); chance = limit(chance, 0, 100); weight = limit(weight, 0, 1000); }
    }
    public static final class Trade {
        public String cost = "minecraft:emerald", result = "minecraft:bread";
        public int costCount = 1, resultCount = 1, uses = 12;
        void clean() { cost = id(cost); result = id(result); costCount = limit(costCount, 1, 64); resultCount = limit(resultCount, 1, 64); uses = limit(uses, 1, 999); }
    }
    /** The first condition keeps its r4 field names. ACTIVE spans both in-progress states. */
    public static class Gate {
        public String gate = "", when = "ANY";
        static final String[] MASKS = {"NONE","NEW","INCOMPLETE","NEW_INCOMPLETE","READY","NEW_READY",
            "ACTIVE","UNFINISHED","DONE","NEW_DONE","INCOMPLETE_DONE","NOT_READY","READY_DONE",
            "NOT_INCOMPLETE","STARTED","ALL"};
        static final String[] LABELS = {"请选择状态","未接取","尚未达标","未接或未达标","达标待交付","未接或待交付",
            "已接取","未完成","已完成","未接或已完成","未达标或已完成","除待交付外","待交付或已完成",
            "除未达标外","接取后全部","全部状态"};
        int mask() { return Math.max(0,java.util.Arrays.asList(MASKS).indexOf(when)); }
        void cleanGate() {
            gate=key(gate);
            if("ANY".equals(when)) gate="";
            else when=MASKS[mask()];
        }
    }
    public static class Line extends Gate {
        public String sound = "";
        // Null on ordinary lines to keep large old dialogue files within the packet limit.
        public List<Gate> more;
        public Boolean anyQuest;
        int conditionCount() { return when.equals("ANY")?0:1+(more==null?0:more.size()); }
        Gate condition(int i) { return i==0?this:more.get(i-1); }
        void addGate(String id) {
            Gate g=this;
            if(conditionCount()!=0) {
                if(more==null) more=new ArrayList<>();
                g=new Gate(); more.add(g);
            }
            g.gate=id; g.when="NONE";
        }
        void removeGate(int i) {
            if(i==0 && conditionCount()==1) {
                gate="";when="ANY";
                if(this instanceof Node n) n.intro=false;
            } else if(i==0) {
                var other=more.removeFirst(); gate=other.gate;when=other.when;
            } else more.remove(i-1);
            if(more!=null && more.isEmpty()) more=null;
            if(more==null) anyQuest=null;
        }
        boolean validGates(java.util.Set<String> ids) {
            var seen=new java.util.HashSet<String>();
            for(int i=0;i<conditionCount();i++) {
                Gate g=condition(i);
                if(!ids.contains(g.gate) || g.mask()==0 || !seen.add(g.gate)) return false;
            }
            return true;
        }
        void cleanLine() {
            sound=id(sound); cleanGate();
            more=when.equals("ANY")?null:list(more,23,Gate::cleanGate);
            if(more!=null && more.isEmpty()) more=null;
            if(more==null) anyQuest=null;
        }
    }
    public static final class Node extends Line {
        public boolean intro;
        public String id = "start", text = "你好，旅行者。", motion = "";
        public boolean leave = true;
        public List<Option> options = new ArrayList<>();
        void clean() { cleanLine(); id = key(id); text = text(text, 420); motion = text(motion,160).trim(); options = list(options, 8, Option::clean); }
    }
    public static final class Option extends Line {
        public String commands = "";
        public boolean repeat;
        public Point teleport;
        public String id = java.util.UUID.randomUUID().toString();
        public String label = "继续", next = "", quest = "", action = "NONE";
        public boolean trade = false;
        public String motion = "";
        public Reward reward = new Reward();
        void clean() {
            cleanLine(); commands = text(commands,1024).trim();
            if (teleport != null) teleport.clean();
            id = key(id); if (id.isBlank()) id = java.util.UUID.randomUUID().toString();
            motion = text(motion,160).trim(); label = text(label, 72); next = key(next); quest = key(quest); action = oneOf(action, "NONE", "ACCEPT", "COMPLETE");
            if (reward == null) reward = new Reward(); reward.clean(); }
    }
    public static final class Point {
        public String dimension = "minecraft:overworld";
        public double x, y = 64, z;
        void clean() { dimension = id(dimension); }
        boolean valid() {
            return !dimension.isEmpty() && Math.abs(x)<29999984 && Math.abs(z)<29999984 && Math.abs(y)<20000000;
        }
    }
    public static final class Goal {
        public String type = "KILL", target = "minecraft:zombie";
        public int count = 1, radius = 5;
        public Point point;
        public Goal() {}
        Goal(String type, String target, int count) { this.type=type; this.target=target; this.count=count; }
        void clean() {
            type = oneOf(type,"INVALID","ITEM","KILL","POSITION","STRUCTURE","BIOME","TALK");
            count = limit(count,1,type.equals("KILL") || type.equals("ITEM") ? 9999 : 1);
            radius = limit(radius,1,512);
            target = text(target,220).trim();
            if (type.equals("POSITION")) {
                target="";
                if (point!=null) point.clean();
            } else {
                point=null;
                if (!type.equals("TALK")) target=target.startsWith("#") ? "#"+id(target.substring(1)) : id(target);
            }
        }
        String key() {
            return type+":"+(point==null ? target : point.dimension+":"+point.x+":"+point.y+":"+point.z+":"+radius);
        }
    }
    public static final class Quest {
        public List<Goal> goals = new ArrayList<>();
        public String id = "quest", title = "旅途委托", description = "", item = "";
        public boolean npcOnly;
        public int count = 1;
        public Reward reward = new Reward();
        void clean() { id = key(id); title = text(title, 64); description = text(description, 320);
            if (goals == null) goals=new ArrayList<>();
            if (item!=null && !item.isBlank()) goals.addFirst(new Goal("ITEM",item,limit(count,1,64)));
            item=""; goals=list(goals,12,Goal::clean);
            if (reward == null) reward = new Reward(); reward.clean(); }
    }
    public record Visual(String appearance, String vanilla, String geometry, String animation, String texture, String idle, String walk, String name, String title, double offset) {}
    public Visual visual() { return new Visual(appearance, vanilla, geometry, animation, texture, idle, walk, hideName ? "" : name, hideTitle ? "" : title, nameOffset); }
    static List<String> sequence(String group) {
        return java.util.Arrays.stream(text(group,1290).split("[,，]")) .map(String::trim).filter(s -> !s.isEmpty()).limit(8).map(s -> text(s,160)).toList();
    }
    public NpcConfig clean() {
        protection=oneOf(protection,"NORMAL","INVINCIBLE","PLAYERS");
        if(route==null) route=new NpcRoute();
        route.clean();
        yaw = Double.isFinite(yaw) ? net.minecraft.util.Mth.wrapDegrees(yaw) : 0;
        nameOffset = bound(nameOffset,0,-16,64);
        finale = String.join(",",sequence(finale));
        name = text(name, 64); if (name.isBlank()) name = "NPC"; title = text(title, 60);
        appearance = oneOf(appearance, "steve", "vanilla", "geo");
        vanilla = id(vanilla); geometry = id(geometry); animation = id(animation); texture = id(texture);
        color = oneOf(color, "PURPLE", "PINK", "BLUE", "RED", "GREEN", "YELLOW", "WHITE");
        creature = oneOf(creature, "NORMAL", "UNDEAD", "ARTHROPOD", "AQUATIC", "ILLAGER");
        movement = oneOf(movement, "GROUND", "FLY", "BOTH");
        idle = text(idle, 160).trim(); walk = text(walk, 160).trim();
        health = bound(health, 20, 1, 1024); damage = bound(damage, 3, 0, 100);
        speed = bound(speed, .25, .01, 1); range = bound(range, 2.4, 1, 12); attacks = bound(attacks, 1, .1, 10);
        cooldown = limit(cooldown, 1, 86400); deathXp = limit(deathXp, 0, 5000); lootRolls = limit(lootRolls, 0, 16);
        head = id(head); chest = id(chest); legs = id(legs); feet = id(feet); main = id(main); off = id(off);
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
    public static String id(String s) { if(s!=null && s.startsWith(GeneratedMod.LEGACY+":")) s=GeneratedMod.MOD_ID+s.substring(GeneratedMod.LEGACY.length());
        return text(s, 220).isBlank() ? "" : Objects.toString(ResourceLocation.tryParse(text(s, 220).trim()), ""); }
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
