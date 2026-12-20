package cn.qszzhiyuan.qiying_npc;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import javax.imageio.ImageIO;
import software.bernie.geckolib.loading.json.raw.Model;
import software.bernie.geckolib.loading.json.typeadapter.KeyFramesAdapter;
import software.bernie.geckolib.loading.object.BakedAnimations;
import software.bernie.geckolib.loading.object.BakedModelFactory;
import software.bernie.geckolib.loading.object.GeometryTree;

public class EditorChecks {
    private static void check(boolean ok,String reason) {
        if(!ok) throw new AssertionError(reason);
    }

    private static java.io.InputStream resource(String id) {
        return Objects.requireNonNull(EditorChecks.class.getResourceAsStream("/assets/"+id.replace(':','/')),id);
    }

    private static void testPreset(NpcPreset preset) throws Exception {
        var config=NpcConfig.fresh();
        config.name="测试";
        var node=config.dialogue.getFirst();
        preset.apply(config);
        check(config.name.equals("测试") && node==config.dialogue.getFirst(),"Unrelated data changed");
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(config));
        check(copy!=null && config.visual().equals(copy.visual()) && NpcPreset.find(copy.geometry)==preset,"Save round trip");
        try(var geo=new InputStreamReader(resource(copy.geometry),StandardCharsets.UTF_8);
            var clip=new InputStreamReader(resource(copy.animation),StandardCharsets.UTF_8);
            var png=resource(copy.texture);
            var icon=resource(QiyingNpc.MOD_ID+":"+preset.portrait)) {
            var gson=KeyFramesAdapter.GEO_GSON;
            var model=gson.fromJson(geo,Model.class);
            var baked=new BakedModelFactory.Builtin().constructGeoModel(GeometryTree.fromModel(model));
            check(baked.getBone("head").isPresent(),preset.name);
            baked.getBone("hitbox").ifPresent(bone->{
                for(var cube:bone.getCubes()) for(var face:cube.quads()) check(face==null,"Visible hitbox");
            });
            var raw=JsonParser.parseReader(clip).getAsJsonObject().getAsJsonObject("animations");
            var animations=gson.fromJson(raw,BakedAnimations.class).animations();
            check(animations.keySet().equals(raw.keySet()),"Missing clip");
            check(animations.containsKey(copy.idle) && animations.containsKey(copy.walk),preset.name);
            check(ImageIO.read(png).getWidth()==128 && ImageIO.read(icon).getWidth()==48,"Texture");
            System.out.println(preset.name()+" "+animations.size()+" clips");
        }
    }

    private static void questChecks() {
        var c=NpcConfig.fresh();
        var task=new NpcConfig.Quest();
        c.quests.add(task);
        check(NpcEdits.hunt(c,c.dialogue.getFirst(),task).isEmpty(),"Build hunt");
        check(!NpcEdits.hunt(c,c.dialogue.getFirst(),task).isEmpty(),"Duplicate branch");
        check(NpcEdits.rename(c,true,task.id,"hunt").isEmpty(),"Rename hunt");
        var saved=NpcConfig.parse(NpcConfig.JSON.toJson(c));
        check(saved!=null,"Hunt roundtrip");
        var q=saved.quest("hunt");
        var start=saved.node(saved.opening); var report=saved.dialogue.get(1);
        check(q.npcOnly && q.goals.size()==3 && report.leave && report.gate.equals(q.id),"Hunt configuration");
        var id=java.util.UUID.randomUUID();
        var states=new net.minecraft.nbt.CompoundTag();
        var progress=new net.minecraft.nbt.CompoundTag();
        var alice=new QuestLogic(states,progress,id,saved,s->0);
        var bob=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),id,saved,s->0);
        alice.advance(q,g->true);
        check(alice.choices(start).equals(java.util.List.of(0)) && alice.choices(report).isEmpty(),"Only accept visible");
        check(alice.accept(q) && !alice.accept(q),"Single acceptance");
        check(alice.choices(start).equals(java.util.List.of(1)) && start.options.get(1).next.equals(report.id),"Progress question");
        check(alice.choices(report).equals(java.util.List.of(0)) && report.options.getFirst().label.equals("还没有"),"Incomplete");
        check(alice.inspect(q).counts().equals(java.util.List.of(0,0,0)),"No pre-credit");
        alice.advance(q,g->g.type.equals("KILL") && g.target.equals("minecraft:zombie"));
        alice.advance(q,g->g.target.equals("minecraft:skeleton"));
        check(!alice.complete(q,g->{}),"Early claim");
        check(bob.accept(q),"Second player");
        var resumed=new QuestLogic(states.copy(),progress.copy(),id,saved,s->0);
        resumed.advance(q,g->g.target.equals("minecraft:skeleton"));
        check(!resumed.inspect(q).ready(),"Village still needed");
        resumed.advance(q,g->g.type.equals("STRUCTURE") && g.target.equals("#minecraft:village"));
        check(resumed.inspect(q).counts().equals(java.util.List.of(1,2,1)),"Hunt counts");
        check(resumed.choices(report).equals(java.util.List.of(1)) && report.options.get(1).label.equals("杀掉了"),"Ready choice");
        check(resumed.complete(q,g->{throw new AssertionError();}) && !resumed.complete(q,g->{}),"Single completion");
        check(resumed.choices(start).equals(java.util.List.of(2)) && start.options.get(2).trade,"Trade unlocked");
        check(resumed.choices(report).isEmpty() && resumed.resolve(report.id)==start,"Hidden branch");
        check(bob.choices(report).equals(java.util.List.of(0)) && bob.inspect(q).counts().equals(java.util.List.of(0,0,0)),"Progress isolated");
        report.intro=true;
        check(resumed.resolve(start.id)==start && bob.resolve(start.id)==report,"Conditional opening");
        NpcEdits.deleteQuest(saved,q);
        check(report.when.equals("ANY") && !report.intro && start.options.get(2).gate.isEmpty(),"Clean conditions");
        var old=NpcConfig.parse("""
            {"quests":[{"id":"fetch","item":"minecraft:apple","count":3}]}
            """);
        check(old.rotate && old.facePlayer && !old.returnHome,"Default AI for legacy saves");
        old.rotate=false; old.yaw=450;old.facePlayer=false;old.returnHome=true;
        var ai=NpcConfig.parse(NpcConfig.JSON.toJson(old));
        check(ai.yaw==90 && !ai.rotate && !ai.facePlayer && ai.returnHome,"AI preferences roundtrip");
        var fetch=old.quest("fetch");
        check(fetch.item.isEmpty() && fetch.goals.size()==1 && fetch.goals.getFirst().count==3,"r3 item migration");
        check(NpcConfig.parse(NpcConfig.JSON.toJson(old)).quest("fetch").goals.size()==1,"No duplicate import");
        fetch.goals.add(new NpcConfig.Goal("TALK",id.toString(),1));
        fetch.goals.add(new NpcConfig.Goal("BIOME","minecraft:plains",1));
        var pos=new NpcConfig.Goal("POSITION","",1); pos.point=new NpcConfig.Point();fetch.goals.add(pos);
        int[] apples={3};
        var player=new QuestLogic(states,progress,id,old,k->apples[0]);
        player.accept(fetch);
        check(!player.complete(fetch,g->apples[0]-=g.count) && apples[0]==3,"No partial debit");
        player.advance(fetch,g->true);
        apples[0]=2;check(!player.inspect(fetch).ready(),"Inventory rechecked");
        apples[0]=3; check(player.complete(fetch,g->apples[0]-=g.count) && apples[0]==0,"Combined delivery");
        for(String skin:java.util.List.of("steve","geo","vanilla")) {
            c.appearance=skin;c.hideName=true;c.title="药师";
            check(c.visual().name().isBlank() && c.visual().title().equals("药师"),"Independent name hiding");
        }
        var n=c.dialogue.getFirst(); n.sound="minecraft:entity.villager.yes";
        var o=n.options.getFirst();o.commands="give @s minecraft:apple 1\\nsay hello";o.sound="qiying_local:voice";
        o.teleport=new NpcConfig.Point();o.teleport.x=123.5;
        var clone=NpcConfig.parse(NpcConfig.JSON.toJson(c)).dialogue.getFirst();
        var copy=clone.options.getFirst();
        check(copy.commands.equals(o.commands) && copy.teleport.valid() && copy.teleport.x==123.5 && copy.sound.equals(o.sound) && clone.sound.equals(n.sound),"Option effects");
        System.out.println("Quest checks passed: two players, goal persistence, gates, completion, trade, migration");
    }

    private static void routeChecks() {
        var config=NpcConfig.fresh();
        var q=new NpcConfig.Quest();
        q.goals.add(new NpcConfig.Goal("ITEM","minecraft:apple",1));
        var second=new NpcConfig.Quest(); second.id="visit";
        config.quests.add(q);config.quests.add(second);
        var node=config.dialogue.getFirst();
        node.addGate(q.id);node.when="UNFINISHED";node.intro=true;
        node.addGate(second.id);node.condition(1).when="READY";
        var choice=new NpcConfig.Option();
        choice.addGate(q.id);choice.when="UNFINISHED";node.options.add(choice);
        var route=config.route;
        route.mode="QUEST";route.quest=q.id;route.dimension="minecraft:overworld";
        route.points.add(new NpcRoute.Waypoint(0,64,0));route.points.add(new NpcRoute.Waypoint(12,64,3));
        config.protection="PLAYERS";
        var saved=NpcConfig.parse(NpcConfig.JSON.toJson(config));
        check(saved.route.personal() && saved.route.points.equals(route.points) && saved.protection.equals("PLAYERS"),"Route and protection");
        var profile=java.util.UUID.randomUUID();int[] items={0};
        var a=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),profile,saved,k->items[0]);
        var b=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),profile,saved,k->0);
        var n=saved.dialogue.getFirst();var o=n.options.getFirst();
        check(!a.visible(n) && a.visible(o) && !route.atB(a),"New state / AND");
        n.anyQuest=true;check(a.visible(n),"OR");n.anyQuest=null;
        a.accept(second);check(a.visible(n),"Multiple conditions satisfied");
        a.accept(q);check(route.atB(a) && !route.atB(b) && a.visible(o),"Independent destinations");
        route.stage="READY";check(!route.atB(a),"Wait for ready state");
        items[0]=1;
        check(route.atB(a) && a.visible(o) && a.visible(n),"Ready still unfinished");
        check(a.complete(q,g->items[0]--),"Submit");
        check(!route.atB(a) && !a.visible(n) && !a.visible(o) && b.visible(o),"Return and hide");
        for(int mask=1;mask<=15;mask++) {
            o.when=NpcConfig.Gate.MASKS[mask];
            check(a.visible(o)==((mask&8)!=0) && b.visible(o)==((mask&1)!=0),"State mask "+mask);
        }
        check(NpcEdits.rename(saved,true,"quest","delivery").isEmpty() && saved.route.quest.equals("delivery") && n.gate.equals("delivery"),"Rename routed quest");
        NpcEdits.deleteQuest(saved,saved.quest("delivery"));
        check(n.conditionCount()==1 && n.gate.equals("visit") && n.intro && !saved.route.enabled(),"Remove primary gate and disable route");
        NpcEdits.deleteQuest(saved,saved.quest("visit"));
        check(n.conditionCount()==0 && !n.intro,"Remove last gate");
        var legacy=NpcConfig.parse("""
            {"geometry":"npc_geckolib_npc_geckoli:geo/steve.geo.json","dialogue":[{"when":"ACTIVE","gate":"quest"}]}
            """);
        check(legacy.geometry.equals("qiying_npc:geo/steve.geo.json") && legacy.dialogue.getFirst().mask()==6
            && !legacy.route.enabled() && legacy.protection.equals("NORMAL"),"Namespace and old condition");
        check(NpcConfig.id("  " + LegacyIds.NAMESPACE + ":textures/guard.png ").equals("qiying_npc:textures/guard.png"),
            "Old texture namespace");
        String unrelated = LegacyIds.NAMESPACE + "_custom:geo/guard.geo.json";
        check(NpcConfig.id(unrelated).equals(unrelated) && NpcConfig.id("minecraft:apple").equals("minecraft:apple")
            && NpcConfig.id(null).isEmpty() && NpcConfig.id(" ").isEmpty(), "Keep unrelated namespaces and empty IDs");
        System.out.println("Route, multiple states, AND/OR, protection and old namespace passed");
    }
    private static void localFiles() throws Exception {
        var root=java.nio.file.Files.createTempDirectory(java.nio.file.Path.of("."),"npc-assets-");
        try {
            var type=net.minecraft.server.packs.PackType.CLIENT_RESOURCES;
            var info=new net.minecraft.server.packs.PackLocationInfo("test",net.minecraft.network.chat.Component.literal("test"),net.minecraft.server.packs.repository.PackSource.DEFAULT,java.util.Optional.empty());
            var preset=NpcPreset.MOON;
            for(String[] row:new String[][]{{"models/法师.geo.json",preset.geometry},{"geo/guard.json",preset.geometry},{"animations/法师.json",preset.animation},{"textures/法师.png",preset.texture}}) {
                var file=root.resolve(row[0]);java.nio.file.Files.createDirectories(file.getParent());
                try(var stream=resource(row[1])) {java.nio.file.Files.copy(stream,file);}
            }
            var sound=root.resolve("sounds/voice/hello.ogg");
            java.nio.file.Files.createDirectories(sound.getParent());
            java.nio.file.Files.write(sound,new byte[]{79,103,103,83});
            var pack=new LocalPack(info,root);
            var results=new java.util.ArrayList<String>();
            for(var dir:java.util.List.of("geo","animations","textures","sounds"))
                pack.listResources(type,LocalPack.NS,dir,(key,value)->results.add(key.toString()));
            check(results.size()==5 && results.contains("qiying_local:geo/guard.geo.json"),"Local files");
            check(results.stream().filter(x->LocalPack.label(x,"").equals("法师")).count()==3,"Chinese names");
            var key=net.minecraft.resources.ResourceLocation.parse("qiying_local:sounds.json");
            try(var stream=pack.getResource(type,key).get()) {
                var events=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                check(events.has("voice/hello"),"Sound event generation");
            }
            System.out.println("Local resource index and sound definitions passed");
        } finally {
            try(var files=java.nio.file.Files.walk(root)) {
                for(var file:files.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.delete(file);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (String tool : java.util.List.of("npc_editor", "npc_pathfinder")) {
            check(EditorChecks.class.getResource("/data/" + QiyingNpc.MOD_ID + "/recipe/" + tool + ".json") == null,
                "Unexpected crafting recipe for administrator tool " + tool);
        }
        var c=NpcConfig.fresh();
        var n=c.dialogue.getFirst();
        var q=new NpcConfig.Quest();
        c.quests.add(q);
        check(NpcEdits.link(n,q).isEmpty() && n.options.size()==2,"Link");
        check(!NpcEdits.link(n,q).isEmpty() && n.options.size()==2,"Duplicate link");
        var o=n.options.getFirst();
        o.next=n.id;
        check(NpcEdits.rename(c,false,n.id,"intro").isEmpty() && c.opening.equals("intro") && o.next.equals("intro"),"Rename node");
        check(NpcEdits.rename(c,true,q.id,"help").isEmpty() && n.options.stream().allMatch(it->it.quest.equals("help")),"Rename task");
        check(!NpcEdits.rename(c,true,q.id,"").isEmpty() && q.id.equals("help"),"Empty id");
        var other=new NpcConfig.Node();
        c.dialogue.add(other);
        check(!NpcEdits.rename(c,false,n.id,other.id).isEmpty(),"Duplicate id");
        for(int i=0;i<7;i++) other.options.add(new NpcConfig.Option());
        check(!NpcEdits.link(other,q).isEmpty() && other.options.size()==7,"Atomic limit");
        other.options.getFirst().next=n.id;
        NpcEdits.deleteQuest(c,q);
        check(o.quest.isEmpty() && o.action.equals("NONE"),"Clear binding");
        NpcEdits.deleteNode(c,n);
        check(c.opening.equals(other.id) && other.options.getFirst().next.isBlank(),"Clear jump");
        check(NpcPreset.values().length==10,"Preset count");
        for(var preset:NpcPreset.values()) testPreset(preset);
        questChecks(); routeChecks(); localFiles();
    }
}
