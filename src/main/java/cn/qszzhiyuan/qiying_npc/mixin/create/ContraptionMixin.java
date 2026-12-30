package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import cn.qszzhiyuan.qiying_npc.CreateDisguiseClient;
import cn.qszzhiyuan.qiying_npc.CreateTargets;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=Contraption.class,remap=false)
abstract class ContraptionMixin implements BlockDisguises.Carrier {
    @Unique private final BlockDisguises qiyingNpc$masks = new BlockDisguises();
    @Unique private BlockPos qiyingNpc$origin;
    @Unique private final java.util.Map<Long,BlockPos> qiyingNpc$placed=new java.util.HashMap<>();

    @Override public BlockDisguises qiyingNpc$disguises() { return qiyingNpc$masks; }

    // Capture only blocks actually being removed. Searching/previewing a contraption must have no side effects.
    @Inject(method="removeBlocksFromWorld",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/level/Level;removeBlockEntity(Lnet/minecraft/core/BlockPos;)V"))
    private void qiyingNpc$capture(Level world, BlockPos offset, CallbackInfo ci, @Local StructureBlockInfo block) {
        var contraption = (Contraption)(Object)this;
        var entry = BlockDisguises.entry(world,block.pos().offset(contraption.anchor).offset(offset));
        if (entry != null && contraption.getBlocks().containsKey(block.pos()))
            qiyingNpc$masks.capture(block.pos(),new BlockDisguises.Entry(block.state().getBlock(),entry.skin(),entry.muted(),entry.collision()));
    }

    @Inject(method="removeBlocksFromWorld",at=@At("RETURN"))
    private void qiyingNpc$refreshCollision(Level world, BlockPos offset, CallbackInfo ci) {
        var contraption = (Contraption)(Object)this;
        if (!qiyingNpc$masks.empty() && contraption.entity != null) contraption.invalidateColliders();
        if(world instanceof ServerLevel server) {
            var origin=contraption.anchor.offset(offset);
            if(contraption.entity==null) qiyingNpc$origin=origin.immutable();
            else CreateTargets.assembled(server,contraption,origin);
        }
    }
    @Inject(method="onEntityCreated",at=@At("RETURN"))
    private void qiyingNpc$bind(AbstractContraptionEntity entity,CallbackInfo ci) {
        if(qiyingNpc$origin!=null && entity.level() instanceof ServerLevel server) {
            CreateTargets.assembled(server,(Contraption)(Object)this,qiyingNpc$origin);
            qiyingNpc$origin=null;
        }
    }
    @Inject(method="addBlocksToWorld",at=@At("RETURN"))
    private void qiyingNpc$restoreTargets(Level level, StructureTransform transform, CallbackInfo ci) {
        if(level instanceof ServerLevel server)
            CreateTargets.placed(server,(Contraption)(Object)this,qiyingNpc$placed,transform::applyWithoutOffsetUncentered);
        qiyingNpc$placed.clear();
    }

    @Inject(method="writeNBT",at=@At("RETURN"))
    private void qiyingNpc$save(HolderLookup.Provider provider, boolean spawn, CallbackInfoReturnable<CompoundTag> ci) {
        if (!qiyingNpc$masks.empty())
            ci.getReturnValue().put(BlockDisguises.MOVING_TAG,qiyingNpc$masks.serializeNBT(provider));
    }

    @Inject(method="readNBT",at=@At("RETURN"))
    private void qiyingNpc$load(Level level, CompoundTag nbt, boolean spawn, CallbackInfo ci) {
        qiyingNpc$masks.deserializeNBT(level.registryAccess(),nbt.getList(BlockDisguises.MOVING_TAG,Tag.TAG_COMPOUND));
        if (level.isClientSide) CreateDisguiseClient.indexWalls((Contraption)(Object)this);
    }

    @WrapOperation(method="addBlocksToWorld",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean qiyingNpc$place(Level level, BlockPos target, BlockState state, int flags, Operation<Boolean> place,
            @Local StructureBlockInfo block, @Local(argsOnly=true) StructureTransform transform) {
        boolean success = place.call(level,target,state,flags);
        if(!success || !(level instanceof ServerLevel server) || state.isAir() || !level.getBlockState(target).is(state.getBlock()))
            return success;
        qiyingNpc$placed.put(block.pos().asLong(),target.immutable());
        var entry = qiyingNpc$masks.at(block.pos());
        if (entry != null && block.state().is(entry.original())) {
            var moved = entry.moved(state.getBlock(),transform::apply);
            BlockDisguises.set(server,target,moved.skin(),moved.muted(),moved.collision());
        }
        return success;
    }
}
