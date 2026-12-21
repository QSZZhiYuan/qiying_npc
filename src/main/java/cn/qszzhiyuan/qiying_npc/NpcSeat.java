package cn.qszzhiyuan.qiying_npc;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.minecraft.core.Direction;

/** Ordinary blocks only. The passenger tree is saved by vanilla with its anchor. */
final class NpcSeat extends Entity {
    private BlockPos anchor;
    private UUID viewer;

    NpcSeat(EntityType<?> type,Level level) {
        super(type,level);
        noPhysics=true;
        setNoGravity(true);
        setInvulnerable(true);
    }
    static boolean sit(CustomNpc npc,BlockPos pos) {
        var level=npc.level();
        if(!level.getEntitiesOfClass(NpcSeat.class,new AABB(pos).inflate(.6),
            s->pos.equals(s.anchor) && s.isVehicle() && java.util.Objects.equals(s.viewer,npc.owner())).isEmpty()) return false;
        var seat=QiyingNpc.SEAT.get().create(level);
        if(seat==null) return false;
        seat.anchor=pos.immutable();
        seat.viewer=npc.owner();
        seat.align();
        if(!level.addFreshEntity(seat)) return false;
        if(npc.startRiding(seat,true)) return true;
        seat.discard();
        return false;
    }
    private void align() {
        var state=level().getBlockState(anchor);
        var shape=state.getCollisionShape(level(),anchor);
        if(shape.isEmpty()) shape=state.getShape(level(),anchor);
        double surface=shape.max(Direction.Axis.Y,.5,.5);
        if(!Double.isFinite(surface)) surface=shape.isEmpty()?1:shape.max(Direction.Axis.Y);
        setPos(anchor.getX()+.5,anchor.getY()+surface,anchor.getZ()+.5);
    }
    @Override public void tick() {
        if(level().isClientSide) return;
        if(!isVehicle() || anchor==null || level().isEmptyBlock(anchor)) {discard();return;}
        if(tickCount%10==0) align();
    }
    @Override protected void positionRider(Entity entity,MoveFunction move) {
        if(hasPassenger(entity)) move.accept(entity,getX(),getY(),getZ());
    }
    @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {return position();}
    @Override public boolean broadcastToPlayer(ServerPlayer p) {
        return (viewer==null || viewer.equals(p.getUUID())) && super.broadcastToPlayer(p);
    }
    @Override public boolean shouldBeSaved() {return viewer==null && isVehicle() && super.shouldBeSaved();}
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        if(anchor!=null) tag.putLong("Block",anchor.asLong());
    }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        if(tag.contains("Block")) anchor=BlockPos.of(tag.getLong("Block"));
    }
}
