package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** An editor session may outlive the initial click so a builder can walk to each point. */
final class RouteTool extends Item {
    record Task(String id,String title) {}
    record Panel(UUID uuid,int revision,String name,NpcRoute route,List<Task> tasks,NpcRoute.Waypoint here) {}
    private record Binding(UUID id,String dim,long expires,int revision,boolean editing,NpcRoute draft) {}
    private static final Map<ServerPlayer,Binding> bindings=new WeakHashMap<>();
    RouteTool() {super(new Item.Properties().stacksTo(1));}
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player p,InteractionHand hand) {
        if(p instanceof ServerPlayer sp) open(sp,null,null);
        return InteractionResultHolder.sidedSuccess(p.getItemInHand(hand),level.isClientSide);
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if(ctx.getPlayer() instanceof ServerPlayer p) open(p,null,p.isShiftKeyDown()?ctx.getClickedPos().relative(ctx.getClickedFace()):null);
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }
    private static CustomNpc selected(ServerPlayer p) {
        var b=bindings.get(p);
        if(b==null || !b.dim.equals(p.level().dimension().location().toString()) || b.expires<p.level().getGameTime()) return null;
        return p.serverLevel().getEntity(b.id) instanceof CustomNpc n && n.isAlive() && n.visibleTo(p) && p.distanceToSqr(n)<=128*128?n:null;
    }
    static boolean editing(CustomNpc n) {
        for(var e:bindings.entrySet()) if(e.getValue().editing && e.getValue().id.equals(n.getUUID())
            && !e.getKey().hasDisconnected() && selected(e.getKey())==n) return true;
        return false;
    }
    private static void bind(ServerPlayer p,CustomNpc n,boolean editing,NpcRoute draft) {
        bindings.put(p,new Binding(n.getUUID(),p.level().dimension().location().toString(),p.level().getGameTime()+12000,n.revision,editing,draft));
    }
    static void open(ServerPlayer p,CustomNpc clicked,BlockPos point) {
        if(!p.hasPermissions(2)) {p.displayClientMessage(Component.translatable("qiying.no_permission"),true);return;}
        var last=selected(p);
        var n=clicked!=null?clicked:last;
        if(n==null && point==null) n=p.level().getEntitiesOfClass(CustomNpc.class,p.getBoundingBox().inflate(8),
            a->a.isAlive() && a.visibleTo(p) && !a.naturalInstance && p.distanceToSqr(a)<=64)
            .stream().min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
        if(n==null || n.naturalInstance || !n.visibleTo(p)) {
            p.displayClientMessage(Component.translatable("qiying.route_select"),true);return;
        }
        var c=NpcWorld.of(p.server).editorCopy(n);
        var old=bindings.get(p);
        var r=last==n && old.revision==n.revision && old.draft!=null?old.draft:c.route;
        r.dimension=p.level().dimension().location().toString();
        var here=new NpcRoute.Waypoint(n.blockPosition());
        if(r.points.isEmpty()) r.points.add(here);
        if(point!=null) {
            if(r.points.size()>=NpcRoute.MAX) {p.displayClientMessage(Component.translatable("qiying.route_full"),true);return;}
            var wp=new NpcRoute.Waypoint(point);
            r.points.add(wp);
            bind(p,n,false,r);
            p.displayClientMessage(Component.translatable("qiying.route_added",r.points.size(),wp.label()),true);
            return;
        }
        bind(p,n,true,r);
        NpcNetwork.send(p,"route",n,new Panel(n.getUUID(),n.revision,n.config.name,r,
            c.quests.stream().map(q->new Task(q.id,q.title)).toList(),here));
    }
    private static void reject(ServerPlayer p,int id,String key) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("rejected",id,NpcConfig.JSON.toJson(key)));
    }
    static void receive(ServerPlayer p,NpcNetwork.ToServer msg) {
        var n=selected(p);
        if(n==null || !n.getUUID().equals(msg.uuid()) || n.getId()!=msg.entity() || !p.hasPermissions(2)) {
            reject(p,msg.entity(),"qiying.out_of_reach");return;
        }
        var world=NpcWorld.of(p.server);
        if(bindings.get(p).revision!=msg.number() || world.revision(n)!=msg.number()) {
            bindings.remove(p);reject(p,msg.entity(),"qiying.stale");return;
        }
        boolean close=msg.kind().equals("routeClose");
        if(close && msg.data().isEmpty()) {bind(p,n,false,null);return;}
        NpcRoute r;
        try {
            r=NpcConfig.JSON.fromJson(msg.data(),NpcRoute.class);if(r==null) return;
            r.clean();
        } catch(RuntimeException | StackOverflowError bad) {reject(p,msg.entity(),"qiying.bad_position");return;}
        r.dimension=p.level().dimension().location().toString();
        if(close) {bind(p,n,false,r);return;}
        var c=world.editorCopy(n);
        String error=r.validate(c,p.serverLevel());
        if(error!=null) {reject(p,msg.entity(),error);return;}
        c.route=r;
        String json=NpcConfig.JSON.toJson(c);
        if(json.length()>NpcConfig.MAX_JSON-256 || NpcNetwork.modifiedUtfLength(json)>64000) {reject(p,msg.entity(),"qiying.too_large");return;}
        var source=RouteActors.source(n);
        if(source==null) {reject(p,msg.entity(),"qiying.route_origin");return;}
        world.update(source,c);
        bind(p,n,false,null);
        NpcNetwork.send(p,"routeSaved",n,"");
        p.displayClientMessage(Component.translatable("qiying.saved"),true);
    }
}
