package cn.qszzhiyuan.qiying_npc;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.foundation.utility.worldWrappers.WrappedBlockAndTintGetter;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.apache.commons.lang3.tuple.MutablePair;

/** Only the visual copy of a contraption receives substitutes. Its real blocks, actors and storage stay intact. */
public final class CreateDisguiseClient {
    private static final Map<Contraption,SoundBarriers> walls = new WeakHashMap<>();

    // Index the real blocks on receipt, even if the contraption hasn't been rendered yet.
    public static void indexWalls(Contraption structure) {
        var barriers = new SoundBarriers();
        var block = QiyingNpc.SOUNDPROOF.get();
        structure.getBlocks().forEach((pos,info) -> {
            if (info.state().is(block)) barriers.set(pos,true);
        });
        if (barriers.empty()) walls.remove(structure);
        else walls.put(structure,barriers);
    }

    static void clearWalls() { walls.clear(); }
    static boolean hasWalls() { return !walls.isEmpty(); }

    static boolean silent(ClientLevel level, Vec3 source, Vec3 listener, boolean block, float partial) {
        for (var entry : walls.entrySet()) {
            var entity = entry.getKey().entity;
            if (entity == null || entity.level() != level || !entity.isAlive() || entity.getContraption() != entry.getKey()) continue;
            if (entry.getValue().blocks(entity.toLocalVector(source,partial),entity.toLocalVector(listener,partial))) return true;
        }
        if (!block) return false;
        var box = new AABB(source,source).inflate(.25);
        for (var entity : level.getEntitiesOfClass(AbstractContraptionEntity.class,box)) {
            var structure = entity.getContraption();
            if (structure == null || BlockDisguises.of(structure).empty()) continue;
            var local = BlockPos.containing(entity.toLocalVector(source,partial));
            var entry = BlockDisguises.of(structure).at(local);
            if (entry != null && entry.muted()) return true;
        }
        return false;
    }

    static void refresh(ClientLevel level, BlockPos pos, boolean hidden) {
        var entity = level.getBlockEntity(pos);
        if (entity == null) return;
        var visuals = dev.engine_room.flywheel.api.visualization.VisualizationManager.get(level);
        if (visuals == null) return;
        if (hidden) visuals.blockEntities().queueRemove(entity);
        else visuals.blockEntities().queueAdd(entity);
    }

    public static BlockDisguises.Skin skin(Contraption structure, BlockPos pos) {
        var entry = BlockDisguises.of(structure).at(pos);
        if (entry == null) return null;
        var real = structure.getBlocks().get(pos);
        return real != null && real.state().is(entry.original()) ? entry.skin() : null;
    }

    public static List<MutablePair<StructureBlockInfo,MovementContext>> visibleActors(Contraption structure,
            List<MutablePair<StructureBlockInfo,MovementContext>> actors) {
        if (actors.isEmpty() || BlockDisguises.of(structure).empty()) return actors;
        return actors.stream().filter(a -> skin(structure,a.left.pos()) == null).toList();
    }

    public static BakedModel texture(Contraption structure, BlockPos pos, BakedModel model) {
        var skin = skin(structure,pos);
        if (skin == null || !skin.texture()) return model;
        var original = structure.getBlocks().get(pos).state();
        var base = Minecraft.getInstance().getBlockRenderer().getBlockModel(original);
        return new DisguiseClient.Retextured(base,original,skin.state(),model,RandomSource.create(skin.state().getSeed(pos))) {
            @Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
                return model.getRenderTypes(skin.state(),random,ModelData.EMPTY);
            }
            @Override public ModelData getModelData(BlockAndTintGetter view, BlockPos pos, BlockState state, ModelData data) {
                return base.getModelData(view,pos,original,data);
            }
        };
    }

    public interface StructureView { Contraption qiyingNpc$structure(); }

    public static final class VisualWorld extends WrappedBlockAndTintGetter {
        public final Contraption structure;
        public VisualWorld(BlockAndTintGetter delegate, Contraption structure) {
            super(delegate);
            this.structure = structure;
        }
    }
}
