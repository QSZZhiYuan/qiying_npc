package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Position-specific appearance, sound and collision overrides. The underlying block and its inventory stay intact. */
public final class BlockDisguises implements INBTSerializable<ListTag> {
    static final DeferredRegister<AttachmentType<?>> TYPES =
        DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, QiyingNpc.MOD_ID);
    static final java.util.function.Supplier<AttachmentType<BlockDisguises>> TYPE =
        TYPES.register("disguises", () -> AttachmentType.serializable(BlockDisguises::new).build());

    // Only create render-only block entities for known vanilla renderers. They never tick or join the world.
    static boolean modelSource(BlockState state) {
        if (state.isAir()) return false;
        if (state.getRenderShape() == RenderShape.MODEL) return true;
        var block = state.getBlock();
        return block instanceof EntityBlock && BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")
            && (block instanceof AbstractChestBlock<?> || block instanceof ShulkerBoxBlock
                || block instanceof BedBlock || block instanceof AbstractBannerBlock || block instanceof SignBlock
                || block instanceof AbstractSkullBlock || block instanceof DecoratedPotBlock || block instanceof ConduitBlock);
    }

    // Air is an explicit invisible appearance. A missing entry always means restore.
    public record Skin(BlockState state, boolean texture) {
        public boolean hidden() { return state.isAir(); }
        boolean supports(BlockState target) {
            if (target.isAir()) return false;
            if (texture) return target.getRenderShape() == RenderShape.MODEL && state.getRenderShape() == RenderShape.MODEL;
            return hidden() || modelSource(state);
        }
    }
    // A cheap negative filter for the very hot collision path. Only block types are retained, never levels or chunks.
    private static final Set<Block> collisionTypes = java.util.concurrent.ConcurrentHashMap.newKeySet();
    // A null skin is a sound-only override. Air is reserved for an invisible model.
    public record Entry(Block original, Skin skin, boolean muted, boolean collision) {
        Entry(Block original, Skin skin) { this(original,skin,false,false); }
        public Entry {
            collision &= skin != null && !skin.hidden();
            if (collision) collisionTypes.add(original);
        }
        public Entry moved(Block block, java.util.function.UnaryOperator<BlockState> transform) {
            var rotated = skin == null || skin.hidden() ? skin : new Skin(transform.apply(skin.state),skin.texture);
            return new Entry(block,rotated,muted,collision);
        }
    }
    public interface Carrier {
        BlockDisguises qiyingNpc$disguises();
    }
    public interface ChunkView {
        LevelChunk qiyingNpc$chunk(BlockPos pos);
    }
    public static final String MOVING_TAG = "qiying_npc:disguises";
    final Map<BlockPos,Entry> entries = new HashMap<>();
    public boolean empty() { return entries.isEmpty(); }
    public void capture(BlockPos local, Entry entry) { entries.put(local.immutable(),entry); }
    public Entry at(BlockPos pos) { return entries.get(pos); }
    public static BlockDisguises of(Object carrier) { return ((Carrier)carrier).qiyingNpc$disguises(); }

    static BlockDisguises find(LevelChunk chunk) {
        return chunk == null || !chunk.hasAttachments() ? null : chunk.getExistingDataOrNull(TYPE);
    }

    public static Entry entry(Level level, BlockPos pos) {
        if (level instanceof Carrier carrier) return carrier.qiyingNpc$disguises().at(pos);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var data = find(chunk);
        var entry = data == null ? null : data.at(pos);
        return entry != null && chunk.getBlockState(pos).is(entry.original) ? entry : null;
    }

    static Skin get(Level level, BlockPos pos) {
        var entry = entry(level,pos);
        return entry == null ? null : entry.skin;
    }

    public static BlockState collision(BlockGetter view, BlockPos pos, BlockState state) {
        if (!collisionTypes.contains(state.getBlock())) return null;
        BlockDisguises data;
        if (view instanceof Carrier carrier) data = carrier.qiyingNpc$disguises();
        else if (view instanceof ChunkView chunks) data = find(chunks.qiyingNpc$chunk(pos));
        else if (view instanceof LevelChunk chunk) data = find(chunk);
        else if (view instanceof Level level) {
            if (level instanceof ServerLevel server && !server.getServer().isSameThread()) return null;
            data = find(level.getChunkSource().getChunkNow(pos.getX() >> 4,pos.getZ() >> 4));
        } else return null;
        var entry = data == null ? null : data.at(pos);
        return entry != null && entry.collision && state.is(entry.original) && entry.skin.state != state
            ? entry.skin.state : null;
    }

    static void set(ServerLevel level, BlockPos pos, Skin skin) {
        set(level,pos,skin,false,false);
    }

    public static void set(ServerLevel level, BlockPos pos, Skin skin, boolean muted, boolean collision) {
        var chunk = level.getChunkAt(pos);
        var data = find(chunk);
        if (skin == null && !muted && (data == null || !data.entries.containsKey(pos))) return;
        if (data == null) data = chunk.getData(TYPE);
        var entry = skin == null && !muted ? null : new Entry(chunk.getBlockState(pos).getBlock(),skin,muted,collision);
        if (Objects.equals(data.entries.get(pos),entry)) return;
        if (entry == null) data.entries.remove(pos);
        else data.entries.put(pos.immutable(),entry);
        if (data.entries.isEmpty()) chunk.removeData(TYPE);
        chunk.setUnsaved(true);
        PacketDistributor.sendToPlayersTrackingChunk(level,chunk.getPos(),
            new Update(level.dimension().location(),chunk.getPos(),false,Collections.singletonMap(pos.immutable(),entry)));
    }

    public static void replaced(ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
        if (before.isAir() || before.is(after.getBlock())) return;
        var data = find(level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4));
        if (data != null && data.entries.containsKey(pos)) set(level,pos,null);
    }

    /** Both vanilla and Sodium call this on a private copy, before dispatching chunk workers. */
    public static void applyToCopy(LevelChunk chunk, int sectionY, PalettedContainer<BlockState> states) {
        var data = find(chunk);
        if (data == null) return;
        data.entries.forEach((pos,entry) -> {
            if (entry.skin == null || (pos.getY() >> 4) != sectionY) return;
            int x = pos.getX() & 15, y = pos.getY() & 15, z = pos.getZ() & 15;
            if (!states.get(x,y,z).is(entry.original)) return;
            // Texture-only geometry is added separately, using the original model's vertices.
            states.set(x,y,z,entry.skin.texture ? Blocks.AIR.defaultBlockState() : entry.skin.state);
        });
    }

    public static boolean hasAny(LevelChunk chunk) { return find(chunk) != null; }

    @Override public ListTag serializeNBT(HolderLookup.Provider provider) {
        var list = new ListTag();
        entries.forEach((pos,entry) -> {
            var tag = new CompoundTag();
            tag.putLong("Pos",pos.asLong());
            tag.putString("Block",BuiltInRegistries.BLOCK.getKey(entry.original).toString());
            if (entry.muted) tag.putBoolean("Muted",true);
            if (entry.collision) tag.putBoolean("Collision",true);
            if (entry.skin != null) {
                if (entry.skin.hidden()) tag.putBoolean("Hidden",true);
                else tag.put("Display",NbtUtils.writeBlockState(entry.skin.state));
                if (entry.skin.texture) tag.putBoolean("Texture",true);
            }
            list.add(tag);
        });
        return list;
    }

    @Override public void deserializeNBT(HolderLookup.Provider provider, ListTag list) {
        entries.clear();
        var blocks = provider.lookupOrThrow(Registries.BLOCK);
        for (var raw : list) {
            if (!(raw instanceof CompoundTag tag) || !tag.contains("Pos",Tag.TAG_LONG)) continue;
            var id = ResourceLocation.tryParse(tag.getString("Block"));
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) continue;
            var original = BuiltInRegistries.BLOCK.get(id);
            boolean hidden = tag.getBoolean("Hidden");
            var display = tag.getCompound("Display");
            boolean muted = tag.getBoolean("Muted");
            Skin skin = null;
            if (hidden || ResourceLocation.tryParse(display.getString("Name")) != null) {
                var state = hidden ? Blocks.AIR.defaultBlockState() : NbtUtils.readBlockState(blocks,display);
                var candidate = new Skin(state,tag.getBoolean("Texture"));
                if (hidden == candidate.hidden() && candidate.supports(original.defaultBlockState())) skin = candidate;
            }
            if (skin != null || muted)
                capture(BlockPos.of(tag.getLong("Pos")),new Entry(original,skin,muted,tag.getBoolean("Collision")));
        }
    }

    // Full snapshots are sent only after vanilla chunk data. Later edits send a single position.
    static void watch(ChunkWatchEvent.Sent event) {
        var update = snapshot(event.getChunk());
        if (update != null) PacketDistributor.sendToPlayer(event.getPlayer(),update);
    }

    public static CustomPacketPayload snapshot(LevelChunk chunk) {
        var data = find(chunk);
        return data == null || data.empty() ? null : new Update(chunk.getLevel().dimension().location(),
            chunk.getPos(),true,Map.copyOf(data.entries));
    }

    public static void savePlot(LevelChunk chunk, CompoundTag tag) {
        var data = find(chunk);
        if (data == null || data.empty()) return;
        var local = new BlockDisguises();
        data.entries.forEach((p,e) -> local.capture(new BlockPos(p.getX() & 15,p.getY(),p.getZ() & 15),e));
        tag.put(MOVING_TAG,local.serializeNBT(chunk.getLevel().registryAccess()));
    }

    public static void loadPlot(LevelChunk chunk, CompoundTag tag) {
        if (!tag.contains(MOVING_TAG,Tag.TAG_LIST)) return;
        var local = new BlockDisguises();
        local.deserializeNBT(chunk.getLevel().registryAccess(),tag.getList(MOVING_TAG,Tag.TAG_COMPOUND));
        local.entries.forEach((p,e) -> {
            var pos = chunk.getPos().getBlockAt(p.getX() & 15,p.getY(),p.getZ() & 15);
            if (chunk.getBlockState(pos).is(e.original)) chunk.getData(TYPE).capture(pos,e);
        });
    }

    record Update(ResourceLocation dimension, ChunkPos chunk, boolean full, Map<BlockPos,Entry> changes)
            implements CustomPacketPayload {
        static final Type<Update> TYPE = new Type<>(QiyingNpc.id("disguises"));
        static final StreamCodec<RegistryFriendlyByteBuf,Update> CODEC = StreamCodec.of((buf,msg) -> {
            buf.writeResourceLocation(msg.dimension);
            buf.writeChunkPos(msg.chunk);
            buf.writeBoolean(msg.full);
            buf.writeVarInt(msg.changes.size());
            msg.changes.forEach((pos,entry) -> {
                buf.writeShort(pos.getY());
                buf.writeByte((pos.getX() & 15) << 4 | (pos.getZ() & 15));
                buf.writeVarInt(entry == null ? 0 : Block.getId(entry.original.defaultBlockState())+1);
                if (entry != null) {
                    int model = entry.skin == null ? 0 : ((Block.getId(entry.skin.state)+1) << 3) | (entry.skin.texture ? 1 : 0);
                    buf.writeVarInt(model | (entry.muted ? 2 : 0) | (entry.collision ? 4 : 0));
                }
            });
        },buf -> {
            var dimension = buf.readResourceLocation();
            var chunk = buf.readChunkPos();
            boolean full = buf.readBoolean();
            int count = buf.readVarInt();
            if (count < 0 || count > 4096*256) throw new IllegalArgumentException("Invalid disguise count");
            var changes = new HashMap<BlockPos,Entry>();
            for (int i=0; i<count; i++) {
                int y = buf.readShort(), xz = buf.readUnsignedByte(), original = buf.readVarInt();
                var pos = chunk.getBlockAt(xz >> 4,y,xz & 15);
                int value = original == 0 ? 0 : buf.readVarInt();
                var skin = (value >>> 3) == 0 ? null : new Skin(Block.stateById((value >>> 3)-1),(value & 1) != 0);
                changes.put(pos,original == 0 ? null : new Entry(Block.stateById(original-1).getBlock(),
                    skin,(value & 2) != 0,(value & 4) != 0));
            }
            return new Update(dimension,chunk,full,changes);
        });
        @Override public Type<Update> type() { return TYPE; }
    }
}
