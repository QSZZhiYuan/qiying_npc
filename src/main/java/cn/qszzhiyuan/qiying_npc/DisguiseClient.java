package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Quaternionf;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

@EventBusSubscriber(modid=QiyingNpc.MOD_ID,value=Dist.CLIENT)
public final class DisguiseClient {
    private static final boolean SABLE = ModList.get().isLoaded("sable");
    private static final boolean CREATE = ModList.get().isLoaded("create");
    record Placement(Vec3 origin, Quaternionf rotation) {
        void apply(com.mojang.blaze3d.vertex.PoseStack stack, Vec3 camera) {
            stack.translate(origin.x-camera.x,origin.y-camera.y,origin.z-camera.z);
            if (rotation != null) stack.mulPose(rotation);
        }
    }
    private static Placement placement(BlockPos pos, RenderLevelStageEvent event) {
        if (SABLE) {
            var moving = SableDisguiseClient.placement(pos,event.getPartialTick().getGameTimeDeltaPartialTick(false));
            if (moving != null) return moving;
        }
        return new Placement(Vec3.atLowerCornerOf(pos),null);
    }
    private static final Map<ChunkPos,Map<BlockPos,BlockEntity>> displays = new HashMap<>();

    static void receive(BlockDisguises.Update msg) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(msg.dimension())) return;
        var chunk = level.getChunkSource().getChunkNow(msg.chunk().x,msg.chunk().z);
        if (chunk == null || !chunk.getPos().equals(msg.chunk())) return;
        var data = chunk.getData(BlockDisguises.TYPE);
        var dirty = new HashSet<BlockPos>();
        var models = displays.computeIfAbsent(msg.chunk(),key -> new HashMap<>());
        if (msg.full()) {
            dirty.addAll(data.entries.keySet());
            data.entries.clear();
            models.clear();
        }
        msg.changes().forEach((pos,entry) -> {
            if (level.isOutsideBuildHeight(pos)) return;
            models.remove(pos);
            if (entry == null) data.entries.remove(pos);
            else {
                var state = entry.skin() == null ? null : entry.skin().state();
                if (state != null && state.getRenderShape() != RenderShape.MODEL && !entry.skin().hidden()) {
                    if (!BlockDisguises.modelSource(state)) return;
                    var display = ((EntityBlock)state.getBlock()).newBlockEntity(pos,state);
                    if (display == null) return;
                    display.setLevel(level);
                    models.put(pos,display);
                }
                data.entries.put(pos,entry);
            }
            dirty.add(pos);
        });
        if (models.isEmpty()) displays.remove(msg.chunk());
        if (data.entries.isEmpty()) chunk.removeData(BlockDisguises.TYPE);
        for (var pos : dirty) {
            var state = chunk.getBlockState(pos);
            level.sendBlockUpdated(pos,state,state,Block.UPDATE_CLIENTS);
            if (CREATE && state.hasBlockEntity()) CreateDisguiseClient.refresh(level,pos,masked(level,pos));
        }
    }

    @SubscribeEvent public static void unload(ChunkEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            forget(event.getChunk().getPos());
        }
    }

    public static void forget(ChunkPos chunk) {
        displays.remove(chunk);
        DisguiseSound.unload(chunk);
    }

    @SubscribeEvent public static void unloadLevel(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            displays.clear();
            DisguiseSound.clear();
        }
    }

    @SubscribeEvent public static void renderDisplays(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || displays.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var dispatcher = mc.getBlockEntityRenderDispatcher();
        var buffers = mc.renderBuffers().bufferSource();
        for (var models : displays.values()) for (var display : models.values()) {
            var pos = display.getBlockPos();
            if (display.getLevel() != mc.level) continue;
            var place = placement(pos,event);
            if (place.origin.distanceToSqr(camera) > 65*65 ||
                    !event.getFrustum().isVisible(new AABB(place.origin,place.origin).inflate(2))) continue;
            var skin = BlockDisguises.get(mc.level,pos);
            if (skin == null || skin.state() != display.getBlockState()) continue;
            pose.pushPose();
            try {
                place.apply(pose,camera);
                dispatcher.renderItem(display,pose,buffers,displayLight(mc.level,pos),OverlayTexture.NO_OVERLAY);
            } finally {
                pose.popPose();
            }
        }
    }

    // Opaque originals have no light inside them. Sample the same light their exposed faces receive.
    private static int displayLight(Level level, BlockPos pos) {
        int light = LevelRenderer.getLightColor(level,pos);
        if (!level.getBlockState(pos).canOcclude()) return light;
        int block = LightTexture.block(light), sky = LightTexture.sky(light);
        var neighbor = new BlockPos.MutableBlockPos();
        for (var face : Direction.values()) {
            int sample = LevelRenderer.getLightColor(level,neighbor.setWithOffset(pos,face));
            block = Math.max(block,LightTexture.block(sample));
            sky = Math.max(sky,LightTexture.sky(sample));
        }
        return LightTexture.pack(block,sky);
    }

    public static boolean masked(Level level, BlockPos pos) {
        return level != null && level.isClientSide && BlockDisguises.get(level,pos) != null;
    }

    public static BlockState breakingState(Level level, BlockPos pos, BlockState original) {
        var skin = BlockDisguises.get(level,pos);
        return skin == null || skin.texture() ? original : skin.state();
    }

    private static boolean editing(Minecraft mc) {
        return mc.player != null && mc.player.hasPermissions(2) && mc.player.isHolding(QiyingNpc.DISGUISE.get());
    }

    @SubscribeEvent public static void highlight(RenderHighlightEvent.Block event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var pos = event.getTarget().getBlockPos();
        var skin = BlockDisguises.get(mc.level,pos);
        if (skin == null || (skin.texture() && !editing(mc))) return;
        event.setCanceled(true);
        if (skin.hidden() || editing(mc)) return;
        var camera = event.getCamera().getPosition();
        LevelRenderer.renderVoxelShape(event.getPoseStack(),event.getMultiBufferSource().getBuffer(RenderType.lines()),
            skin.state().getShape(mc.level,pos),pos.getX()-camera.x,pos.getY()-camera.y,pos.getZ()-camera.z,0,0,0,.4f,false);
    }

    @SubscribeEvent public static void markers(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.player.hasPermissions(2)) return;
        boolean editing = editing(mc);
        if (!editing && !mc.player.isHolding(QiyingNpc.SOUNDPROOF_ITEM.get())) return;
        var camera = event.getCamera().getPosition();
        var center = mc.player.chunkPosition();
        var lines = mc.renderBuffers().bufferSource().getBuffer(RenderType.lines());
        java.util.function.Consumer<ChunkPos> visit = chunk -> {
            for (var pos : DisguiseSound.walls(chunk)) marker(event,lines,pos,.52f,.77f,1);
            if (!editing) return;
            var data = BlockDisguises.find(mc.level.getChunkSource().getChunkNow(chunk.x,chunk.z));
            if (data == null) return;
            data.entries.forEach((pos,entry) -> {
                boolean hidden = entry.skin() != null && entry.skin().hidden();
                if (entry.skin() == null) marker(event,lines,pos,.91f,.50f,.99f);
                else marker(event,lines,pos,hidden ? .2f : 1f,hidden ? .95f : .7f,hidden ? 1f : .16f);
            });
        };
        for (int x=center.x-1;x<=center.x+1;x++) for (int z=center.z-1;z<=center.z+1;z++) visit.accept(new ChunkPos(x,z));
        if (SABLE) SableDisguiseClient.nearby(mc.level,camera,visit);
    }

    private static void marker(RenderLevelStageEvent event, com.mojang.blaze3d.vertex.VertexConsumer lines,
                               BlockPos pos, float red, float green, float blue) {
        var camera = event.getCamera().getPosition();
        var place = placement(pos,event);
        if (place.origin.distanceToSqr(camera) > 144 || !event.getFrustum().isVisible(new AABB(place.origin,place.origin).inflate(2))) return;
        var pose = event.getPoseStack();
        pose.pushPose();
        place.apply(pose,camera);
        LevelRenderer.renderLineBox(pose,lines,new AABB(BlockPos.ZERO).inflate(.004),red,green,blue,.94f);
        pose.popPose();
    }

    @SubscribeEvent public static void geometry(AddSectionGeometryEvent event) {
        var level = event.getLevel();
        var origin = event.getSectionOrigin();
        var chunk = level.getChunkSource().getChunkNow(origin.getX() >> 4,origin.getZ() >> 4);
        var data = BlockDisguises.find(chunk);
        if (data == null) return;
        // Take the real state and model data on the client thread, before the section is meshed.
        data.entries.forEach((pos,entry) -> {
            if (entry.skin() == null || !entry.skin().texture() || (pos.getY() >> 4) != (origin.getY() >> 4)) return;
            var original = chunk.getBlockState(pos);
            if (!original.is(entry.original())) return;
            var renderer = Minecraft.getInstance().getBlockRenderer();
            var model = renderer.getBlockModel(original);
            var modelData = model.getModelData(level,pos,original,level.getModelData(pos));
            var material = entry.skin().state();
            var source = renderer.getBlockModel(material);
            var random = RandomSource.create(material.getSeed(pos));
            var layers = source.getRenderTypes(material,random,ModelData.EMPTY);
            if (layers.isEmpty()) return;
            var wrapped = new Retextured(model,original,material,source,random);
            event.addRenderer(context -> {
                var pose = context.getPoseStack();
                pose.pushPose();
                try {
                    var offset = original.getOffset(context.getRegion(),pos).subtract(material.getOffset(context.getRegion(),pos));
                    pose.translate((pos.getX() & 15)+offset.x,(pos.getY() & 15)+offset.y,(pos.getZ() & 15)+offset.z);
                    var layer = layers.iterator().next();
                    renderer.getModelRenderer().tesselateBlock(context.getRegion(),wrapped,material,pos,pose,
                        context.getOrCreateChunkBuffer(layer),true,RandomSource.create(),original.getSeed(pos),
                        OverlayTexture.NO_OVERLAY,modelData,layer);
                } finally {
                    pose.popPose();
                }
            });
        });
    }

    /** Retain each quad's shape, UV subregion and orientation, with the donor's face sprite and tint. */
    static class Retextured extends BakedModelWrapper<BakedModel> {
        private final Map<Direction,BakedQuad> faces = new EnumMap<>(Direction.class);
        private final TextureAtlasSprite fallback;
        private final BlockState original;

        Retextured(BakedModel model, BlockState original, BlockState material, BakedModel source, RandomSource random) {
            super(model);
            this.original = original;
            fallback = source.getParticleIcon(ModelData.EMPTY);
            for (var face : Direction.values()) {
                var quads = source.getQuads(material,face,random,ModelData.EMPTY,null);
                if (!quads.isEmpty()) faces.put(face,quads.getFirst());
            }
            for (var quad : source.getQuads(material,null,random,ModelData.EMPTY,null))
                faces.putIfAbsent(quad.getDirection(),quad);
        }

        @Override public List<BakedQuad> getQuads(BlockState state, Direction face, RandomSource random,
                                                   ModelData data, RenderType layer) {
            var base = originalModel.getQuads(original,face,random,data,null);
            if (base.isEmpty()) return base;
            var result = new ArrayList<BakedQuad>(base.size());
            for (var quad : base) {
                var donor = faces.get(quad.getDirection());
                var sprite = donor == null ? fallback : donor.getSprite();
                var old = quad.getSprite();
                int[] vertices = quad.getVertices().clone();
                int stride = vertices.length/4;
                for (int vertex=0; vertex<4; vertex++) {
                    int i = vertex*stride;
                    float u = old.getUOffset(Float.intBitsToFloat(vertices[i+4]));
                    float v = old.getVOffset(Float.intBitsToFloat(vertices[i+5]));
                    vertices[i+4] = Float.floatToRawIntBits(sprite.getU(u));
                    vertices[i+5] = Float.floatToRawIntBits(sprite.getV(v));
                }
                result.add(new BakedQuad(vertices,donor == null ? -1 : donor.getTintIndex(),
                    quad.getDirection(),sprite,quad.isShade(),quad.hasAmbientOcclusion()));
            }
            return result;
        }
    }
}
