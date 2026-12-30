package cn.qszzhiyuan.qiying_npc;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;

public final class SoundproofBlock extends Block {
    private static final MapCodec<SoundproofBlock> CODEC = simpleCodec(SoundproofBlock::new);
    SoundproofBlock(Properties properties) { super(properties); }
    @Override public MapCodec<SoundproofBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected float getShadeBrightness(BlockState state, BlockGetter view, BlockPos pos) { return 1; }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter view, BlockPos pos) { return true; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter view, BlockPos pos, CollisionContext context) {
        return context.isHoldingItem(asItem()) || context.isHoldingItem(QiyingNpc.DISGUISE.get())
            ? Shapes.block() : Shapes.empty();
    }

    static final class Placer extends BlockItem {
        Placer() { super(QiyingNpc.SOUNDPROOF.get(),new Item.Properties()); }
        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(Component.translatable("qiying.soundproof.help").withColor(0xffda88));
            lines.add(Component.translatable("qiying.soundproof.markers").withColor(0x87c4ff));
        }

        @Override public InteractionResult place(BlockPlaceContext context) {
            if (context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player && !QiyingNpc.requireOperator(player))
                return InteractionResult.FAIL;
            return super.place(context);
        }
    }
}
