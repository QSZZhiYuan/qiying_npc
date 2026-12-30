package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class DisguiseCollisionMixin {
    // The no-context overload has a precomputed fast path. Both overloads must consult the override.
    @Inject(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$cachedShape(BlockGetter view, BlockPos pos, CallbackInfoReturnable<VoxelShape> ci) {
        var replacement = BlockDisguises.collision(view,pos,(BlockState)(Object)this);
        if (replacement != null) ci.setReturnValue(replacement.getCollisionShape(view,pos));
    }

    @Inject(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$entityShape(BlockGetter view, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> ci) {
        var replacement = BlockDisguises.collision(view,pos,(BlockState)(Object)this);
        if (replacement != null) ci.setReturnValue(replacement.getCollisionShape(view,pos,context));
    }
}
