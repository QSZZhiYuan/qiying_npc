package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Only nearby, unfinished objectives are sent to their owner. The client never reports progress. */
final class QuestBlocks {
    record Mark(long pos,String target,String button,String held,int ticks,boolean bar) {}
    record Markers(String dimension,List<Mark> marks) {}
    private static final Map<ServerPlayer,Markers> last=new WeakHashMap<>();
    private static final Map<ServerPlayer,Press> presses=new WeakHashMap<>();
    private record Press(String dim,BlockPos pos,String button,String item,String block,int start,int seen) {}
    private record Pending(BlockEvent.BreakEvent event,String dimension,BlockPos pos,BlockState state) {}
    private static final Map<ServerPlayer,List<Pending>> breaks=new WeakHashMap<>();
    private static String dimension(ServerPlayer p) {return p.level().dimension().location().toString();}
    private static BlockPos point(NpcConfig.Goal g) {return BlockPos.containing(g.point.x,g.point.y,g.point.z);}
    private static boolean matches(NpcConfig.Goal g,ServerPlayer p,BlockPos pos,BlockState state) {
        return g.point!=null && g.point.dimension.equals(dimension(p)) && point(g).equals(pos)
            && BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(g.target);
    }
    static void destroy(BlockEvent.BreakEvent e) {
        if(e.isCanceled() || !(e.getPlayer() instanceof ServerPlayer p)) return;
        // BreakEvent precedes vanilla permission and removal checks. Confirm that the block changed.
        breaks.computeIfAbsent(p,k->new ArrayList<>()).add(new Pending(e,dimension(p),e.getPos().immutable(),e.getState()));
    }
    static void place(BlockEvent.EntityPlaceEvent e) {
        if(e.isCanceled() || !(e.getEntity() instanceof ServerPlayer p)) return;
        if(e instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for(var snapshot:multi.getReplacedBlockSnapshots())
                placed(p,snapshot.getPos(),snapshot.getCurrentState());
        } else placed(p,e.getPos(),e.getPlacedBlock());
    }
    private static void placed(ServerPlayer p,BlockPos pos,BlockState state) {
        QuestEvents.visit(p,g->g.type.equals("PLACE") && matches(g,p,pos,state));
    }
    static void resetInput(ServerPlayer p) {
        presses.remove(p);
        breaks.remove(p);
    }
    static void sync(ServerPlayer p) {
        var dim=dimension(p);
        var marks=new LinkedHashSet<Mark>();
        var progress=NpcNetwork.bucket(p,"QiyingProgress");
        QuestEvents.active(p,(book,q)->{
            var data=progress.getCompound(q.progressKey);
            for(var g:q.goals) {
                if(!g.block() || g.point==null || !dim.equals(g.point.dimension) || data.getInt(g.key())>=g.count) continue;
                BlockPos pos=point(g);
                if(!pos.closerToCenterThan(p.position(),48) || !p.level().hasChunkAt(pos)) continue;
                marks.add(g.type.equals("CLICK")?new Mark(pos.asLong(),g.target,g.button,g.held,g.ticks(),g.progressBar)
                    :new Mark(pos.asLong(),"","","",0,false));
            }
        });
        var press=presses.get(p);
        if(press!=null && (!press.dim.equals(dim) || marks.stream().noneMatch(m->m.pos==press.pos.asLong()
            && m.button.equals(press.button) && m.target.equals(press.block) && (m.held.isEmpty() || m.held.equals(press.item)))))
            presses.remove(p);
        var current=new Markers(dim,List.copyOf(marks));
        if(!current.equals(last.put(p,current))) {
            NpcNetwork.chunks(NpcConfig.JSON.toJson(current),150000,part->
                PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("markPart",0,part)));
            PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("marks",0,""));
        }
    }
    private static String held(ServerPlayer p) {
        return BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).toString();
    }
    private static boolean aimed(ServerPlayer p,Press press) {
        if(!p.isAlive() || p.isSpectator() || !dimension(p).equals(press.dim) || !held(p).equals(press.item)
            || !p.canInteractWithBlock(press.pos,0) || !p.level().hasChunkAt(press.pos)
            || !BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(press.pos).getBlock()).toString().equals(press.block)) return false;
        return p.pick(p.blockInteractionRange(),1,false) instanceof BlockHitResult hit
            && hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(press.pos);
    }
    static void input(ServerPlayer p,NpcNetwork.ToServer msg) {
        if(msg.number()==0) {presses.remove(p);return;}
        if(msg.number()<1 || msg.number()>4) return;
        String button=msg.number()%2==1?"LEFT":"RIGHT";
        BlockPos pos;
        try {pos=BlockPos.of(Long.parseLong(msg.data()));} catch(NumberFormatException e) {return;}
        int now=p.tickCount;
        if(msg.number()>2) {
            var prev=presses.get(p);
            if(prev==null || !prev.button.equals(button) || !prev.pos.equals(pos) || now==prev.seen) return;
            if(now-prev.seen>6 || !aimed(p,prev)) {presses.remove(p);return;}
            presses.put(p,new Press(prev.dim,pos,button,prev.item,prev.block,prev.start,now));
            credit(p,prev,prev.seen-prev.start,now-prev.start);
            return;
        }
        if(presses.containsKey(p) || !p.canInteractWithBlock(pos,0) || !p.level().hasChunkAt(pos)) return;
        String block=BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(pos).getBlock()).toString();
        var press=new Press(dimension(p),pos,button,held(p),block,now,now);
        if(!aimed(p,press)) return;
        presses.put(p,press);
        credit(p,press,-1,0);
    }
    private static void credit(ServerPlayer p,Press press,int previous,int elapsed) {
        var state=p.level().getBlockState(press.pos);
        QuestEvents.visit(p,g->g.type.equals("CLICK") && g.button.equals(press.button) && g.ticks()>previous && g.ticks()<=elapsed
            && (g.held.isEmpty() || g.held.equals(press.item)) && matches(g,p,press.pos,state));
    }
    static void tick(ServerPlayer p) {
        var pending=breaks.remove(p);
        if(pending!=null) for(var b:pending) {
            if(b.event.isCanceled() || !dimension(p).equals(b.dimension) || !p.level().hasChunkAt(b.pos)
                || p.level().getBlockState(b.pos).is(b.state.getBlock())) continue;
            QuestEvents.visit(p,g->g.type.equals("BREAK") && matches(g,p,b.pos,b.state));
        }
        Press press=presses.get(p);
        if(press!=null && (p.tickCount-press.seen>6 || !aimed(p,press))) presses.remove(p);
    }
}
