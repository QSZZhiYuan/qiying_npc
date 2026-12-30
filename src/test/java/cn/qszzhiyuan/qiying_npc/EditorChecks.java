package cn.qszzhiyuan.qiying_npc;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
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
            check(baked.getBone("head").isPresent(),preset.nameKey);
            baked.getBone("hitbox").ifPresent(bone->{
                for(var cube:bone.getCubes()) for(var face:cube.quads()) check(face==null,"Visible hitbox");
            });
            var raw=JsonParser.parseReader(clip).getAsJsonObject().getAsJsonObject("animations");
            var animations=gson.fromJson(raw,BakedAnimations.class).animations();
            check(animations.keySet().equals(raw.keySet()),"Missing clip");
            check(copy.attack.equals("attack") && animations.containsKey(copy.attack),"Attack clip saved");
            for(String bone:raw.getAsJsonObject(copy.attack).getAsJsonObject("bones").keySet())
                check(baked.getBone(bone).isPresent(),"Unknown attack bone "+bone);
            check(animations.containsKey(copy.idle) && animations.containsKey(copy.walk) && animations.containsKey(copy.visual().ride()),preset.nameKey);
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

    private static void favorChecks() {
        var cfg=NpcConfig.fresh();
        var start=cfg.dialogue.getFirst();
        var trade=new NpcConfig.Option();
        trade.trade=true;
        trade.personalFavor=new NpcConfig.FavorGate();
        trade.personalFavor.value=20;
        start.options.add(trade);
        var welcome=new NpcConfig.Node();
        welcome.id="welcome";welcome.intro=true;
        welcome.factionFavor=new NpcConfig.FavorGate();
        welcome.factionFavor.value=-5;
        welcome.factionFavor.comparison=NpcConfig.Comparison.AT_MOST;
        cfg.dialogue.add(welcome);
        var saved=NpcConfig.parse(NpcConfig.JSON.toJson(cfg));
        var profile=java.util.UUID.randomUUID();
        var favor=new net.minecraft.nbt.CompoundTag();
        var a=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),favor,profile,saved,s->0);
        var b=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),profile,saved,s->0);
        var node=saved.node("start");
        var option=node.options.getFirst();
        check(option.validGates(java.util.Set.of()) && option.questCount()==0 && a.choices(node).isEmpty(),"Favor without tasks");
        favor.putInt("npc:"+profile,19);
        check(!a.visible(option),"Below threshold");
        favor.putInt("npc:"+profile,20);
        check(a.choices(node).equals(java.util.List.of(0)) && !b.visible(option),"Individual favor at threshold");
        favor.putInt("faction:"+saved.faction,-5);
        check(a.resolve(saved.opening)==saved.node("welcome") && b.resolve(saved.opening)==node,"Faction intro by player");
        var q=new NpcConfig.Quest();
        saved.quests.add(q);
        option.addGate(q.id);option.when="ACTIVE";
        check(!a.visible(option),"Favor AND quest");
        option.anyQuest=true;
        var roundTrip=NpcConfig.parse(NpcConfig.JSON.toJson(saved)).node("start").options.getFirst();
        check(a.visible(roundTrip) && !b.visible(roundTrip),"Persisted favor OR quest");
        b.accept(q);
        check(b.visible(roundTrip),"Quest satisfies OR");
        var intro=saved.node("welcome");
        intro.addGate(q.id);intro.when="DONE";
        NpcEdits.deleteQuest(saved,q);
        check(intro.intro && a.resolve(saved.opening)==intro && a.visible(option) && !b.visible(option),"Remove task, retain favor");
        option.clearConditions();
        check(option.conditionCount()==0 && b.visible(option),"Clear all conditions");
        var colored=NpcText.styled("&6旅人&A林&r风");
        check(colored.getString().equals("旅人林风") && colored.getSiblings().getFirst().getStyle().getColor().getValue()==0xffaa00
            && colored.getSiblings().getLast().getStyle().getColor()==null && NpcText.plain("&&a &z").equals("&a &z"),"Color and reset");
        System.out.println("Personal and faction favor, combined conditions and name colors passed");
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
    private static void roundTripChecks() {
        var route=NpcConfig.parse("""
            {"route":{"mode":"QUEST","quest":"trip","dimension":"minecraft:overworld",
             "points":[{"x":0,"y":65,"z":0},{"x":6,"y":65,"z":4},{"x":12,"y":65,"z":0}]}}
            """).route;
        check(!route.instant() && route.travel.equals("WALK") && route.stage.equals("ACTIVE"),"Legacy walking defaults");
        var t=new net.minecraft.nbt.CompoundTag();
        var a=net.minecraft.world.phys.Vec3.atBottomCenterOf(route.points.getFirst().pos());
        var b=net.minecraft.world.phys.Vec3.atBottomCenterOf(route.points.getLast().pos());
        var midway=new net.minecraft.world.phys.Vec3(3.29,65,2.72);
        check(RouteActors.resumePosition(t,route,true).equals(a),"Walk from A even if task accepted elsewhere");
        RouteActors.savePosition(t,midway,route);
        check(RouteActors.resumePosition(t,route,true).equals(midway) && RouteActors.resumePosition(t,route,false).equals(midway),
            "Walking resumes in place on both legs");
        check(route.nextStep(0,true)==1 && route.nextStep(1,true)==2 && route.nextStep(2,false)==1 && route.nextStep(1,false)==0,"Ordered middle stops");
        var config=NpcConfig.fresh();config.route=route;
        var task=new NpcConfig.Quest();task.id="trip";task.goals.add(new NpcConfig.Goal("ITEM","minecraft:apple",1));
        config.quests.add(task);
        int[] apples={0};
        var book=new QuestLogic(new net.minecraft.nbt.CompoundTag(),new net.minecraft.nbt.CompoundTag(),java.util.UUID.randomUUID(),config,k->apples[0]);
        route.travel="TELEPORT";
        var instant=NpcConfig.parse(NpcConfig.JSON.toJson(config)).route;
        check(instant.instant() && instant.nextStep(0,true)==2 && instant.nextStep(2,false)==0,"Teleport saves and skips intermediate stops");
        route.travel="WALK";
        check(!route.atB(book) && !instant.atB(book),"Before acceptance");
        book.accept(task);
        check(route.atB(book) && instant.atB(book) && RouteActors.resumePosition(t,instant,true).equals(b),"Outbound on acceptance");
        apples[0]=1;
        check(book.inspect(task).ready() && route.atB(book) && instant.atB(book),"Ready to hand in stays at B");
        check(book.complete(task,g->apples[0]--),"Submit round-trip quest");
        check(!route.atB(book) && !instant.atB(book) && RouteActors.resumePosition(t,instant,false).equals(a),"Return to A after completion");
        route.stage="DONE";
        check(route.atB(book),"Permanent B still available");
        check(route.idleAt(false,"idle").equals("idle") && route.idleAt(true,"idle").equals("idle"),"Old route falls back to AI");
        route.idleA="talk";route.idleB="lean_wall";
        var after=NpcConfig.parse(NpcConfig.JSON.toJson(config)).route;
        check(after.idleAt(false,"idle").equals("talk") && after.idleAt(true,"idle").equals("lean_wall"),"Endpoint idle selection");
        task.repeatable=true;
        check(book.accept(task) && after.atB(book) && book.abandon(task) && after.atB(book),"Permanent B survives replay");
        after.mode="OFF";
        check(after.idleAt(false,"idle").equals("idle"),"Disabled route restores normal idle");
        instant.mode="PATROL";
        check(!instant.instant(),"Patrol never uses quest teleport");
        System.out.println("Round trip: acceptance, ready, hand-in, intermediate waypoints, resume and teleport passed");
    }
    private static void stayOnAcceptChecks() {
        var cfg=NpcConfig.fresh();
        var q=new NpcConfig.Quest();q.repeatable=true;
        q.goals.add(new NpcConfig.Goal("ITEM","minecraft:apple",1));
        var catalog=new QuestCatalog();catalog.replace(List.of(q));
        var route=cfg.route;route.mode="QUEST";route.stage="ACCEPTED";route.quest=q.id;
        route.points.add(new NpcRoute.Waypoint(0,65,0));route.points.add(new NpcRoute.Waypoint(12,65,0));
        var walk=NpcConfig.parse(NpcConfig.JSON.toJson(cfg)).route;
        route.travel="TELEPORT";
        var jump=NpcConfig.parse(NpcConfig.JSON.toJson(cfg)).route;
        check(walk.staysAtB() && walk.stage.equals("ACCEPTED") && !walk.instant() && jump.instant(),"Save stay-on-accept routes");
        var first=new CompoundTag();var second=new CompoundTag();
        for(var data:List.of(first,second)) for(var key:QuestLogic.PLAYER_BUCKETS) data.put(key,new CompoundTag());
        int[] apples={0};
        java.util.function.Function<CompoundTag,QuestLogic> load=data->new QuestLogic(
            data.getCompound("QiyingQuest"),data.getCompound("QiyingProgress"),java.util.UUID.randomUUID(),cfg,k->apples[0])
            .global(catalog,data.getCompound("QiyingIssuers"),id->false).pastAttempts(data.getCompound(QuestLogic.PAST_ATTEMPTS));
        var a=load.apply(first);var b=load.apply(second);
        check(!walk.atB(a) && !jump.atB(a) && a.accept(q) && walk.atB(a) && jump.atB(a) && !walk.atB(b),"Personal departure on accept");
        check(a.abandon(q) && a.state(q)==0 && a.canAccept(q) && walk.atB(load.apply(first.copy())),"Abandon retains only the departure");
        QuestCommands.clear(first,q);
        check(!walk.atB(a) && a.accept(q) && jump.atB(a),"Reset clears the departure");
        apples[0]=1;
        check(a.inspect(q).ready() && walk.atB(a) && a.complete(q,g->apples[0]--),"Submit while outbound");
        check(walk.atB(load.apply(first.copy())) && jump.atB(a) && !jump.atB(b),"Stay at B after submission and reload");
        check(a.accept(q) && walk.atB(a) && a.abandon(q) && jump.atB(a),"Stay during replay");
        check(b.accept(q) && b.abandon(q) && jump.atB(b),"Separate second player");
        QuestCommands.clear(first,null);
        check(!walk.atB(load.apply(first)) && jump.atB(b),"Reset all is player-scoped");
        catalog.replace(List.of());catalog.purge(second);
        check(second.getCompound(QuestLogic.PAST_ATTEMPTS).isEmpty() && !jump.atB(b),"Delete removes departure history");
        System.out.println("Permanent B on acceptance, abandon, replay, reload, reset and deletion passed");
    }
    private static void globalChecks() {
        var issuer=java.util.UUID.randomUUID();
        var recipient=java.util.UUID.randomUUID();
        var first=NpcConfig.fresh();
        var second=NpcConfig.fresh();
        var tasks=new QuestCatalog();
        for(var config:java.util.List.of(first,second)) {
            var quest=new NpcConfig.Quest();
            quest.goals.add(new NpcConfig.Goal("ITEM","minecraft:apple",2));
            config.quests.add(quest);
            NpcEdits.link(config.dialogue.getFirst(),quest);
            config.route.quest=quest.id;
            tasks.migrate(config==first?issuer:recipient,config);
        }
        var q=tasks.get("quest");
        var other=tasks.get("quest_2");
        check(q.progressKey.equals(issuer+":quest") && other.progressKey.equals(recipient+":quest"),"Distinct legacy progress keys");
        check(first.quests.isEmpty() && second.quests.isEmpty() && second.route.quest.equals(other.id)
            && second.node("start").options.getFirst().gate.equals(other.id),"Legacy links redirected");
        var handIn=new NpcConfig.Option();handIn.label="给你";
        second.node("start").options.add(handIn);
        q.recipient=recipient.toString();q.option=handIn.id;q.clean();
        var data=new net.minecraft.nbt.CompoundTag();
        tasks.save(data);
        var loaded=new QuestCatalog();loaded.load(data);
        q=loaded.get(q.id);
        check(q.npcOnly && loaded.bound(recipient,handIn.id)==q && loaded.bound(issuer,handIn.id)==null
            && q.canSubmit(recipient.toString(),handIn.id) && !q.canSubmit(recipient.toString(),"other"),"Strict hand-in binding");
        var states=new net.minecraft.nbt.CompoundTag();
        var progress=new net.minecraft.nbt.CompoundTag();
        var owners=new net.minecraft.nbt.CompoundTag();
        int[] bag={1};
        var a=new QuestLogic(states,progress,issuer,first,k->bag[0]).global(loaded,owners,id->false);
        var b=new QuestLogic(states,progress,recipient,second,k->bag[0]).global(loaded,owners,id->true);
        states.putInt(recipient+":quest",2);
        check(QuestCatalog.issuer(owners,other).equals(recipient) && a.state(other)==2 && a.state(q)==0,"Restore old completed quest");
        check(a.accept(q) && !b.accept(q) && b.matches(q.id,2) && !b.complete(q,g->bag[0]-=g.count),"Shared acceptance with insufficient items");
        bag[0]=2;
        check(b.complete(q,g->bag[0]-=g.count) && bag[0]==0 && a.matches(q.id,8) && !a.complete(q,g->bag[0]--),"Cross-NPC hand-in exactly once");
        check(QuestCatalog.issuer(owners,q).equals(issuer),"Correct issuer");
        var follow=new NpcConfig.Quest();follow.id="next";
        follow.goals.add(new NpcConfig.Goal("QUEST",q.id,1));
        follow.goals.add(new NpcConfig.Goal("ADVANCEMENT","minecraft:story/root",1));
        follow.goals.add(new NpcConfig.Goal("CRAFT","minecraft:stick",4));
        var click=new NpcConfig.Goal("CLICK","minecraft:stone",2);
        click.button="LEFT";click.held="minecraft:stick";click.seconds=1.25;click.point=new NpcConfig.Point();
        click.point.x=-.2;click.point.z=3.8;
        follow.goals.add(click);follow.clean();
        check(click.point.x==-1 && click.point.z==3 && click.ticks()==25 && click.count==2,"Block and hold settings");
        var key=click.key();click.button="RIGHT";
        check(!click.key().equals(key),"Distinguish left and right clicks");
        var pair=java.util.List.of(q,follow);
        check(QuestCatalog.validDependencies(pair) && !QuestCatalog.validDependencies(java.util.List.of(follow)),"Prerequisites");
        q.goals.add(new NpcConfig.Goal("QUEST","next",1));
        check(!QuestCatalog.validDependencies(pair),"Prevent cycles");
        q.goals.removeLast();
        loaded.replace(pair);
        b.accept(follow);
        b.advance(follow,g->g.type.equals("CRAFT"),4);
        b.advance(follow,g->g.type.equals("CLICK"));
        check(b.inspect(follow).counts().equals(java.util.List.of(1,1,4,1)) && !b.inspect(follow).ready(),"Progress and previous advancement");
        b.advance(follow,g->g.type.equals("CLICK"));
        check(b.inspect(follow).ready() && !a.inspect(follow).ready(),"Check advancement at hand-in");
        var editor=NpcConfig.fresh();editor.quests.addAll(pair);
        NpcEdits.rename(editor,true,q.id,"renamed");
        loaded.replace(editor.quests);
        check(follow.goals.getFirst().target.equals("renamed") && b.inspect(follow).ready() && b.matches("renamed",8),"Stable IDs after rename");
        var route=second.route;route.mode="QUEST";route.quest="renamed";route.stage="DONE";route.arrival="talk";route.idleB="lean_wall";
        second.idle="idle,interact";second.idleSeconds=8;
        var again=NpcConfig.parse(NpcConfig.JSON.toJson(second));
        check(again.leashImmune && again.route.atB(b) && again.route.arrival.equals("talk") && again.route.idleB.equals("lean_wall")
            && again.visual().idleSeconds()==8 && NpcConfig.sequence(again.idle).size()==2,"Leash defaults, route and idle clips");
        check(NpcText.dialogue("你好@p，@p！","123").equals("你好123，123！")
            && NpcText.dialogue("你好@p","Alex").equals("你好Alex"),"Player name per conversation");
        String template="你好@p";
        check(NpcText.dialogue(template,"123").equals("你好123") && template.equals("你好@p"),"Preserve dialogue template");
        System.out.println("Global catalogue, migration, hand-in, dependency, block, route and player placeholder checks passed");
    }

    private static void chapterChecks() {
        var id=java.util.UUID.randomUUID();
        var config=NpcConfig.fresh();
        var first=new QuestCatalog.Chapter();first.title="序章";
        var second=new QuestCatalog.Chapter();second.title="白桦林";
        var q=new NpcConfig.Quest();q.chapter=first.id;
        q.goals.add(new NpcConfig.Goal("KILL","minecraft:zombie",2));
        var other=new NpcConfig.Quest();other.id="visit";other.chapter=first.id;
        var later=new NpcConfig.Quest();later.id="travel";later.chapter=second.id;
        var tasks=List.of(q,other,later);
        var chapters=List.of(first,second);
        var catalog=new QuestCatalog();
        catalog.replace(tasks,chapters);
        var player=new CompoundTag();
        var states=new CompoundTag();player.put("QiyingQuest",states);
        var progress=new CompoundTag();player.put("QiyingProgress",progress);
        var issuers=new CompoundTag();player.put("QiyingIssuers",issuers);
        var a=new QuestLogic(states,progress,id,config,k->0).global(catalog,issuers,k->false);
        var b=new QuestLogic(new CompoundTag(),new CompoundTag(),id,config,k->0).global(catalog,new CompoundTag(),k->false);
        check(a.unlocked(later),"No implicit order");
        second.prerequisite=first.id;
        check(QuestCatalog.validDependencies(tasks,chapters) && !a.accept(later),"Chapter gate");
        first.prerequisite=second.id;
        check(!QuestCatalog.validDependencies(tasks,chapters),"Chapter cycle");
        first.prerequisite="";
        q.goals.add(new NpcConfig.Goal("QUEST",later.id,1));
        check(!QuestCatalog.validDependencies(tasks,chapters),"Mixed quest/chapter cycle");
        q.goals.removeLast();
        var route=config.route;route.mode="QUEST";route.quest=q.id;
        check(a.accept(q) && b.accept(q) && route.atB(a),"Independent accepts");
        a.advance(q,g->true);b.advance(q,g->true);
        check(a.abandon(q) && !a.abandon(q) && !route.atB(a) && route.atB(b),"Personal abandon and route");
        check(!progress.contains(q.progressKey) && !issuers.contains(q.progressKey) && !states.contains(q.progressKey),"Abandon data");
        check(a.accept(q) && a.inspect(q).counts().equals(List.of(0)) && b.inspect(q).counts().equals(List.of(1)),"Reaccept from zero");
        a.advance(q,g->true,2);
        check(a.complete(q,g->{}) && !a.abandon(q) && !a.accept(later),"Completed record protected, whole chapter required");
        check(a.accept(other) && a.complete(other,g->{}) && a.accept(later) && !b.accept(later),"Independent chapter unlock");
        check(catalog.summary(states).getFirst().completed()==2,"Chapter journal counts");
        var disk=new CompoundTag();catalog.save(disk);
        var restored=new QuestCatalog();restored.load(disk);
        check(restored.chapters().getLast().prerequisite.equals(first.id) && restored.get(q.id).chapter.equals(first.id),"Chapter persistence");
        config.quests.addAll(tasks);
        var node=config.dialogue.getFirst();
        NpcEdits.link(node,q);
        node.addGate(q.id);node.when="ACTIVE";node.addGate(other.id);node.condition(1).when="DONE";
        later.goals.add(new NpcConfig.Goal("QUEST",q.id,1));
        NpcEdits.deleteQuest(config,q);
        check(!config.route.enabled() && later.goals.isEmpty() && node.questCount()==1 && node.gate.equals(other.id)
            && node.options.stream().allMatch(o->o.action.equals("NONE") && o.conditionCount()==0),"Cascade references only");
        restored.replace(config.quests,chapters);
        disk=new CompoundTag();restored.save(disk);
        var reloaded=new QuestCatalog();reloaded.load(disk);
        check(reloaded.retired(q.progressKey),"Remember offline cleanup");
        progress.putInt(q.progressKey,1);
        reloaded.purge(player);
        check(!states.contains(q.progressKey) && !issuers.contains(q.progressKey) && !progress.contains(q.progressKey)
            && states.getInt(other.progressKey)==2 && states.getInt(later.progressKey)==1,"Purge retired keys only");
        var replacement=new NpcConfig.Quest();
        check(q.id.equals(replacement.id) && !reloaded.retired(replacement.progressKey) && a.state(replacement)==0,"Fresh identity when reusing name");
        System.out.println("Chapter locks, abandonment, cascade and persisted player cleanup passed");
    }

    private static void workflowChecks() {
        var c=NpcConfig.fresh();
        var old=NpcConfig.parse("{\"protection\":\"INVINCIBLE\"}");
        check(old.pushing.equals("NONE") && old.visual().scale()==1f,"Legacy scale and pushing");
        old.modelScale=-1;old.pushing="ALL";
        check(old.clean().visual().scale()==.1f && old.pushing.equals("ALL"),"Pushable invincible NPC");
        old.modelScale=35;check(old.clean().visual().scale()==20f,"Upper scale limit");
        var q=new NpcConfig.Quest();q.category="委托";
        q.reward.item=RewardItems.HEALING;q.reward.count=2;
        q.startPlaque=false;
        var ch=new QuestCatalog.Chapter();ch.title="旅行";ch.plaque=false;q.chapter=ch.id;
        var goal=new NpcConfig.Goal("CLICK","minecraft:stone",3);
        goal.seconds=2;goal.progressBar=false;goal.point=new NpcConfig.Point();goal.point.x=-3.05;goal.point.z=10.6;
        q.goals.add(goal);q.clean();
        check(goal.point.x==-4 && goal.point.z==10 && !goal.progressBar && goal.ticks()==40,"Block coordinates and progress");
        var types=java.util.Map.of("委托",0x1188aa);
        var catalog=new QuestCatalog();
        check(QuestCatalog.validCategories(types,List.of(q)),"Custom category");
        catalog.replace(List.of(q),List.of(ch),types);
        var saved=new CompoundTag();catalog.save(saved);catalog=new QuestCatalog();catalog.load(saved);
        var task=catalog.get(q.id);
        check(catalog.marker(task)==0x1188aa && !task.startPlaque && task.finishPlaque && !catalog.chapter(task.chapter).plaque,"Category and plaques");
        check(task.reward.item.equals(RewardItems.HEALING) && task.reward.count==2,"Preserve item components");
        var one=new NpcConfig.Node();one.id="before";var two=new NpcConfig.Node();two.id="during";var three=new NpcConfig.Node();three.id="after";
        c.dialogue.addAll(List.of(one,two,three));c.openingQuest=task.id;c.openingNew=one.id;c.openingActive=two.id;c.openingDone=three.id;
        var data=new CompoundTag();var states=new CompoundTag();data.put("QiyingQuest",states);
        var book=new QuestLogic(states,new CompoundTag(),java.util.UUID.randomUUID(),c,key->0).global(catalog,new CompoundTag(),key->false);
        check(book.resolve(c.opening)==one && book.accept(task) && book.resolve(c.opening)==two,"Task opening while active");
        book.advance(task,g->true,3);
        check(book.resolve(c.opening)==two && book.complete(task,g->{}) && book.resolve(c.opening)==three,"Ready versus handed in");
        var previous=java.util.Map.of(task.id,task.progressKey);
        var renamed=NpcConfig.JSON.fromJson(NpcConfig.JSON.toJson(task),NpcConfig.Quest.class);renamed.id="renamed";
        catalog.replace(List.of(renamed));c.name="独立修改";NpcEdits.rebase(c,previous,catalog);
        check(c.openingQuest.equals(renamed.id) && c.name.equals("独立修改"),"Concurrent rename does not replace local NPC fields");
        data.putString(QuestTracker.KEY,task.progressKey);
        catalog.replace(List.of());catalog.purge(data);NpcEdits.rebase(c,java.util.Map.of(renamed.id,renamed.progressKey),catalog);
        check(c.openingQuest.isEmpty() && !data.contains(QuestTracker.KEY),"Remove retired opening and tracking");
        var route=c.route;route.points.add(new NpcRoute.Waypoint(1,2,3));
        route.shift(new net.minecraft.core.BlockPos(1,1,1),new net.minecraft.core.BlockPos(-4,60,2),"minecraft:overworld");
        check(route.points.getFirst().equals(new NpcRoute.Waypoint(-4,61,4)),"Shift copied route");
        System.out.println("Opening stages, category markers, tracking cleanup, concurrent edits, coordinates, scale and reward data passed");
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

    static void timeChecks() {
        var session=java.util.UUID.randomUUID();
        var start=new QuestTimers.Now(900,50,80,2,session,"overworld");
        for(boolean real:List.of(true,false)) {
            var g=new NpcConfig.Goal("WAIT","",1);
            g.timeValue=3;g.timeUnit="DAYS";g.realTime=real;
            var data=new CompoundTag();
            QuestTimers.sample(data,g,start,true);
            check(QuestTimers.elapsed(data,g)==1,"Acceptance day is day 1");
            var key=g.key();
            g.hint="等待旅人";
            check(g.key().equals(key),"Editing a label preserves progress");
            var other=java.util.UUID.randomUUID();
            data=data.copy();
            QuestTimers.sample(data,g,new QuestTimers.Now(2000,real?51:55,200,real?7:3,other,"nether"),true);
            check(QuestTimers.elapsed(data,g)==2 && data.getInt(key)==0,"Second day after reconnect");
            QuestTimers.sample(data,g,new QuestTimers.Now(3000,52,201,4,other,"nether"),true);
            check(data.getInt(key)==1,"Third day");
            g.timeValue=1;QuestTimers.sample(data,g,start,true);
            check(data.getInt(g.key())==1,"Day 1 completes immediately");
            g.timeUnit="MINUTES";
            QuestTimers.sample(data,g,start,true);
            QuestTimers.sample(data,g,new QuestTimers.Now(real?60899:999999,51,real?4500:1279,8,other,"end"),true);
            check(QuestTimers.elapsed(data,g)==59,"Just short of one minute");
            QuestTimers.sample(data,g,new QuestTimers.Now(60900,51,1280,8,other,"end"),true);
            check(data.getInt(g.key())==1,"Exactly one minute");
        }
        for(String type:List.of("POSITION","STRUCTURE","BIOME")) {
            var g=new NpcConfig.Goal(type,"minecraft:plains",1);
            g.timeValue=2;
            var data=new CompoundTag();
            for(int i=0;i<30;i++) QuestTimers.sample(data,g,new QuestTimers.Now(0,0,i,0,session,"a"),true);
            check(QuestTimers.elapsed(data,g)==1,"Stay in progress");
            QuestTimers.sample(data,g,start,false);
            check(QuestTimers.elapsed(data,g)==0,"Leaving breaks a stay");
            for(int i=30;i<60;i++) QuestTimers.sample(data,g,new QuestTimers.Now(0,0,i,0,session,"a"),true);
            QuestTimers.sample(data,g,new QuestTimers.Now(0,0,60,0,session,"b"),true);
            check(QuestTimers.elapsed(data,g)==0,"Changing dimension breaks a stay");
            for(int i=61;i<90;i++) QuestTimers.sample(data,g,new QuestTimers.Now(0,0,i,0,session,"b"),true);
            var reconnect=java.util.UUID.randomUUID();
            for(int i=90;i<130;i++) QuestTimers.sample(data,g,new QuestTimers.Now(0,0,i,0,reconnect,"b"),true);
            check(data.getInt(g.key())==0,"Rejoining breaks a stay");
            QuestTimers.sample(data,g,new QuestTimers.Now(0,0,130,0,reconnect,"b"),true);
            check(data.getInt(g.key())==1,"Uninterrupted stay");
        }
    }
    static void replayChecks() {
        var c=NpcConfig.fresh();var task=new NpcConfig.Quest();var next=new NpcConfig.Quest();
        next.id="follow";task.followUp=next.id;
        c.quests.addAll(List.of(task,next));
        var first=new QuestCatalog.Chapter();first.title="序章";task.chapter=first.id;
        var ch=new QuestCatalog.Chapter();ch.title="旅途";ch.prerequisite=first.id;next.chapter=ch.id;
        var chapters=List.of(first,ch);
        check(QuestCatalog.validDependencies(c.quests,chapters),"Follow-up across chapters");
        next.followUp=task.id;
        check(!QuestCatalog.validDependencies(c.quests,chapters),"Follow-up cycle");
        next.followUp="missing";
        check(!QuestCatalog.validDependencies(c.quests,chapters),"Dangling follow-up");
        next.followUp="";
        check(NpcEdits.rename(c,true,next.id,"after").isEmpty() && task.followUp.equals("after"),"Rename follow-up");
        next.goals.add(new NpcConfig.Goal("QUEST",task.id,1));
        task.goals.add(new NpcConfig.Goal("KILL","minecraft:zombie",1));
        var tasks=new QuestCatalog();tasks.replace(c.quests,chapters);
        var states=new CompoundTag();var progress=new CompoundTag();var issuers=new CompoundTag();
        var data=new CompoundTag();data.put("QiyingQuest",states);data.put("QiyingProgress",progress);data.put("QiyingIssuers",issuers);
        var issuer=java.util.UUID.randomUUID();
        var book=new QuestLogic(states,progress,issuer,c,x->0).global(tasks,issuers,a->false);
        NpcEdits.link(c.dialogue.getFirst(),task);
        var offer=c.dialogue.getFirst().options.getFirst();
        check(book.accept(task) && !book.visible(offer),"Hide active offer");
        book.advance(task,g->true);
        check(book.complete(task,g->{}) && !book.accept(task),"Non-repeatable by default");
        task.repeatable=true;
        check(book.visible(offer) && book.accept(task) && !book.accept(task) && !book.inspect(task).ready(),"Offer replay with fresh progress");
        check(tasks.chapterDone(first.id,states) && book.accept(next) && book.inspect(next).ready(),"Completed dependencies survive replay");
        check(book.abandon(task) && book.state(task)==2 && book.accept(task),"Abandon only this round");
        book.advance(task,g->true);
        check(book.complete(task,g->{}) && !book.complete(task,g->{}),"One claim per round");
        data.putString(QuestTracker.KEY,next.progressKey);
        var pending=new CompoundTag();pending.putString(task.progressKey,next.progressKey);data.put("QiyingFollowups",pending);
        QuestCommands.clear(data,task);
        check(book.state(task)==0 && book.state(next)==1 && !book.inspect(next).ready() && pending.isEmpty()
            && data.getString(QuestTracker.KEY).equals(next.progressKey),"Single reset is scoped");
        data.putInt("OtherData",5);QuestCommands.clear(data,null);
        check(data.getAllKeys().equals(java.util.Set.of("OtherData")),"Full reset preserves unrelated data");
        NpcEdits.deleteQuest(c,next);
        check(task.followUp.isEmpty(),"Delete follow-up reference");
    }

    private static void testGuidance() {
        var a=new GuideTool.Step(0,0,0);
        var c=new GuideTool.Step(12,0,0);
        var direct=new GuidePath(List.of(a,c));
        for(double x:new double[]{-4,0,1,1.125,2,6,7,11.8,12,19,4})
            check(Math.abs(direct.progress(new net.minecraft.world.phys.Vec3(x,1,1))-Math.clamp(x,0,12))<1e-6,"Continuous guide "+x);
        var turn=new GuidePath(List.of(a,a,c,new GuideTool.Step(12,4,8)));
        check(Math.abs(turn.progress(new net.minecraft.world.phys.Vec3(12,3,4))-(12+Math.sqrt(20)))<1e-6,"Stairs and bends");
        check(new GuidePath(List.of(a)).segments.isEmpty(),"Single endpoint");
        var crossing=new GuidePath(List.of(a,new GuideTool.Step(4,0,4),new GuideTool.Step(0,0,4),new GuideTool.Step(4,0,0)));
        crossing.progress(new net.minecraft.world.phys.Vec3(1,0,3));
        check(crossing.progress(new net.minecraft.world.phys.Vec3(2,0,2))>10,"Stay on current branch");

        String dim="minecraft:overworld",other="minecraft:the_nether";
        var old=NpcConfig.JSON.fromJson("""
            {"dimension":"minecraft:overworld","points":[{"x":12,"y":0,"z":0}],"color":123}
            """,GuideTool.Trail.class);
        check(old.mode()==GuideTool.Mode.PARTICLES && old.size()==GuideTool.Size.NORMAL
            && old.hideWithin()==1 && GuideArrow.aim(old,Vec3.ZERO,0)==null,"Legacy particle trail stays particle-only");
        var directArrow=new GuideTool.Trail(dim,List.of(c),123,GuideTool.Mode.DIRECT,GuideTool.Size.LARGE,2);
        check(GuideArrow.aim(directArrow,new Vec3(10,0,0),0)==null
            && GuideArrow.aim(directArrow,new Vec3(9.99,0,0),0)!=null,"Hide radius is inclusive");
        for(boolean first:List.of(true,false)) {
            for(int yaw:new int[]{0,45,90,180,-90,270,360}) {
                var offset=GuideArrow.frontOffset(yaw,first);
                double angle=Math.toRadians(yaw);
                var forward=new Vec3(-Math.sin(angle),0,Math.cos(angle));
                check(offset.length()>.5 && offset.normalize().distanceTo(forward)<1e-4,
                    "Arrow stays directly ahead at player yaw "+yaw+", first person="+first);
            }
        }
        for(var delta:List.of(new Vec3(0,10,0),new Vec3(0,-10,0),new Vec3(10,0,0),new Vec3(-10,0,0),
                new Vec3(0,0,10),new Vec3(0,0,-10),new Vec3(3100,-75,99))) {
            var arrow=directArrow.recordPoint(dim,new GuideTool.Step(delta.x,delta.y,delta.z));
            check(arrow.points().size()==1,"Direct retarget replaces endpoint");
            var aim=GuideArrow.aim(arrow,Vec3.ZERO,.73f);
            var forward=aim.orient(new org.joml.Matrix4f()).transformDirection(new org.joml.Vector3f(0,0,1));
            check(new Vec3(forward).distanceTo(delta.normalize())<1e-5,"3D arrow tip toward "+delta);
        }
        var mixed=new GuideTool.Trail(dim,List.of(a),456,GuideTool.Mode.BOTH,GuideTool.Size.SMALL,.5).recordPoint(dim,c);
        check(mixed.points().equals(List.of(a,c)) && GuideArrow.aim(mixed,Vec3.ZERO,0)!=null
            && mixed.recordPoint(other,c)==null,"Combined arrow uses route end, no cross-dimensional lines");
        var edited=new GuideTool.Trail(dim,mixed.points(),456,GuideTool.Mode.DIRECT,GuideTool.Size.SMALL,.5);
        var replacement=new GuideTool.Step(-7,22,4);
        check(edited.recordPoint(dim,replacement).points().equals(List.of(a,replacement))
            && mixed.points().equals(List.of(a,c)) && edited.recordPoint(other,replacement)==null,
            "Editing only the destination keeps the old draft and all intermediate points intact");
        check(directArrow.recordPoint(other,replacement).dimension().equals(other),
            "A single destination can move to another dimension");
        var q=new NpcConfig.Quest();
        var g1=new NpcConfig.Goal("KILL","minecraft:zombie",2);
        var g2=new NpcConfig.Goal("ITEM","minecraft:apple",1);
        q.goals.addAll(List.of(g1,g2));
        var guides=new GuideTool.Book();
        guides.paths.put(q.progressKey+"/"+g1.key(),directArrow);
        guides.paths.put(q.progressKey+"/"+g2.key(),mixed);
        var root=new CompoundTag();guides.save(root);
        var loaded=new GuideTool.Book();loaded.load(root);
        check(loaded.paths.equals(guides.paths),"Arrow settings and points persist");
        check(loaded.active(q,List.of(1,0),dim).equals(directArrow) && loaded.active(q,List.of(2,0),dim).equals(mixed)
            && loaded.active(q,List.of(1,0),dim).equals(directArrow),"First unfinished guide per viewer");
        check(loaded.active(q,List.of(2,1),dim)==null && loaded.active(q,List.of(0,0),other)==null
            && loaded.active(null,List.of(),dim)==null,"Finished, other dimension and untracked hide guides");
        var empty=new GuideTool.Trail(dim,List.of(),123,GuideTool.Mode.PARTICLES,GuideTool.Size.NORMAL,1);
        var glow=empty.highlightBlock(dim,BlockPos.ZERO);
        check(empty.empty() && !glow.empty() && glow.highlight()==0L && !glow.arrow()
            && glow.points().isEmpty() && old.highlight()==null,"Standalone highlight includes origin; legacy has none");
        var pos=new BlockPos(-44,-13,102);
        var both=mixed.highlightBlock(dim,pos);
        check(both.points().equals(mixed.points()) && BlockPos.of(both.recordPoint(dim,replacement).highlight()).equals(pos)
            && mixed.highlightBlock(other,pos)==null && glow.recordPoint(other,a)==null,"Guide and highlight share a dimension");
        guides.paths.put(q.progressKey+"/"+g1.key(),glow);
        guides.paths.put(q.progressKey+"/"+g2.key(),both);
        guides.save(root);
        var reload=new GuideTool.Book();reload.load(root);
        check(reload.highlighted(q,g1) && reload.active(q,List.of(0,0),dim).equals(glow)
            && reload.active(q,List.of(2,0),dim).equals(both) && reload.active(q,List.of(2,0),other)==null,
            "Standalone and combined highlights persist, switch and hide with the tracked objective");
        System.out.println("Guide modes, legacy data, forward anchor, six axes, radius, highlights, tracking and persistence passed");
    }
    private static void multiAcceptChecks() {
        var c=NpcConfig.fresh();
        var first=new NpcConfig.Quest();first.id="first";
        var second=new NpcConfig.Quest();second.id="second";
        var third=new NpcConfig.Quest();third.id="third";
        var intro=new QuestCatalog.Chapter();intro.title="开端";first.chapter=intro.id;
        var locked=new QuestCatalog.Chapter();locked.title="后续";locked.prerequisite=intro.id;third.chapter=locked.id;
        c.quests.addAll(List.of(first,second,third));
        var option=new NpcConfig.Option();option.action="ACCEPT";option.quest=first.id;
        c.dialogue.getFirst().options.add(option);
        var legacy=NpcConfig.parse(NpcConfig.JSON.toJson(c)).dialogue.getFirst().options.getFirst();
        check(legacy.taskIds().equals(List.of("first")) && legacy.additionalQuests==null,"Legacy accept binding");
        option.bindTasks(List.of("first","second","first","third"));
        option.clean();
        var saved=NpcConfig.parse(NpcConfig.JSON.toJson(c)).dialogue.getFirst().options.getFirst();
        check(saved.taskIds().equals(List.of("first","second","third")) && !saved.validTasks(java.util.Set.of("first","second")),
            "Ordered unique bindings and missing secondary task");
        var catalog=new QuestCatalog();catalog.replace(c.quests,List.of(intro,locked));
        var user=new QuestLogic(new CompoundTag(),new CompoundTag(),java.util.UUID.randomUUID(),c,id->0)
            .global(catalog,new CompoundTag(),id->false);
        check(user.offers(saved).equals(List.of(first,second)),"Skip locked tasks");
        check(user.accept(first) && user.offers(saved).equals(List.of(second)),"Skip active tasks");
        check(user.accept(second) && user.offers(saved).isEmpty(),"No tasks available");
        check(user.complete(first,g->{}) && user.offers(saved).equals(List.of(third)),"Unlock remaining offer");
        first.repeatable=true;
        check(user.offers(saved).equals(List.of(first,third)),"Replay without overwriting active task");
        check(NpcEdits.rename(c,true,"second","renamed").isEmpty() && option.taskIds().equals(List.of("first","renamed","third")),"Rename secondary");
        NpcEdits.deleteQuest(c,first);
        check(option.quest.equals("renamed") && option.action.equals("ACCEPT"),"Promote next after deletion");
        NpcEdits.remap(c,java.util.Map.of("third","renamed","renamed","third"));
        check(option.taskIds().equals(List.of("third","renamed")),"Swap references");
        NpcEdits.detach(c,java.util.Set.of("third","renamed"));
        check(option.action.equals("NONE") && option.taskIds().isEmpty(),"Clear last binding");
        System.out.println("Multi-accept, chapter lock, repeat, migration, rename, removal and validation passed");
    }
    private static void targetChecks() {
        var id=java.util.UUID.randomUUID();var other=java.util.UUID.randomUUID();
        var goal=new NpcConfig.Goal("TALK",id.toString(),1);
        String key=goal.key();
        goal.hint="交谈 · 2.2 格  雏克（当前）";goal.clean();
        check(goal.hint.equals("交谈 · 雏克") && key.equals(goal.key()),"Legacy picker hint");
        goal.hint="走 2.2 格  找雏克（当前）";goal.clean();
        check(goal.hint.equals("走 2.2 格  找雏克（当前）"),"Preserve custom hint");
        var pos=new net.minecraft.world.phys.Vec3(3,4,0);
        var range=NpcTargets.Range.nearby(net.minecraft.world.phys.Vec3.ZERO,pos,true);
        check(NpcLabels.distance(range.location()).equals("5.0 格") && NpcLabels.distance(NpcTargets.Range.nearby(pos,pos,false).location()).equals("约 0.0 格"),"Range formatting");
        var names=java.util.Map.of("range:"+id,range.location());
        check(NpcLabels.progress(goal,0,0,names).equals("5.0 格  0/1") && NpcLabels.progress(goal,1,0,names).equals("1/1"),"Pending distance only");
        var index=new NpcTargets();
        index.remember(id,id,"minecraft:overworld",pos);index.remember(id,other,"minecraft:overworld",pos);
        check(index.forget(id,id) && index.known(id),"Shared instance remains");
        var root=new CompoundTag();var profiles=new CompoundTag();root.put("Profiles",profiles);
        for(var profile:List.of(id,other)) {
            var data=new CompoundTag();data.putString("Config",NpcConfig.JSON.toJson(NpcConfig.fresh()));
            index.save(profile,data);profiles.put(profile.toString(),data);
        }
        var copy=NpcWorld.load(root,null);
        check(copy.selectable(id) && !copy.selectable(other) && copy.lookup(other)!=null,"Old archive and unloaded same-name profile");
        copy=NpcWorld.load(copy.save(new CompoundTag(),null),null);
        check(copy.selectable(id) && !copy.selectable(other),"Saved selection eligibility");
        check(index.forget(id,other) && !index.known(id),"Delete last instance");
        System.out.println("Archived NPCs, shared instances, unloaded targets, distance and custom text passed");
    }
    private static void commandChecks() {
        var c=NpcConfig.fresh();
        var o=new NpcConfig.Option(); c.dialogue.getFirst().options.add(o);
        var task=new NpcConfig.Quest();c.quests.add(task);
        o.commands="give @s minecraft:apple 1";
        check(NpcActions.fromEntity(c)==c && !NpcActions.hasConsole(c),"Old commands remain player commands");
        o.console=true;o.commands="give {player} minecraft:apple 1";
        task.commands="tag {uuid} add registered";task.console=true;
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(c));
        check(NpcActions.hasConsole(copy) && copy.quests.getFirst().console && copy.quests.getFirst().commands.equals(task.commands),"Console persistence");
        var untrusted=NpcActions.fromEntity(copy);
        check(!NpcActions.hasConsole(untrusted) && untrusted.quests.getFirst().commands.isEmpty()
            && untrusted.dialogue.getFirst().options.getFirst().commands.isEmpty() && NpcActions.hasConsole(copy),"Discard console commands from entity-only data");
        check(NpcActions.expand("give {player} {uuid} @p @s","Steve_1","id").equals("give Steve_1 id @p @s"),"Command player placeholders");
        check(NpcActions.expand("{player}","invalid name","id").equals("id"),"Fallback to UUID");
        check(NpcActions.valid("a\n".repeat(12)) && !NpcActions.valid("a\n".repeat(13)) && !NpcActions.valid("a".repeat(1025)),"Command limits");
        System.out.println("Player and console command persistence, trust, placeholders and limits passed");
    }
    private static void rewardChecks() {
        var c=NpcConfig.parse("""
            {"dialogue":[{"options":[{"reward":{"item":"minecraft:diamond","count":3,"xp":25,"npcFavor":6}}]}]}
            """);
        var r=c.dialogue.getFirst().options.getFirst().reward;
        check(r.hasReward() && r.size()==1 && r.count==3 && r.item.equals("minecraft:diamond")
            && !NpcConfig.JSON.toJson(r).contains("additionalItems"),"Legacy single reward");
        r.addItem();r.entry(1).item=RewardItems.HEALING;r.entry(1).count=2;
        r.addItem();r.entry(2).item="minecraft:emerald";r.entry(2).count=7;
        r.addItem();
        c.main="minecraft:diamond_sword[minecraft:damage=33]";
        c.head="minecraft:diamond_helmet[minecraft:damage=3]";
        var trade=new NpcConfig.Trade();trade.cost=RewardItems.HEALING;trade.result=c.main;c.trades.add(trade);
        var loot=new NpcConfig.Loot();loot.item=RewardItems.HEALING;c.loot.add(loot);
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(c));
        check(copy.main.equals(c.main) && copy.head.equals(c.head) && copy.trades.getFirst().cost.equals(trade.cost)
            && copy.trades.getFirst().result.equals(c.main) && copy.loot.getFirst().item.equals(loot.item),"Component inventory");
        var reward=copy.dialogue.getFirst().options.getFirst().reward;
        check(reward.size()==3 && reward.item.equals("minecraft:diamond") && reward.count==3
            && reward.entry(1).item.equals(RewardItems.HEALING) && reward.entry(1).count==2
            && reward.entry(2).item.equals("minecraft:emerald") && reward.entry(2).count==7,"Independent stacks");
        reward.removeItem(0);
        check(reward.size()==2 && reward.item.equals(RewardItems.HEALING) && reward.count==2
            && reward.xp==25 && reward.npcFavor==6,"Promote first item and preserve effects");
        reward.item="";reward.clean();
        check(reward.item.equals("minecraft:emerald") && reward.count==7 && reward.additionalItems==null,"Empty first item");
        reward.removeItem(0);check(reward.hasReward() && reward.count==1 && reward.item.isBlank(),"Keep non-item effects");
        reward.xp=reward.npcFavor=0;check(!reward.hasReward(),"No claim for empty reward");
        for(int i=0;i<30;i++) reward.addItem();
        check(reward.size()==NpcConfig.Reward.MAX_ITEMS,"Reward editor limit");
        reward.entry(2).item=RewardItems.HEALING;reward.entry(2).count=80;
        check(reward.hasReward(),"Later items count for claims");
        reward.clean();check(reward.count==64 && reward.size()==1,"Clean empty rows and limit amount");
        System.out.println("Legacy and multiple rewards, independent counts, first removal and equipment components passed");
    }
    private static void scopedKillChecks() {
        var basic=NpcConfig.JSON.fromJson("{\"type\":\"KILL\",\"target\":\"minecraft:zombie\"}",NpcConfig.Goal.class);
        basic.clean();
        check(basic.key().equals("KILL:minecraft:zombie") && basic.killArea.equals("ANY"),"Legacy kill progress key");
        var spot=new NpcConfig.Goal();
        spot.killArea="POSITION"; spot.point=new NpcConfig.Point(); spot.point.x=-12.5;spot.point.z=17;spot.radius=5;
        spot.clean();
        check(spot.inRadius("minecraft:overworld",-9.5,68,17) && !spot.inRadius("minecraft:overworld",-9.5,68.001,17)
            && !spot.inRadius("minecraft:the_nether",-12.5,64,17),"Inclusive spherical radius and dimension");
        var biome=new NpcConfig.Goal();
        biome.killArea="BIOME";biome.areaId="plains";biome.clean();
        var village=new NpcConfig.Goal();
        village.killArea="STRUCTURE";village.areaId="#minecraft:village";village.clean();
        var q=new NpcConfig.Quest();q.goals.addAll(List.of(basic,spot,biome,village));
        var cfg=NpcConfig.fresh();cfg.quests.add(q);
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(cfg)).quests.getFirst();
        check(copy.goals.get(1).point.x==-12.5 && copy.goals.get(2).areaId.equals("minecraft:plains")
            && copy.goals.get(3).areaId.equals("#minecraft:village"),"Preserve kill regions and tags");
        var book=new QuestLogic(new CompoundTag(),new CompoundTag(),java.util.UUID.randomUUID(),cfg,k->0);
        check(book.accept(q),"Accept area quest");
        book.advance(q,g->g==village || g==spot);
        check(book.inspect(copy).counts().equals(List.of(0,1,0,1)),"Distinct kills of same entity in separate regions");
        spot.radius++;
        village.areaId="minecraft:fortress";
        check(book.inspect(q).counts().equals(List.of(0,0,0,0)),"Changing region invalidates its own counter");
        spot.radius--;spot.target="minecraft:skeleton";
        check(!spot.key().equals(copy.goals.get(1).key()),"Location keys keep entity type");
        System.out.println("Scoped kills, boundary, dimension, tags, persistence and legacy progress passed");
    }
    private static void deadlineChecks() {
        var limit=new NpcConfig.Goal("LIMIT","",1);
        limit.timeValue=999999;limit.timeUnit="HOURS";limit.clean();
        check(limit.duration()==3599996400L && limit.retryOnTimeout,"Long hour limit");
        limit.timeValue=1;
        check(NpcLabels.score(limit,1,0).equals("剩余 1:00:00") && NpcLabels.score(limit,1,3599).equals("剩余 0:01"),"Countdown format");
        limit.timeUnit="MINUTES";check(limit.duration()==60,"Minute duration");
        var another=new NpcConfig.Goal("LIMIT","",1);
        another.timeValue=10;
        check(limit.key().equals(another.key()),"Reject a second limit even with a different duration");
        for(boolean repeat:List.of(false,true)) for(boolean retry:List.of(false,true)) {
            var cfg=NpcConfig.fresh();var q=new NpcConfig.Quest();cfg.quests.add(q);q.repeatable=repeat;
            limit.timeValue=2;limit.timeUnit="SECONDS";limit.retryOnTimeout=retry;
            q.goals.addAll(List.of(new NpcConfig.Goal(),new NpcConfig.Goal("ITEM","minecraft:apple",1),limit));
            var chapter=new QuestCatalog.Chapter();q.chapter=chapter.id;
            var catalog=new QuestCatalog();catalog.replace(List.of(q),List.of(chapter));
            var tag=new CompoundTag();catalog.save(tag);catalog.load(tag);
            check(catalog.get(q.id).deadline().retryOnTimeout==retry,"Retry setting persists");
            var states=new CompoundTag();var progress=new CompoundTag();var issuers=new CompoundTag();
            var player=new CompoundTag();player.put("QiyingQuest",states);player.put("QiyingProgress",progress);player.put("QiyingIssuers",issuers);
            var source=java.util.UUID.randomUUID();
            long[] now={1700000000000L};int[] consumed={0};
            var book=new QuestLogic(states,progress,new CompoundTag(),source,cfg,k->1,()->now[0]).global(catalog,issuers,k->false);
            var other=new QuestLogic(new CompoundTag(),new CompoundTag(),new CompoundTag(),source,cfg,k->1,()->now[0]);
            var option=new NpcConfig.Option();option.action="ACCEPT";option.quest=q.id;
            check(book.accept(q) && !book.accept(q) && book.offers(option).isEmpty(),"No refresh via double acceptance");
            now[0]+=500;
            check(other.accept(q),"Independent participant");
            book.advance(q,g->true);
            now[0]+=1499;
            check(book.inspect(q).ready() && !book.expire(q) && book.inspect(q).elapsed().getLast()==1L,"One millisecond left");
            var resumed=new QuestLogic(states.copy(),progress.copy(),new CompoundTag(),source,cfg,k->1,()->now[0]);
            now[0]++;
            check(!book.inspect(q).ready() && !book.complete(q,g->consumed[0]++) && !book.abandon(q)
                && consumed[0]==0 && resumed.expire(q) && book.expire(q) && !book.expire(q),"No late hand-in, abandon or duplicate timeout");
            check(!other.expire(q) && other.state(q)==1 && other.abandon(q) && other.canAccept(q),"Independent timers and voluntary abandon");
            check(!book.completed(q) && book.canAccept(q)==retry && book.offers(option).isEmpty()!=retry
                && !progress.contains(q.progressKey) && !issuers.contains(q.progressKey),"Failure does not credit completion");
            check(book.hasAccepted(q.id),"Timeout preserves departure whether retry is enabled or locked");
            if(!retry) {
                check(!book.accept(q),"No retry even for a repeatable quest");
                QuestCommands.clear(player,q);
            } else {
                for(int i=0;i<3;i++) {
                    check(book.accept(q) && book.inspect(q).counts().getFirst()==0 && book.inspect(q).elapsed().getLast()==0L,"New attempt starts empty");
                    now[0]+=2000;check(book.expire(q),"Repeat timeout");
                }
            }
            check(book.accept(q),"Retry or admin reset");
            book.advance(q,g->true);now[0]+=1999;
            check(book.complete(q,g->consumed[0]++) && consumed[0]==1 && book.completed(q)
                && book.canAccept(q)==repeat && book.offers(option).isEmpty()!=repeat,"Only success repeat flag controls successful run");
            if(repeat) {
                var replay=new QuestLogic(states,progress,new CompoundTag(),java.util.UUID.randomUUID(),cfg,k->1,()->now[0]).global(catalog,issuers,k->false);
                check(replay.accept(q) && !replay.inspect(q).ready(),"Replay reset");
                now[0]+=2000;
                check(replay.expire(q) && book.canAccept(q)==retry && book.state(q)==2 && catalog.chapterDone(chapter.id,states)
                    && QuestCatalog.issuer(issuers,q).equals(source),"Timeout preserves past completion, chapter and prior issuer");
            } else check(!book.accept(q),"No repeat after one success");
            catalog.replace(List.of());catalog.purge(player);
            check(states.isEmpty() && progress.isEmpty() && issuers.isEmpty(),"Delete removes failed and completed states");
        }
        System.out.println("All four timeout/repeat combinations, isolated clocks, reload, resets and exact deadline passed");
    }
    private static void silentDialogueChecks() {
        var id=java.util.UUID.randomUUID();
        var cfg=NpcConfig.fresh();
        var book=new QuestLogic(new CompoundTag(),new CompoundTag(),id,cfg,k->0);
        var node=cfg.dialogue.getFirst();
        check(!cfg.hasDialogue() && book.dialogue(cfg.opening,null,o->true)==null,"New NPC must be silent");
        node.text="  \n　";
        check(book.dialogue(cfg.opening,null,o->true)==null,"Whitespace and leave alone");
        node.editText("你好，@p");
        check(book.dialogue(cfg.opening,null,o->true).choices().isEmpty(),"Text-only line");
        node.personalFavor=new NpcConfig.FavorGate();
        check(book.dialogue(cfg.opening,null,o->true)==null,"No visible opening");
        node.personalFavor=null;
        node.text="";
        node.sound="minecraft:entity.villager.yes";
        check(book.dialogue(cfg.opening,null,o->true)!=null,"Voice-only line");
        node.sound=""; node.motion="@bow";
        check(book.dialogue(cfg.opening,null,o->true)!=null,"Motion-only line");
        node.motion="";
        var choice=new NpcConfig.Option();
        node.options.add(choice);
        check(book.dialogue(cfg.opening,null,o->true).choices().equals(List.of(0)),"Option-only menu");
        check(book.dialogue(cfg.opening,null,o->false)==null,"No usable options");
        var task=new NpcConfig.Quest();
        var talk=new NpcConfig.Goal("TALK",id.toString(),1);
        task.goals.add(talk); cfg.quests.add(task);
        choice.gate=task.id; choice.when="READY";
        check(book.accept(task) && book.dialogue(cfg.opening,null,o->true)==null,"Hidden hand-in");
        check(book.dialogue(cfg.opening,g->g==talk,o->book.inspect(task).ready())!=null,
            "A real conversation can unlock its own hand-in");
        check(!book.inspect(task).ready(),"Preview must not mutate progress");
        check(book.dialogue(cfg.opening,g->g==talk,o->false)==null && !book.inspect(task).ready(),
            "Unavailable option must not credit the visit");
        var blank=new NpcConfig.Node();blank.id="empty";cfg.dialogue.add(blank);
        check(book.dialogue(blank.id,null,o->true)==null,"End on empty destination");
        NpcEdits.deleteNode(cfg,blank); NpcEdits.deleteNode(cfg,node);
        check(book.dialogue(cfg.opening,null,o->true)==null,"Removed last paragraph");
        var old=NpcConfig.parse("""
            {"opening":"start","dialogue":[{"id":"start","text":"你好，旅行者。"}]}
            """);
        check(old.legacyGreeting() && !old.hasDialogue(),"Unedited greeting in old world");
        var greeting=old.dialogue.getFirst();
        greeting.options.add(new NpcConfig.Option());
        check(old.hasDialogue(),"Old greeting with options stays available");
        greeting.options.clear();
        greeting.editText("你好，旅行者。");
        check(NpcConfig.parse(NpcConfig.JSON.toJson(old)).hasDialogue(),"Explicit greeting survives save");
        System.out.println("Silent NPCs, hidden openings, legacy greeting, option menus and talk preview passed");
    }
    private static void playerSkinChecks() throws Exception {
        var c=NpcConfig.parse("{\"appearance\":\"steve\"}");
        check(c!=null && c.visual().skin()==null && !NpcConfig.JSON.toJson(c).contains("\"skin\""),"Legacy skin default");
        int[] pixels=new java.util.Random(42).ints(4096).toArray();
        c.skin=NpcSkin.pack("Test_12",true,pixels);
        check(NpcNetwork.fits(c) && java.util.Arrays.equals(pixels,c.skin.unpack()),"Lossless skin encoding and size");
        var saved=NpcConfig.parse(NpcConfig.JSON.toJson(c));
        var json=NpcConfig.JSON.toJson(saved.visual("walk"));
        check(json.length()<32767 && c.skin.equals(NpcConfig.JSON.fromJson(json,NpcConfig.Visual.class).skin()),"Route visual skin sync");
        saved.appearance="vanilla";check(saved.visual().skin()==null,"Mob inherits player skin");
        NpcPreset.DOCTOR.apply(saved);check(saved.visual().skin()==null,"Preset inherits player skin");
        saved.appearance="steve";check(c.skin.equals(saved.visual().skin()),"Player skin lost on model switch");
        saved.skin=new NpcSkin("Steve",false,"invalid!");
        check(saved.clean().skin==null && new NpcSkin("../",false,c.skin.pixels()).unpack()==null
            && new NpcSkin("A",false,"A".repeat(22001)).unpack()==null,"Malformed skin data");
        var legacy=new int[64*32];java.util.Arrays.fill(legacy,0xff111111);
        legacy[20*64+4]=0xff123456;legacy[20*64+44]=0xffabcdef;
        var full=NpcSkins.normalize(legacy);
        check(full.length==4096 && full[32]==0 && full[52*64+23]==0xff123456 && full[52*64+39]==0xffabcdef,"Legacy mirrored limbs and hat");
        for(String type:List.of("slim","wide")) {
            try(var reader=new InputStreamReader(resource(QiyingNpc.MOD_ID+":geo/player_"+type+".geo.json"),StandardCharsets.UTF_8)) {
                var model=KeyFramesAdapter.GEO_GSON.fromJson(reader,Model.class);
                var baked=new BakedModelFactory.Builtin().constructGeoModel(GeometryTree.fromModel(model));
                for(var bone:List.of("head","body","left_arm","right_arm","left_leg","right_leg"))
                    check(baked.getBone(bone).orElseThrow().getCubes().size()==2,"Missing clothing layer "+bone);
                for(var side:List.of("right","left")) {
                    var hand=baked.getBone(side+"_hand").orElseThrow();
                    check(hand.getParent()==baked.getBone(side+"_arm").orElseThrow()
                        && Math.abs(hand.getPivotX())==(type.equals("slim")?5.5f:6f),"Player hand "+type);
                }
            }
        }
        System.out.println("Player skin import, persistence, geometry and sync passed");
    }
    private static void armorChecks() throws Exception {
        var part=new net.minecraft.client.model.geom.ModelPart(List.of(),java.util.Map.of());
        for(var rig:List.of("steve","player_wide","player_slim")) {
            try(var reader=new InputStreamReader(resource(QiyingNpc.MOD_ID+":geo/"+rig+".geo.json"),StandardCharsets.UTF_8)) {
                var model=KeyFramesAdapter.GEO_GSON.fromJson(reader,Model.class);
                var baked=new BakedModelFactory.Builtin().constructGeoModel(GeometryTree.fromModel(model));
                var root=baked.getBone("root").orElseThrow();
                for(var name:List.of("head","body","right_arm","left_arm","right_leg","left_leg")) {
                    var bone=baked.getBone(name).orElseThrow();
                    check(bone.getParent()==root && root.getParent()==null,"Armor hierarchy "+rig+" "+name);
                    boolean holding=name.endsWith("_arm");
                    bone.setPosX(.5f);bone.setPosY(-.25f);bone.setPosZ(1);
                    bone.setRotX(.8f);bone.setRotY(-.27f);bone.setRotZ(.1f);
                    bone.setScaleY(.9f);
                    NpcArmor.Rig.copyPose(bone,part,holding);
                    var armor=new com.mojang.blaze3d.vertex.PoseStack();
                    armor.scale(-1,-1,1);armor.translate(0,-1.5f,0);
                    part.translateAndRotate(armor);
                    // Compare the armor's local axes at the joint with GeckoLib's live bone.
                    if(holding) bone.setRotX(.4f+(float)Math.PI/10);
                    var geo=new com.mojang.blaze3d.vertex.PoseStack();
                    software.bernie.geckolib.util.RenderUtil.prepMatrixForBone(geo,bone);
                    software.bernie.geckolib.util.RenderUtil.translateToPivotPoint(geo,bone);
                    geo.scale(-1,-1,1);
                    check(armor.last().pose().equals(geo.last().pose(),.00001f),"Armor attachment "+rig+" "+name);
                }
            }
        }
        System.out.println("Player armor pivots, held poses and animated limbs passed");
    }
    private static void handChecks() throws Exception {
        var c=NpcConfig.parse("{\"main\":\"minecraft:diamond_sword\",\"off\":\"minecraft:shield\"}");
        var zero=NpcConfig.HandPose.ZERO;
        check(c.handPose(false).equals(zero) && c.visual().handPose(true).equals(zero),"Legacy grip defaults");
        var main=new NpcConfig.HandPose(2.5f,1,-2,-30,10,2);
        var off=new NpcConfig.HandPose(-1,-1.25f,2,45,-40,5);
        c.handPose(false,main);c.handPose(true,off);
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(c));
        var view=NpcConfig.JSON.fromJson(NpcConfig.JSON.toJson(copy.visual("walk")),NpcConfig.Visual.class);
        check(view.handPose(false).equals(main) && view.handPose(true).equals(off),"Hand transforms on route and visual sync");
        copy.handPose(true,zero);
        check(copy.handPose(true).equals(zero) && copy.handPose(false).equals(main) && copy.off.equals(c.off)
            && !NpcConfig.JSON.toJson(copy).contains("offPose"),"Independent hand reset");
        check(new NpcConfig.HandPose(Float.NaN,999,-999,Float.POSITIVE_INFINITY,361,-500)
            .equals(new NpcConfig.HandPose(0,64,-64,0,360,-360)),"Grip limits");
        try(var reader=new InputStreamReader(resource(QiyingNpc.MOD_ID+":geo/steve.geo.json"),StandardCharsets.UTF_8)) {
            var model=KeyFramesAdapter.GEO_GSON.fromJson(reader,Model.class);
            var baked=new BakedModelFactory.Builtin().constructGeoModel(GeometryTree.fromModel(model));
            for(boolean left:new boolean[]{false,true}) {
                String side=left?"left":"right";
                int sign=left?-1:1;
                var hand=baked.getBone(side+"_hand").orElseThrow();
                var arm=baked.getBone(side+"_arm").orElseThrow();
                check(hand.getParent()==arm && arm.getPivotX()==sign*5 && arm.getPivotY()==22,"Player shoulder "+side);
                // Compare the baked grip to vanilla ItemInHandLayer, including a moving arm.
                for(float pitch:new float[]{0,.314f,1.54f}) {
                    var player=new org.joml.Matrix4f().scale(-1,-1,1).translate(-sign*5,2-24,0)
                        .rotateX(-pitch).rotateX((float)-Math.PI/2).rotateY((float)Math.PI).translate(sign,2,-10);
                    var npc=new org.joml.Matrix4f().translate(arm.getPivotX(),arm.getPivotY(),0).rotateX(pitch)
                        .translate(hand.getPivotX()-arm.getPivotX(),hand.getPivotY()-arm.getPivotY(),hand.getPivotZ())
                        .rotateX((float)-Math.PI/2);
                    check(player.equals(npc,.00001f),"Player grip "+side+" pitch "+pitch);
                }
            }
        }
        System.out.println("Hand settings, independent reset and vanilla player grip alignment passed");
    }
    private static void acousticChecks() {
        var walls = new SoundBarriers();
        var panel = new BlockPos(16,-4,-1);
        Vec3 left = panel.west(3).getCenter(), right = panel.east(3).getCenter();
        check(!walls.blocks(left,right),"No walls");
        walls.set(panel,true);
        check(walls.blocks(left,right) && walls.blocks(right,left),"Single panel, both directions across chunks");
        check(!walls.blocks(left,left) && !walls.blocks(left,left.add(1,0,2)),"Same side");
        check(!walls.blocks(left.add(0,0,.51),right.add(0,0,.51)),"Clear of wall edge");
        check(walls.blocks(left.add(0,0,.49),right.add(0,0,.49)),"Just inside wall edge");
        check(walls.blocks(left.add(0,-1,2),right.add(0,1,-2)),"Oblique path");
        var cornerA = panel.west().getCenter();
        var cornerB = panel.north().getCenter();
        check(!walls.blocks(cornerA,cornerB) && !walls.blocks(cornerB,cornerA),"Merely grazing a corner is symmetric");
        check(!walls.blocks(left,left.add(2.5,0,0)) && !walls.blocks(left.add(2.5,0,0),left),"Ends exactly at wall");
        check(walls.blocks(panel.above(2).getCenter(),panel.below(2).getCenter()),"Vertical path");
        check(walls.blocks(left,right.add(2000000,0,0)) && !walls.blocks(left,left.add(-2000000,0,0)),"Distant source");
        for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) walls.set(panel.offset(0,y,z),true);
        walls.set(panel,false);
        check(!walls.blocks(left,right) && walls.blocks(left.add(0,1,0),right.add(0,1,0)),"Only sound through the opening passes");
        walls.unload(new ChunkPos(panel));
        check(!walls.blocks(left.add(0,1,0),right.add(0,1,0)) && !walls.empty(),"Unload removes only one chunk");
        walls.clear();
        check(walls.empty(),"No stale walls");
        System.out.println("Directional sound barriers, openings, chunk boundaries and removal passed");
    }

    private static void disguiseChecks() throws Exception {
        acousticChecks();
        try (var model=new InputStreamReader(resource("qiying_npc:models/block/soundproof_block.json"), StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(model).getAsJsonObject().getAsJsonArray("elements").isEmpty(),"Invisible soundproof block");
        }
        try (var model=new InputStreamReader(resource("qiying_npc:models/item/npc_disguise.json"), StandardCharsets.UTF_8)) {
            var layer=JsonParser.parseReader(model).getAsJsonObject().getAsJsonObject("textures").get("layer0").getAsString();
            try (var png=resource(layer.replace(":",":textures/")+".png")) {
                var icon=ImageIO.read(png);
                check(icon.getWidth()==16 && icon.getHeight()==16,"Disguise tool icon");
            }
        }
        for (var lang:List.of("zh_cn","en_us")) {
            try (var reader=new InputStreamReader(resource("qiying_npc:lang/"+lang+".json"), StandardCharsets.UTF_8)) {
                var labels=JsonParser.parseReader(reader).getAsJsonObject();
                check(labels.has("item.qiying_npc.npc_disguise"),"Disguise tool name "+lang);
                check(labels.has("block.qiying_npc.soundproof_block"),"Soundproof block "+lang);
                check(labels.has("qiying.soundproof.help") && labels.has("qiying.soundproof.markers"),"Wall tooltip "+lang);
                for (var label:List.of("help","repeat","stale","unsupported","restored","sampled","hidden","textured","applied","settings"))
                    check(labels.has("qiying.disguise."+label),"Disguise tool "+label+" "+lang);
            }
        }
        System.out.println("Block disguise item, icon and translations passed");
    }

    private static void checkKnownPanel(List<PonderTriggers.Rule> rules) {
        var panel = new PonderTool.Panel(rules, null, false);
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
            net.minecraft.core.RegistryAccess.EMPTY, net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        try {
            var codec = NpcNetwork.ToClient.CODEC;
            PonderPlayback.knownPackets(rules, packet -> codec.encode(buffer, packet));
            var json = new StringBuilder();
            while (buffer.isReadable()) {
                var packet = codec.decode(buffer);
                if (packet.kind().equals("ponderKnown")) {
                    check(!buffer.isReadable() && panel.equals(NpcConfig.JSON.fromJson(json.toString(), PonderTool.Panel.class)),
                        "Ponder list round trip");
                    return;
                }
                check(packet.kind().equals("ponderKnownPart"), "Unexpected Ponder list packet");
                json.append(packet.data());
            }
            throw new AssertionError("Missing Ponder list terminator");
        } finally {
            buffer.release();
        }
    }

    private static void ponderChecks() throws Exception {
        var book = new PonderTriggers();
        var id = java.util.UUID.randomUUID();
        var other = java.util.UUID.randomUUID();
        var a = java.util.UUID.randomUUID();
        var b = java.util.UUID.randomUUID();
        String scene = "create:mechanical_press|create:press";
        String dim = "minecraft:overworld";
        var rule = new PonderTriggers.Rule(id, dim, BlockRef.fixed(new BlockPos(2, 64, -3)), "minecraft:chest", 8, scene);
        var item = new PonderTriggers.Rule(other, "", null, "minecraft:apple", 0, scene);
        var creature = new PonderTriggers.Rule(java.util.UUID.randomUUID(), PonderTriggers.ENTITY_DIMENSION,
            null, "minecraft:zombie", 12, scene);
        checkKnownPanel(List.of());
        checkKnownPanel(List.of(rule, item, creature));
        checkKnownPanel(java.util.Collections.nCopies(400, rule));
        System.out.println("Ponder list codec: empty, populated and multipart responses passed");
        book.rules.put(id, rule);
        book.rules.put(other, item);
        book.rules.put(creature.id(), creature);
        var center = rule.anchor().block().getCenter();
        check(rule.active() && item.active() && creature.active() && creature.entity() && creature.radius()==12
            && !PonderTriggers.validScene("create:press|"), "Ponder bindings");
        check(rule.near(dim,center.add(8,0,0),rule.target(),center)
            && !rule.near(dim,center.add(8.1,0,0),rule.target(),center)
            && !rule.near("minecraft:the_end",center,rule.target(),center)
            && !rule.near(dim,center,"minecraft:stone",center), "Ponder range, dimension and block type");
        var first = book.progress(a);
        first.observe(id,true,true);
        check(!first.observe(id,true,false) && first.waiting.isEmpty(),"Ponder no popup at save");
        first.observe(id,false,false);
        check(first.observe(id,true,false) && !first.observe(id,true,false),"Ponder only one pending per rule");
        check(first.observe(other,true,false) && first.waiting.size()==2,"Ponder independent pending items");
        check(first.opened(id) && !first.opened(id) && !first.observe(id,true,false),"Ponder acknowledged once");
        check(book.progress(b).observe(id,true,false),"Ponder second player");
        book.progress(b).observe(other,true,true);
        var root = new CompoundTag();
        book.save(root);
        var legacy = java.util.UUID.randomUUID();
        root.getCompound("PonderRules").putString(legacy.toString(), "{\"id\":\""+legacy+"\",\"dimension\":\""+dim
            +"\",\"anchor\":{\"pos\":0},\"radius\":8,\"scene\":\""+scene+"\"}");
        var loaded = new PonderTriggers();
        loaded.load(root);
        check(!loaded.rules.get(legacy).active(), "Ponder old bookmarks require a confirmed block");
        check(loaded.rules.get(id).equals(rule) && loaded.rules.get(other).equals(item)
            && loaded.rules.get(creature.id()).equals(creature), "Ponder rule persistence");
        check(!loaded.progress(a).needsCheck(id) && loaded.progress(a).opened(other)
            && loaded.progress(b).opened(id) && !loaded.progress(b).observe(other,true,false),"Ponder saved progress");
        check(loaded.move("minecraft:overworld",
            ref -> BlockRef.fixed(ref.block().offset(4, 1, -2))), "Ponder moving anchor");
        check(loaded.rules.get(id).anchor().block().equals(new BlockPos(6,65,-5)) && loaded.rules.get(other).equals(item)
            && !loaded.progress(a).needsCheck(id), "Moving an anchor does not rearm a scene");
        loaded.remove(id);
        check(loaded.progress(a).needsCheck(id) && loaded.progress(b).needsCheck(id)
            && !loaded.progress(a).needsCheck(other), "Ponder targeted deletion");
        try (var png=resource("qiying_npc:textures/item/npc_ponder.png")) {
            var icon=ImageIO.read(png);
            check(icon.getWidth()==16 && icon.getHeight()==16,"Ponder tool icon");
        }
        System.out.println("Ponder: proximity, inventory, per-player receipts, pending queue, migration, moving anchors and deletion passed");
    }

    private static void languageChecks() throws Exception {
        var reference=new java.util.HashMap<String,Long>();
        var slots=java.util.regex.Pattern.compile("%(?:[0-9]+\\$)?s");
        var languages=List.of("en_us","ko_kr","ja_jp","zh_cn");
        for(String lang:languages) {
            var strings=new java.util.HashMap<String,String>();
            try(var input=resource("qiying_npc:lang/"+lang+".json")) {
                net.minecraft.locale.Language.loadFromJson(input,strings::put);
            }
            var counts=new java.util.HashMap<String,Long>();
            strings.forEach((key,value)->{
                check(!value.isBlank(),lang+" missing "+key);
                counts.put(key,slots.matcher(value).results().count());
            });
            if(reference.isEmpty()) reference.putAll(counts);
            check(reference.equals(counts),lang+" translation keys or parameters differ");
            net.minecraft.locale.Language.getInstance().getLanguageData().putAll(strings);
            check(NpcLang.tr("qiying.ui.home").equals(List.of("Home","홈","ホーム","主页").get(languages.indexOf(lang))),"Language switch "+lang);
            check(NpcLang.initialName(lang).equals(strings.get("qiying.default.traveler")),"New NPC name "+lang);
            check(NpcLabels.distance("~3.5").contains("3.5") && NpcLabels.distance("minecraft:the_end").equals("minecraft:the_end"),"Distance "+lang);
            check(NpcLang.tr("qiying.hud.key_hint","F6").contains("F6"),"Key hint "+lang);
            check(NpcLabels.category("自定义任务").equals("自定义任务"),"Custom category "+lang);
            var g=new NpcConfig.Goal();g.hint="自定义目标 @p";
            check(NpcLabels.goal(g,java.util.Map.of()).equals(g.hint),"Custom goal "+lang);
            for(String key:NpcConfig.Gate.LABELS) check(strings.containsKey(key),"State "+key);
            for(var preset:NpcPreset.values()) check(strings.containsKey(preset.nameKey),"Preset "+preset);
        }
        System.out.println("Language files and localized UI passed: "+reference.size()+" entries per language");
    }

    public static void main(String[] args) throws Exception {
        languageChecks();
        playerSkinChecks();
        armorChecks();
        handChecks();
        scopedKillChecks();deadlineChecks();silentDialogueChecks();
        commandChecks();rewardChecks();
        multiAcceptChecks();targetChecks();
        testGuidance();
        var steve=NpcConfig.fresh().clean();
        check(steve.attack.equals("animation.steve.attack"),"Legacy default attack");
        steve.attack="";
        check(NpcConfig.parse(NpcConfig.JSON.toJson(steve)).attack.isEmpty(),"Disable attack");
        steve.attack="animation.guard.slash";
        check(NpcConfig.parse(NpcConfig.JSON.toJson(steve)).attack.equals(steve.attack),"Custom attack");
        for (String tool : java.util.List.of("npc_editor", "npc_pathfinder", "npc_guide", "npc_copy", "npc_rider", "npc_disguise", "npc_ponder")) {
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
        check(NpcPreset.values().length==12,"Preset count");
        for(var preset:NpcPreset.values()) testPreset(preset);
        timeChecks(); replayChecks(); questChecks(); globalChecks(); chapterChecks(); workflowChecks(); favorChecks(); routeChecks(); roundTripChecks(); localFiles();
        stayOnAcceptChecks();
        disguiseChecks();
        ponderChecks();
    }
}
