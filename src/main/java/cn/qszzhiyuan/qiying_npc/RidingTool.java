package cn.qszzhiyuan.qiying_npc;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

final class RidingTool extends Item {
    private static final Map<ServerPlayer,UUID> selected=new WeakHashMap<>();
    RidingTool() {super(new Properties().stacksTo(1));}

    // Create normally handles station keepers before mobInteract. Reserve only our tools.
    static void interact(PlayerInteractEvent.EntityInteractSpecific event) {
        if(event.getHand()!=InteractionHand.MAIN_HAND || !(event.getTarget() instanceof CustomNpc npc)) return;
        var stack=event.getItemStack();
        if(stack.is(QiyingNpc.RIDER.get()) || stack.is(QiyingNpc.EDITOR.get()) ||
           stack.is(QiyingNpc.ROUTER.get()) || stack.is(QiyingNpc.COPY.get())) {
            event.setCancellationResult(npc.mobInteract(event.getEntity(),event.getHand()));
            event.setCanceled(true);
        }
    }
    private static InteractionResult note(ServerPlayer p,String key,Object... args) {
        p.displayClientMessage(Component.translatable(key,args),true);
        return InteractionResult.SUCCESS;
    }
    private static CustomNpc passenger(ServerPlayer p) {
        var id=selected.get(p);
        if(id!=null && p.serverLevel().getEntity(id) instanceof CustomNpc n && n.isAlive() && n.visibleTo(p)) return n;
        selected.remove(p);
        return null;
    }
    static InteractionResult select(Player player,CustomNpc target) {
        if(!(player instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if(!QiyingNpc.requireOperator(p) || !target.visibleTo(p) || !target.isAlive()) return InteractionResult.FAIL;
        if(p.isShiftKeyDown()) {
            selected.remove(p);
            if(!target.isPassenger()) return note(p,"qiying.ride.selection_cleared");
            target.stopRiding();
            return note(p,target.isPassenger()?"qiying.ride.cannot_dismount":"qiying.ride.dismounted");
        }
        var npc=passenger(p);
        if(npc==null) {
            selected.put(p,target.getUUID());
            return note(p,"qiying.ride.selected",target.label());
        }
        if(npc==target) return note(p,"qiying.ride.choose_another_npc_or_block_an");
        if(!Objects.equals(npc.owner(),target.owner())) return note(p,"qiying.ride.personal_and_shared_npcs_cannot_ride");
        if(target.isVehicle() || target.isPassengerOfSameVehicle(npc)) return note(p,"qiying.ride.target_has_a_passenger_or_shares");
        if(!npc.startRiding(target,true)) return note(p,"qiying.ride.cannot_ride_this_npc");
        return finish(p,npc);
    }
    private static InteractionResult finish(ServerPlayer p,CustomNpc npc) {
        selected.remove(p);
        npc.getNavigation().stop();
        npc.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        npc.fallDistance=0;
        npc.getVehicle().positionRider(npc);
        return note(p,"qiying.ride.seated_sneak_and_right_click_the");
    }
    @Override public InteractionResult onItemUseFirst(ItemStack stack,UseOnContext ctx) {
        if(!(ctx.getPlayer() instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if(!QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var npc=passenger(p);
        if(npc==null) return note(p,"qiying.ride.right_click_an_npc_first");
        var pos=ctx.getClickedPos();
        var level=p.serverLevel();
        var state=level.getBlockState(pos);
        if(state.isAir() || !level.getWorldBorder().isWithinBounds(pos)) return note(p,"qiying.ride.select_a_valid_block");
        if(ModList.get().isLoaded("create")) {
            try {
                var api=CreateSeat.api();
                if(api.type.isInstance(state.getBlock())) {
                    if(npc.owner()!=null) return note(p,"qiying.ride.create_seats_are_shared_select_a");
                    if((boolean)api.occupied.invoke(null,level,pos)) return note(p,"qiying.ride.seat_occupied");
                    if(!(boolean)api.allowed.invoke(null,npc)) return note(p,"qiying.ride.create_does_not_allow_this_character");
                    var previous=npc.getVehicle();
                    api.sit.invoke(null,level,pos,npc);
                    if(!npc.isPassenger() || npc.getVehicle()==previous) return note(p,"qiying.ride.failed_to_use_create_seat");
                    return finish(p,npc);
                }
            } catch(ReflectiveOperationException | LinkageError ex) {
                if(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("create")) {
                    com.mojang.logging.LogUtils.getLogger().warn("Cannot use Create seat API",ex);
                    return note(p,"qiying.ride.create_seat_api_unavailable_check_the");
                }
            }
        }
        if(!NpcSeat.sit(npc,pos)) return note(p,"qiying.ride.position_occupied_or_unsuitable_for_sitting");
        return finish(p,npc);
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        if(player instanceof ServerPlayer p && QiyingNpc.requireOperator(p)) {
            selected.remove(p);
            note(p,"qiying.ride.selection_cleared");
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }
    // Keep Create optional. Its actual SeatEntity is required for stock keepers and train assembly.
    private record CreateSeat(Class<?> type,Method occupied,Method allowed,Method sit) {
        private static CreateSeat cached;
        static CreateSeat api() throws ReflectiveOperationException {
            if(cached==null) {
                var type=Class.forName("com.simibubi.create.content.contraptions.actors.seat.SeatBlock");
                cached=new CreateSeat(type,type.getMethod("isSeatOccupied",Level.class,BlockPos.class),
                    type.getMethod("canBePickedUp",Entity.class),type.getMethod("sitDown",Level.class,BlockPos.class,Entity.class));
            }
            return cached;
        }
    }
}
