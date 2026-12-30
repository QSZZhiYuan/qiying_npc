package cn.qszzhiyuan.qiying_npc;

import cn.qszzhiyuan.qiying_npc.PonderTriggers.Rule;
import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** Only administrators edit bindings. Ordinary players receive them via PonderPlayback. */
final class PonderTool extends Item {
    record Panel(List<Rule> rules, Rule selected, boolean existing) {}
    record Settings(String item, int radius, String scene) {}
    private record Draft(Rule original, Rule current) {}
    private static final Map<ServerPlayer, Draft> drafts = new WeakHashMap<>();

    PonderTool() { super(new Properties().stacksTo(1)); }

    static boolean available() { return BlockRef.create() && ModList.get().isLoaded("ponder"); }
    static boolean selectableEntity(EntityType<?> type) {
        // getBaseClass() is Entity.class even for mobs. NeoForge includes modded
        // living types in the default attribute registry.
        return type != EntityType.PLAYER && DefaultAttributes.hasSupplier(type);
    }
    private static boolean allowed(ServerPlayer player) {
        if (!QiyingNpc.requireOperator(player)) return false;
        if (available()) return true;
        tip(player, "qiying.ponder.missing");
        return false;
    }
    private static void tip(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("qiying.ponder.help"));
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server && allowed(server)) directory(server);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.FAIL;
        var pos = context.getClickedPos().immutable();
        if (player.canInteractWithBlock(pos, 1) && player.level().hasChunkAt(pos) && !player.level().isEmptyBlock(pos))
            open(player, new BlockRef.Hit(BlockRef.fixed(pos), player.level().getBlockState(pos), pos.getCenter()));
        return InteractionResult.CONSUME;
    }

    static void open(ServerPlayer player, BlockRef.Hit hit) {
        if (!allowed(player) || hit.state().isAir()) return;
        String dim = player.level().dimension().location().toString();
        var existing = at(NpcWorld.of(player.server).ponders, dim, hit.ref());
        Rule rule = existing == null
            ? new Rule(UUID.randomUUID(), dim, hit.ref(), hit.type(), 8, "")
            : new Rule(existing.id(), dim, hit.ref(), hit.type(), existing.radius(), existing.scene());
        edit(player, existing, rule);
    }

    private static Rule at(PonderTriggers book, String dim, BlockRef ref) {
        for (var rule : book.rules.values())
            if (rule.dimension().equals(dim) && ref.equals(rule.anchor())) return rule;
        return null;
    }
    private static void directory(ServerPlayer player) {
        drafts.remove(player);
        send(player, new Panel(List.copyOf(NpcWorld.of(player.server).ponders.rules.values()), null, false));
    }
    private static void edit(ServerPlayer player, Rule original, Rule current) {
        drafts.put(player, new Draft(original, current));
        send(player, new Panel(List.of(), current, original != null));
    }
    private static void send(ServerPlayer player, Panel panel) {
        NpcNetwork.chunks(NpcConfig.JSON.toJson(panel), 48000, part ->
            PacketDistributor.sendToPlayer(player, new NpcNetwork.ToClient("ponderPart", 0, part)));
        PacketDistributor.sendToPlayer(player, new NpcNetwork.ToClient("ponderPanel", 0, ""));
    }

    static void receive(ServerPlayer player, NpcNetwork.ToServer msg) {
        if (!player.isHolding(QiyingNpc.PONDER.get()) || !allowed(player)) return;
        var world = NpcWorld.of(player.server);
        var book = world.ponders;
        switch (msg.data()) {
            case "list" -> { directory(player); return; }
            case "item" -> {
                edit(player, null, new Rule(UUID.randomUUID(), "", null, "", 0, ""));
                return;
            }
            case "entity" -> {
                edit(player, null, new Rule(UUID.randomUUID(), PonderTriggers.ENTITY_DIMENSION, null, "", 8, ""));
                return;
            }
            case "select" -> {
                var rule = book.rules.get(msg.uuid());
                if (rule != null) edit(player, rule, rule);
                else directory(player);
                return;
            }
        }
        var draft = drafts.get(player);
        if (draft == null || !draft.current().id().equals(msg.uuid())) return;
        var current = draft.current();
        if (!Objects.equals(draft.original(), book.rules.get(current.id()))
            || (current.anchor() != null && !Objects.equals(draft.original(), at(book, current.dimension(), current.anchor())))) {
            tip(player, "qiying.ponder.stale");
            directory(player);
            return;
        }
        boolean delete = msg.data().equals("delete");
        if (delete) {
            if (draft.original() == null) return;
            book.remove(current.id());
        } else {
            if (msg.data().length() > 1400) return;
            Settings value;
            try { value = NpcConfig.JSON.fromJson(msg.data(), Settings.class); }
            catch (RuntimeException invalid) { return; }
            if (value == null || !PonderTriggers.validScene(value.scene())) return;
            String target = current.item() || current.entity() ? value.item() : current.target();
            if (!PonderTriggers.validId(target)) return;
            if (current.item()) {
                var key = ResourceLocation.parse(target);
                if (!BuiltInRegistries.ITEM.containsKey(key) || BuiltInRegistries.ITEM.get(key) == Items.AIR) return;
            } else {
                if (value.radius() < 1 || value.radius() > PonderTriggers.MAX_RADIUS) return;
                if (current.entity() && BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(target))
                    .filter(PonderTool::selectableEntity).isEmpty()) return;
            }
            current = new Rule(current.id(), current.dimension(), current.anchor(), target, value.radius(), value.scene());
            book.rules.put(current.id(), current);
        }
        for (var online : player.server.getPlayerList().getPlayers())
            PonderPlayback.changed(world, online, current, delete);
        world.setDirty();
        tip(player, delete ? "qiying.ponder.deleted" : "qiying.saved");
        directory(player);
    }

    static void moveDrafts(MinecraftServer server, String dimension, UnaryOperator<BlockRef> transform) {
        drafts.replaceAll((player, draft) -> {
            if (player.server != server) return draft;
            var original = draft.original() == null ? null : draft.original().move(dimension, transform);
            return new Draft(original, draft.current().move(dimension, transform));
        });
    }
}
