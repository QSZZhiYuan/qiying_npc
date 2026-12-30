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
    record Mark(long pos,String target,String button,String held,int ticks,boolean bar,boolean particles,UUID carrier) {
        BlockRef ref() {return new BlockRef(carrier,pos);}
    }
    record Markers(String dimension,List<Mark> marks) {}
    private static final Map<ServerPlayer,Markers> last=new WeakHashMap<>();
    private static final Map<ServerPlayer,Press> presses=new WeakHashMap<>();
    private record Press(String dim,BlockRef ref,String button,String item,String block,int start,int seen) {}
    private record Pending(BlockEvent.BreakEvent event,String dimension,BlockPos pos,BlockState state) {}
    private static final Map<ServerPlayer,List<Pending>> breaks=new WeakHashMap<>();
    private static String dimension(ServerPlayer p) {return p.level().dimension().location().toString();}
    private static boolean matches(NpcConfig.Goal g,ServerPlayer p,BlockPos pos,BlockState state) {
        return g.point!=null && g.point.dimension.equals(dimension(p)) && g.point.ref().equals(BlockRef.fixed(pos))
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
        var guides=NpcWorld.of(p.server).guides;
        var progress=NpcNetwork.bucket(p,"QiyingProgress");
        QuestEvents.active(p,(book,q)->{
            var data=progress.getCompound(q.progressKey);
            for(var g:q.goals) {
                if(!g.block() || g.point==null || !dim.equals(g.point.dimension) || data.getInt(g.key())>=g.count) continue;
                var ref=g.point.ref();
                var hit=ref.resolve(p.serverLevel());
                if(hit==null || hit.location().distanceToSqr(p.position())>48*48) continue;
                boolean particles=!guides.highlighted(q,g);
                if(g.type.equals("CLICK")) marks.add(new Mark(ref.pos(),g.target,g.button,g.held,g.ticks(),g.progressBar,particles,ref.entity()));
                else if(particles) marks.add(new Mark(ref.pos(),"","","",0,false,true,ref.entity()));
            }
        });
        var press=presses.get(p);
        if(press!=null && (!press.dim.equals(dim) || marks.stream().noneMatch(m->m.ref().equals(press.ref)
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
        if(!p.isAlive() || p.isSpectator() || !dimension(p).equals(press.dim) || !held(p).equals(press.item)) return false;
        var hit=BlockRef.pick(p);
        return hit!=null && hit.ref().equals(press.ref) && hit.type().equals(press.block);
    }
    static void input(ServerPlayer p,NpcNetwork.ToServer msg) {
        if(msg.number()==0) {presses.remove(p);return;}
        if(msg.number()<1 || msg.number()>4) return;
        String button=msg.number()%2==1?"LEFT":"RIGHT";
        BlockRef ref;
        try {ref=new BlockRef(msg.uuid().equals(NpcNetwork.EMPTY)?null:msg.uuid(),Long.parseLong(msg.data()));}
        catch(NumberFormatException e) {return;}
        int now=p.tickCount;
        if(msg.number()>2) {
            var prev=presses.get(p);
            if(prev==null || !prev.button.equals(button) || !prev.ref.equals(ref) || now==prev.seen) return;
            if(now-prev.seen>6 || !aimed(p,prev)) {presses.remove(p);return;}
            presses.put(p,new Press(prev.dim,ref,button,prev.item,prev.block,prev.start,now));
            credit(p,prev,prev.seen-prev.start,now-prev.start);
            return;
        }
        if(presses.containsKey(p) || !p.isAlive() || p.isSpectator()) return;
        var hit=BlockRef.pick(p);
        if(hit==null || !hit.ref().equals(ref)) return;
        var press=new Press(dimension(p),ref,button,held(p),hit.type(),now,now);
        presses.put(p,press);
        credit(p,press,-1,0);
    }
    private static void credit(ServerPlayer p,Press press,int previous,int elapsed) {
        QuestEvents.visit(p,g->g.type.equals("CLICK") && g.button.equals(press.button) && g.ticks()>previous && g.ticks()<=elapsed
            && (g.held.isEmpty() || g.held.equals(press.item)) && g.point!=null && press.dim.equals(g.point.dimension)
            && g.point.ref().equals(press.ref) && g.target.equals(press.block));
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
