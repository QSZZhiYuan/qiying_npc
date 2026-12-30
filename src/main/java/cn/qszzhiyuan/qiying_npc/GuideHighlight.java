package cn.qszzhiyuan.qiying_npc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=QiyingNpc.MOD_ID,value=Dist.CLIENT)
final class GuideHighlight {
    private static final RandomSource RANDOM=RandomSource.create();

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        // Vanilla flushes the glowing entity mask just before AFTER_BLOCK_ENTITIES.
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var guide=GuideScreen.highlight(mc);
        if(guide==null || mc.options.hideGui || !event.getLevelRenderer().shouldShowEntityOutlines()) return;
        if(guide.carrier()!=null) {
            if(BlockRef.create()) CreateTargetClient.highlight(event,guide.highlighted(),guide.color());
            return;
        }
        var pos=BlockPos.of(guide.highlight());
        var level=mc.level;
        if(!level.hasChunkAt(pos) || !event.getFrustum().isVisible(new AABB(pos).inflate(1))) return;
        var state=DisguiseClient.breakingState(level,pos,level.getBlockState(pos));
        var camera=event.getCamera().getPosition();
        var pose=event.getPoseStack();
        pose.pushPose();
        try {
            pose.translate(pos.getX()-camera.x,pos.getY()-camera.y,pos.getZ()-camera.z);
            draw(event,level,pos,state,guide.color());
        } finally {pose.popPose();}
    }
    static void draw(RenderLevelStageEvent event,net.minecraft.world.level.BlockAndTintGetter level,BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state,int rgb) {
        if(state.isAir() || state.getRenderShape()==RenderShape.INVISIBLE) return;
        var mc=Minecraft.getInstance();
        var pose=event.getPoseStack();
        var renderer=mc.getBlockRenderer();
        var outlines=mc.renderBuffers().outlineBufferSource();
        outlines.setColor(rgb>>16&255,rgb>>8&255,rgb&255,255);
        pose.pushPose();
        try {
            event.getLevelRenderer().requestOutlineEffect();
            var mask=outlines.getBuffer(RenderType.outline(TextureAtlas.LOCATION_BLOCKS));
            if(state.getRenderShape()==RenderShape.MODEL) {
                var data=renderer.getBlockModel(state).getModelData(level,pos,state,level.getModelData(pos));
                renderer.renderBatched(state,pos,level,pose,mask,false,RANDOM,data,null);
            } else {
                // Animated blocks such as chests have no baked quads. Fill their selection shape
                // in the mask only, without running a block entity renderer a second time.
                state.getShape(level,pos).forAllBoxes((x,y,z,u,v,w)->{
                    pose.pushPose();
                    try {
                        pose.translate(x,y,z);
                        pose.scale((float)(u-x),(float)(v-y),(float)(w-z));
                        renderer.renderBatched(Blocks.STONE.defaultBlockState(),pos,level,pose,mask,false,RANDOM,ModelData.EMPTY,null);
                    } finally {pose.popPose();}
                });
            }
        } finally {
            pose.popPose();
            outlines.setColor(255,255,255,255);
        }
    }
}
