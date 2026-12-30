package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.PacketDistributor;

final class DisguiseTool extends Item {
    private record Session(UUID id, ResourceKey<Level> dimension, BlockPos pos, InteractionHand hand,
                           Block original, BlockDisguises.Entry previous, long expires) {}
    record Panel(UUID id, long pos, int original, int current, boolean texture, int sample, boolean sampleTexture,
                 boolean muted, boolean collision) {}
    private record Brush(BlockDisguises.Skin skin, boolean muted, boolean collision) {}
    private static final Map<ServerPlayer,Session> sessions = new WeakHashMap<>();
    private static final Map<ServerPlayer,Brush> brushes = new WeakHashMap<>();

    DisguiseTool() { super(new Properties().stacksTo(1)); }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("qiying.disguise.help").withColor(0xffda88));
        lines.add(Component.translatable("qiying.disguise.repeat").withColor(0x72e1cb));
    }

    private static boolean reachable(ServerPlayer p, BlockPos pos) {
        var level = p.serverLevel();
        return !p.isSpectator() && p.canInteractWithBlock(pos,1) && level.isInWorldBounds(pos)
            && level.getWorldBorder().isWithinBounds(pos) && level.hasChunkAt(pos) && level.mayInteract(p,pos);
    }

    private static void tip(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable("qiying.disguise."+key,args),true);
    }

    // Run before the clicked block opens a container, toggles a switch, etc.
    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        if (ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if (!(ctx.getPlayer() instanceof ServerPlayer p) || !QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var pos = ctx.getClickedPos().immutable();
        if (!reachable(p,pos)) return InteractionResult.FAIL;
        var state = p.level().getBlockState(pos);
        if (state.isAir()) return InteractionResult.FAIL;
        var previous = BlockDisguises.entry(p.level(),pos);
        var current = previous == null ? null : previous.skin();
        var brush = brushes.get(p);
        sessions.remove(p);
        if (p.isShiftKeyDown() && brush != null) {
            apply(p,pos,brush.skin,brush.muted,brush.collision);
        } else {
            var session = new Session(UUID.randomUUID(),p.level().dimension(),pos,ctx.getHand(),state.getBlock(),
                previous,p.level().getGameTime()+6000);
            sessions.put(p,session);
            var panel = new Panel(session.id,pos.asLong(),Block.getId(state),
                current == null ? -1 : Block.getId(current.state()),current != null && current.texture(),
                brush == null ? -1 : Block.getId(brush.skin.state()),brush != null && brush.skin.texture(),
                previous != null && previous.muted(),previous != null && previous.collision());
            PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("disguise",0,NpcConfig.JSON.toJson(panel)));
        }
        return InteractionResult.CONSUME;
    }

    static void receive(ServerPlayer p, NpcNetwork.ToServer msg) {
        var session = sessions.get(p);
        if (session == null || !session.id.equals(msg.uuid()) || !QiyingNpc.requireOperator(p)) return;
        sessions.remove(p);
        var level = p.serverLevel();
        var pos = session.pos;
        if (!p.getItemInHand(session.hand).is(QiyingNpc.DISGUISE.get()) || level.dimension() != session.dimension
                || level.getGameTime() > session.expires || !reachable(p,pos)
                || !level.getBlockState(pos).is(session.original)
                || !Objects.equals(BlockDisguises.entry(level,pos),session.previous)) {
            tip(p,"stale");
            return;
        }
        boolean muted = (msg.entity() & 1) != 0, collision = (msg.entity() & 2) != 0;
        switch (msg.data()) {
            case "settings" -> {
                var skin = session.previous == null ? null : session.previous.skin();
                BlockDisguises.set(level,pos,skin,muted,collision);
                tip(p,"settings");
            }
            case "restore" -> {
                BlockDisguises.set(level,pos,null);
                tip(p,"restored");
            }
            case "hide" -> apply(p,pos,new BlockDisguises.Skin(Blocks.AIR.defaultBlockState(),false),muted,false);
            case "sample" -> {
                var state = level.getBlockState(pos);
                if (!BlockDisguises.modelSource(state)) { tip(p,"unsupported"); return; }
                brushes.put(p,new Brush(new BlockDisguises.Skin(state,false),muted,collision));
                tip(p,"sampled",state.getBlock().getName());
            }
            case "model", "texture" -> {
                var state = Block.BLOCK_STATE_REGISTRY.byId(msg.number());
                if (state == null || state.isAir()) { tip(p,"unsupported"); return; }
                apply(p,pos,new BlockDisguises.Skin(state,msg.data().equals("texture")),muted,collision);
            }
        }
    }

    private static void apply(ServerPlayer p, BlockPos pos, BlockDisguises.Skin skin, boolean muted, boolean collision) {
        var level = p.serverLevel();
        if (!skin.supports(level.getBlockState(pos)) || !skin.state().getBlock().isEnabled(level.enabledFeatures())) {
            tip(p,"unsupported");
            return;
        }
        BlockDisguises.set(level,pos,skin,muted,collision);
        brushes.put(p,new Brush(skin,muted,collision));
        if (skin.hidden()) tip(p,"hidden");
        else tip(p,skin.texture() ? "textured" : "applied",skin.state().getBlock().getName());
    }
}
