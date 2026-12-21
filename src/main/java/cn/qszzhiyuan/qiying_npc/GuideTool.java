package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/** The path belongs to the objective, never to an NPC instance or the editor. */
final class GuideTool extends Item {
    static final int LIMIT=128;
    record Step(double x,double y,double z) {}
    record Trail(String dimension,List<Step> points,int color) {}
    record Target(String task,String title,int index,NpcConfig.Goal goal,Map<String,String> names,int count) {}
    record Panel(int revision,List<Target> targets,Target selected,Trail trail) {}
    private record Draft(int revision,String key,Target target,Trail original,Trail path) {}
    private static final Map<ServerPlayer,Draft> drafts=new WeakHashMap<>();
    private record View(Trail path,boolean preview) {}
    private static final Map<ServerPlayer,View> shown=new WeakHashMap<>();
    private static final int[] COLORS={0xffca50,0x6bf2e6,0x8cff72,0xfc8a87,0xc39aff};
    private static String key(NpcConfig.Quest q,NpcConfig.Goal g) {return q.progressKey+"/"+g.key();}
    static final class Book {
        final Map<String,Trail> paths=new HashMap<>();
        void save(CompoundTag root) {
            var map=new CompoundTag();paths.forEach((k,t)->map.putString(k,NpcConfig.JSON.toJson(t)));
            root.put("GuidePaths",map);
        }
        void load(CompoundTag root) {
            var map=root.getCompound("GuidePaths");
            for(var k:map.getAllKeys()) paths.put(k,NpcConfig.JSON.fromJson(map.getString(k),Trail.class));
        }
        void prune(QuestCatalog catalog) {
            if(paths.isEmpty()) return;
            var keys=new HashSet<String>();
            for(var q:catalog.list()) for(var g:q.goals) keys.add(key(q,g));
            paths.keySet().retainAll(keys);
        }
    }
    GuideTool() {super(new Properties().stacksTo(1));}
    private static String dim(ServerPlayer p) {return p.level().dimension().location().toString();}
    private static void tip(ServerPlayer p,String text) {p.displayClientMessage(Component.literal(text),true);}
    private static boolean held(ServerPlayer p) {return p.isHolding(QiyingNpc.GUIDE.get());}
    static void sync(ServerPlayer p,NpcConfig.Quest q,List<Integer> counts) {
        var world=NpcWorld.of(p.server);
        var draft=drafts.get(p);
        Trail path=null;
        boolean preview=draft!=null && held(p) && QiyingNpc.canManage(p);
        if(preview) path=draft.path;
        else if(q!=null && !world.guides.paths.isEmpty()) {
            for(int i=0;i<q.goals.size();i++) {
                var g=q.goals.get(i);
                if(counts.get(i)>=g.count) continue;
                var trail=world.guides.paths.get(key(q,g));
                if(trail!=null && trail.dimension.equals(dim(p))) {path=trail;break;}
            }
        }
        var view=new View(path,preview);
        if(view.equals(shown.get(p))) return;
        shown.put(p,view);
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient(preview?"trailDraft":"trail",0,path==null?"":NpcConfig.JSON.toJson(path)));
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        if(player instanceof ServerPlayer p && QiyingNpc.requireOperator(p)) open(p);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if(ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if(!(ctx.getPlayer() instanceof ServerPlayer p) || !QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var d=drafts.get(p);
        if(d==null) {open(p);return InteractionResult.CONSUME;}
        var point=ctx.getClickedPos();var hit=ctx.getClickLocation();
        double x=Math.clamp(hit.x-point.getX(),.02,.98),z=Math.clamp(hit.z-point.getZ(),.02,.98);
        double y=Ground.top(p.level(),point,x,z,0);
        if(!Double.isFinite(y)) y=hit.y;
        var step=new Step(point.getX()+x,y,point.getZ()+z);
        if(!d.path.dimension.equals(dim(p))) tip(p,"请回到指引所在维度，或清空后重新记录");
        else if(d.path.points.size()>=LIMIT) tip(p,"已达到 128 个路点");
        else {
            var points=new ArrayList<>(d.path.points);points.add(step);
            change(p,d,new Trail(dim(p),List.copyOf(points),d.path.color));
            tip(p,"已记录第 "+points.size()+" 点 · 右键空气编辑或保存");
        }
        return InteractionResult.CONSUME;
    }
    private static void change(ServerPlayer p,Draft d,Trail trail) {
        drafts.put(p,new Draft(d.revision,d.key,d.target,d.original,trail));
        QuestTracker.sync(p);
    }
    private static Target target(NpcWorld world,NpcConfig.Quest q,int i) {
        var names=new HashMap<String,String>();NpcNetwork.describe(world,q,names);
        var g=q.goals.get(i);var path=world.guides.paths.get(key(q,g));
        return new Target(q.id,q.title,i,g,names,path==null?0:path.points.size());
    }
    static void open(ServerPlayer p) {
        var world=NpcWorld.of(p.server);var d=drafts.get(p);
        if(d!=null && d.revision!=world.tasks.revision) {
            drafts.remove(p);d=null;tip(p,"任务已更新，请重新选择目标");QuestTracker.sync(p);
        }
        var targets=new ArrayList<Target>();
        if(d==null) for(var q:world.tasks.list()) for(int i=0;i<q.goals.size();i++) targets.add(target(world,q,i));
        var panel=new Panel(world.tasks.revision,targets,d==null?null:d.target,d==null?null:d.path);
        NpcNetwork.chunks(NpcConfig.JSON.toJson(panel),140000,part->PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("guidePart",0,part)));
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("guidePanel",0,""));
    }
    static void receive(ServerPlayer p,NpcNetwork.ToServer msg) {
        if(!held(p) || !QiyingNpc.requireOperator(p)) return;
        var world=NpcWorld.of(p.server);var d=drafts.get(p);
        if(msg.number()!=world.tasks.revision) {open(p);return;}
        if(d==null) {
            var q=world.tasks.get(msg.data());int index=msg.entity();
            if(q==null || index<0 || index>=q.goals.size()) return;
            var k=key(q,q.goals.get(index));var old=world.guides.paths.get(k);
            drafts.put(p,new Draft(msg.number(),k,target(world,q,index),old,old==null?new Trail(dim(p),List.of(),COLORS[0]):old));
            QuestTracker.sync(p);open(p);return;
        }
        var points=new ArrayList<>(d.path.points);int color=d.path.color;
        switch(msg.data()) {
            case "save" -> {
                if(!Objects.equals(world.guides.paths.get(d.key),d.original)) {
                    drafts.remove(p);tip(p,"该路径已被其他人更改，请重新打开");open(p);return;
                }
                if(points.isEmpty()) world.guides.paths.remove(d.key);else world.guides.paths.put(d.key,d.path);
                world.setDirty();drafts.remove(p);QuestTracker.sync(p);tip(p,"已保存目标指引");return;
            }
            case "cancel" -> {drafts.remove(p);QuestTracker.sync(p);open(p);return;}
            case "undo" -> {if(!points.isEmpty()) points.removeLast();}
            case "clear" -> points.clear();
            case "color" -> {for(int i=0;i<COLORS.length;i++) if(color==COLORS[i]) {color=COLORS[(i+1)%COLORS.length];break;}}
            default -> {return;}
        }
        change(p,d,new Trail(points.isEmpty()?dim(p):d.path.dimension,List.copyOf(points),color));open(p);
    }
}
