package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** The path belongs to the objective, never to an NPC instance or the editor. */
final class GuideTool extends Item {
    static final int LIMIT=128;
    record Step(double x,double y,double z,BlockRef anchor) {
        Step(double x,double y,double z) {this(x,y,z,null);}
        Vec3 position() {return new Vec3(x,y,z);}
        Step move(UnaryOperator<BlockRef> transform) {return move(transform,UnaryOperator.identity());}
        Step move(UnaryOperator<BlockRef> transform,UnaryOperator<Vec3> rotate) {
            if(anchor==null) return this;
            var next=transform.apply(anchor);
            if(next.equals(anchor)) return this;
            var offset=position().subtract(anchor.block().getCenter());
            var point=next.block().getCenter().add(rotate.apply(offset));
            return new Step(point.x,point.y,point.z,next);
        }
    }
    enum Mode {
        PARTICLES("qiying.guide.particles"), DIRECT("qiying.guide.direct_arrow"), BOTH("qiying.guide.trail_arrow");
        final String labelKey;
        Mode(String label) {this.labelKey=label;}
    }
    enum Size {
        NORMAL("qiying.guide.normal",1), LARGE("qiying.guide.large",1.25f), SMALL("qiying.guide.small",.75f);
        final String labelKey;
        final float scale;
        Size(String label,float scale) {this.labelKey=label;this.scale=scale;}
        Size next() {return values()[(ordinal()+1)%values().length];}
    }
    record Trail(String dimension,List<Step> points,int color,Mode mode,Size size,double hideWithin,Long highlight,UUID carrier) {
        Trail(String dimension,List<Step> points,int color,Mode mode,Size size,double hideWithin) {
            this(dimension,points,color,mode,size,hideWithin,null,null);
        }
        Trail {
            // Older GuidePaths contain only dimension, points and color.
            if(mode==null) mode=Mode.PARTICLES;
            if(size==null) size=Size.NORMAL;
            if(!(hideWithin>0 && hideWithin<=5)) hideWithin=1;
            points=List.copyOf(points);
        }
        boolean arrow() {return mode!=Mode.PARTICLES;}
        boolean empty() {return points.isEmpty() && highlight==null;}
        BlockRef highlighted() {return highlight==null?null:new BlockRef(carrier,highlight);}
        Trail move(String dim,UnaryOperator<BlockRef> transform,UnaryOperator<Vec3> rotate) {
            if(!dimension.equals(dim)) return this;
            var next=points.stream().map(s->s.move(transform,rotate)).toList();
            var block=highlight==null?null:transform.apply(highlighted());
            if(next.equals(points) && Objects.equals(block,highlighted())) return this;
            return new Trail(dim,next,color,mode,size,hideWithin,block==null?null:block.pos(),block==null?null:block.entity());
        }
        Trail highlightBlock(String dim,BlockPos pos) {return highlightBlock(dim,BlockRef.fixed(pos));}
        Trail highlightBlock(String dim,BlockRef ref) {
            if(!points.isEmpty() && !dimension.equals(dim)) return null;
            return new Trail(dim,points,color,mode,size,hideWithin,ref.pos(),ref.entity());
        }
        Trail recordPoint(String dim,Step point) {
            var next=new ArrayList<>(points);
            // Keep the rest of a recorded route intact when editing only the destination.
            if(mode==Mode.DIRECT && !next.isEmpty()) next.removeLast();
            if(((!next.isEmpty() || highlight!=null) && !dimension.equals(dim)) || next.size()>=LIMIT) return null;
            next.add(point);
            return new Trail(dim,next,color,mode,size,hideWithin,highlight,carrier);
        }
    }
    record Target(String task,String title,int index,NpcConfig.Goal goal,Map<String,String> names,Mode mode,boolean highlighted) {
        boolean saved() {return mode!=null || highlighted;}
    }
    record Panel(int revision,List<Target> targets,Target selected,Trail trail) {}
    private record Draft(int revision,String key,Target target,Trail original,Trail path,boolean picking) {
        Draft picking(boolean value) {return new Draft(revision,key,target,original,path,value);}
    }
    private static final Map<ServerPlayer,Draft> drafts=new WeakHashMap<>();
    // Rebase only open drafts from the current catalog. A concurrent editor's changes still conflict at save.
    static void moveDrafts(MinecraftServer server,String dim,int before,int after,UnaryOperator<BlockRef> transform,UnaryOperator<Vec3> rotate) {
        drafts.replaceAll((player,d)->{
            if(player.server!=server || d.revision!=before) return d;
            var original=d.original==null?null:d.original.move(dim,transform,rotate);
            return new Draft(after,d.key,d.target,original,d.path.move(dim,transform,rotate),d.picking);
        });
    }
    private record View(Trail path,boolean preview) {}
    private static final Map<ServerPlayer,View> shown=new WeakHashMap<>();
    private static final int[] COLORS={0xffca50,0x6bf2e6,0x8cff72,0xfc8a87,0xc39aff};
    private static String key(NpcConfig.Quest q,NpcConfig.Goal g) {return q.progressKey+"/"+g.key();}
    static final class Book {
        final Map<String,Trail> paths=new HashMap<>();
        boolean move(String dim,UnaryOperator<BlockRef> transform) {return move(dim,transform,UnaryOperator.identity());}
        boolean move(String dim,UnaryOperator<BlockRef> transform,UnaryOperator<Vec3> rotate) {
            boolean changed=false;
            for(var entry:paths.entrySet()) {
                var path=entry.getValue();
                var moved=path.move(dim,transform,rotate);
                if(moved==path) continue;
                entry.setValue(moved);
                changed=true;
            }
            return changed;
        }
        boolean highlighted(NpcConfig.Quest q,NpcConfig.Goal g) {
            var trail=paths.get(key(q,g));
            return trail!=null && trail.highlight!=null;
        }
        Trail active(NpcConfig.Quest q,List<Integer> counts,String dimension) {
            if(q==null || paths.isEmpty()) return null;
            for(int i=0;i<q.goals.size();i++) {
                var g=q.goals.get(i);
                if(counts.get(i)>=g.count) continue;
                var trail=paths.get(key(q,g));
                if(trail!=null && trail.dimension.equals(dimension)) return trail;
            }
            return null;
        }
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
    private static void tip(ServerPlayer p,String key,Object... args) {p.displayClientMessage(Component.translatable(key,args),true);}
    private static boolean held(ServerPlayer p) {return p.isHolding(QiyingNpc.GUIDE.get());}
    static void sync(ServerPlayer p,NpcConfig.Quest q,List<Integer> counts) {
        var world=NpcWorld.of(p.server);
        var draft=drafts.get(p);
        boolean preview=draft!=null && held(p) && QiyingNpc.canManage(p);
        Trail path=preview?draft.path:world.guides.active(q,counts,dim(p));
        var view=new View(path,preview);
        if(view.equals(shown.get(p))) return;
        shown.put(p,view);
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient(preview?"trailDraft":"trail",0,path==null?"":NpcConfig.JSON.toJson(path)));
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        if(player instanceof ServerPlayer p && QiyingNpc.requireOperator(p)) open(p);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }
    // Select interactive blocks before vanilla opens a container or activates a switch.
    @Override public InteractionResult onItemUseFirst(ItemStack stack,UseOnContext ctx) {return useOn(ctx);}
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if(ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if(!(ctx.getPlayer() instanceof ServerPlayer p) || !QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var d=drafts.get(p);
        if(d==null || d.revision!=NpcWorld.of(p.server).tasks.revision) {open(p);return InteractionResult.CONSUME;}
        var point=ctx.getClickedPos();var hit=ctx.getClickLocation();
        if(d.picking) {
            if(!p.canInteractWithBlock(point,1) || !p.level().hasChunkAt(point) || p.level().isEmptyBlock(point))
                return InteractionResult.FAIL;
            highlight(p,d,dim(p),BlockRef.fixed(point));
            return InteractionResult.CONSUME;
        }
        double x=Math.clamp(hit.x-point.getX(),.02,.98),z=Math.clamp(hit.z-point.getZ(),.02,.98);
        double y=Ground.top(p.level(),point,x,z,0);
        if(!Double.isFinite(y)) y=hit.y;
        record(p,d,dim(p),new Step(point.getX()+x,y,point.getZ()+z,BlockRef.fixed(point)));
        return InteractionResult.CONSUME;
    }
    static void mobile(ServerPlayer p,BlockRef.Hit hit) {
        if(!held(p) || !QiyingNpc.requireOperator(p) || !hit.ref().moving() || !BlockRef.create()) return;
        var d=drafts.get(p);
        if(d==null || d.revision!=NpcWorld.of(p.server).tasks.revision) {open(p);return;}
        if(d.picking) highlight(p,d,dim(p),hit.ref());
        else {
            var step=CreateTargets.waypoint(p.serverLevel(),hit);
            if(step!=null) record(p,d,dim(p),step);
        }
    }
    private static void record(ServerPlayer p,Draft d,String dimension,Step step) {
        var path=d.path.recordPoint(dimension,step);
        if(path==null) {
            tip(p,!d.path.dimension.equals(dimension)?"qiying.guide.waypoints_and_highlights_must_share_a":"qiying.guide.waypoint_limit_reached_128");
            return;
        }
        change(p,d,path);
        tip(p,path.mode==Mode.DIRECT?"qiying.guide.arrow_destination_set":"qiying.guide.point_added",path.points.size());
    }
    private static void highlight(ServerPlayer p,Draft d,String dimension,BlockRef block) {
        var path=d.path.highlightBlock(dimension,block);
        if(path==null) tip(p,"qiying.guide.waypoints_and_highlights_must_share_a");
        else change(p,d,path);
        open(p);
    }
    private static void change(ServerPlayer p,Draft d,Trail trail) {
        drafts.put(p,new Draft(d.revision,d.key,d.target,d.original,trail,false));
        QuestTracker.sync(p);
    }
    private static Target target(NpcWorld world,NpcConfig.Quest q,int i) {
        var names=new HashMap<String,String>();NpcNetwork.describe(world,q,names);
        var g=q.goals.get(i);var path=world.guides.paths.get(key(q,g));
        return new Target(q.id,q.title,i,g,names,path==null || path.points.isEmpty()?null:path.mode,path!=null && path.highlight!=null);
    }
    static void open(ServerPlayer p) {
        var world=NpcWorld.of(p.server);var d=drafts.get(p);
        if(d!=null && d.revision!=world.tasks.revision) {
            drafts.remove(p);d=null;tip(p,"qiying.guide.quest_updated_select_the_goal_again");QuestTracker.sync(p);
        }
        if(d!=null && d.picking) drafts.put(p,d.picking(false));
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
            drafts.put(p,new Draft(msg.number(),k,target(world,q,index),old,
                old==null?new Trail(dim(p),List.of(),COLORS[0],Mode.PARTICLES,Size.NORMAL,1):old,false));
            QuestTracker.sync(p);open(p);return;
        }
        if(d.revision!=world.tasks.revision || msg.entity()!=-1) {open(p);return;}
        var path=d.path;
        var points=new ArrayList<>(path.points);int color=path.color;
        Mode mode=path.mode;Size size=path.size;double hide=path.hideWithin;
        Long block=path.highlight;
        switch(msg.data()) {
            case "save" -> {
                if(!Objects.equals(world.guides.paths.get(d.key),d.original)) {
                    drafts.remove(p);QuestTracker.sync(p);tip(p,"qiying.guide.someone_edited_this_trail_reopen_it");open(p);return;
                }
                if(path.empty()) world.guides.paths.remove(d.key);else world.guides.paths.put(d.key,d.path);
                world.setDirty();drafts.remove(p);QuestBlocks.sync(p);QuestTracker.sync(p);tip(p,"qiying.guide.objective_guide_saved");return;
            }
            case "cancel" -> {drafts.remove(p);QuestTracker.sync(p);open(p);return;}
            case "pickBlock" -> {
                drafts.put(p,d.picking(true));
                tip(p,"qiying.guide.right_click_a_block_to_highlight");return;
            }
            case "goalBlock" -> {
                var pos=d.target.goal.point;
                if(pos!=null && QuestEvents.destination(p,pos)!=null)
                    highlight(p,d,pos.dimension,pos.ref());
                else open(p);
                return;
            }
            case "clearBlock" -> block=null;
            case "undo" -> {if(!points.isEmpty()) points.removeLast();}
            case "clear" -> points.clear();
            case "color" -> {for(int i=0;i<COLORS.length;i++) if(color==COLORS[i]) {color=COLORS[(i+1)%COLORS.length];break;}}
            case "PARTICLES","DIRECT","BOTH" -> mode=Mode.valueOf(msg.data());
            case "size" -> size=size.next();
            case "hide" -> hide=hide<1?1:hide<2?2:hide<3?3:hide<5?5:.5;
            case "here" -> {
                record(p,d,dim(p),new Step(p.getX(),p.getY(),p.getZ()));open(p);return;
            }
            case "goal" -> {
                var g=d.target.goal;
                var pos=g.point;
                if(pos!=null && QuestEvents.destination(p,pos)!=null) {
                    if(g.block()) {
                        var v=pos.ref().block().getCenter();
                        record(p,d,pos.dimension,new Step(v.x,v.y,v.z,pos.ref()));
                    } else record(p,d,pos.dimension,new Step(pos.x,pos.y,pos.z));
                }
                open(p);return;
            }
            default -> {return;}
        }
        change(p,d,new Trail(points.isEmpty() && block==null?dim(p):path.dimension,points,color,mode,size,hide,block,
            block==null?null:path.carrier));open(p);
    }
}
