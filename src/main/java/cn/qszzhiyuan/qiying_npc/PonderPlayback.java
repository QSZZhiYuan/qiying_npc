package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Send one scene at a time. A closed menu, disconnect or failed lookup is not a viewing. */
final class PonderPlayback {
    record Request(UUID token, String scene) {}
    private static final class Delivery {
        UUID rule, token;
        final Set<UUID> unavailable = new HashSet<>();
    }
    private static final Map<ServerPlayer, Delivery> deliveries = new WeakHashMap<>();

    private static Set<String> inventory(ServerPlayer player) {
        var items = new HashSet<String>();
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var stack = inv.getItem(i);
            if (!stack.isEmpty()) items.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }
        return items;
    }

    private static boolean near(ServerPlayer player, PonderTriggers.Rule rule) {
        if (rule.entity()) {
            double radius = rule.radius();
            var box = player.getBoundingBox().inflate(radius);
            var target = ResourceLocation.tryParse(rule.target());
            net.minecraft.world.entity.EntityType<?> type =
                target == null ? null : BuiltInRegistries.ENTITY_TYPE.get(target);
            return type != null && type != net.minecraft.world.entity.EntityType.PLAYER
                && !player.level().getEntitiesOfClass(LivingEntity.class, box,
                    entity -> entity != player && entity.getType() == type
                        && player.hasLineOfSight(entity)).isEmpty();
        }
        var level = player.serverLevel();
        String dim = level.dimension().location().toString();
        if (!dim.equals(rule.dimension())) return false;
        var ref = rule.anchor();
        if (!ref.moving() && player.distanceToSqr(ref.block().getCenter()) > rule.radius()*rule.radius()) return false;
        var hit = ref.resolve(level);
        return hit != null && rule.near(dim, player.position(), hit.type(), hit.location());
    }

    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !PonderTool.available()) return;
        var world = NpcWorld.of(player.server);
        if (world.ponders.rules.isEmpty()) return;
        var state = world.ponders.progress(player.getUUID());
        var held = inventory(player);
        for (var rule : world.ponders.rules.values()) {
            boolean matches = rule.item() ? held.contains(rule.target()) : rule.entity() && near(player, rule);
            if ((rule.item() || rule.entity()) && state.observe(rule.id(), matches, true)) world.setDirty();
        }
    }

    static void changed(NpcWorld world, ServerPlayer player, PonderTriggers.Rule rule, boolean removed) {
        var delivery = deliveries.get(player);
        if (delivery != null) {
            delivery.unavailable.remove(rule.id());
            if (rule.id().equals(delivery.rule)) {
                PacketDistributor.sendToPlayer(player, new NpcNetwork.ToClient("ponderDrop", 0, delivery.token.toString()));
                delivery.rule = delivery.token = null;
            }
        }
        if (removed) return;
        var progress = world.ponders.progress(player.getUUID());
        boolean present = rule.item() ? inventory(player).contains(rule.target()) : near(player, rule);
        progress.observe(rule.id(), present, true);
    }

    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()
            || !PonderTool.available()) return;
        var world = NpcWorld.of(player.server);
        var book = world.ponders;
        if (book.rules.isEmpty()) return;
        var state = book.progress(player.getUUID());
        Set<String> held = null;
        for (var rule : book.rules.values()) {
            if (!state.needsCheck(rule.id()) || !rule.active()) continue;
            if (rule.item() && held == null) held = inventory(player);
            boolean matches = rule.item() ? held.contains(rule.target()) : near(player, rule);
            if (state.observe(rule.id(), matches, false)) world.setDirty();
        }
        if (state.waiting.isEmpty()) return;
        var delivery = deliveries.computeIfAbsent(player, ignored -> new Delivery());
        if (delivery.rule != null) return;
        for (var id : state.waiting) {
            var rule = book.rules.get(id);
            if (rule == null || !rule.active() || delivery.unavailable.contains(id)) continue;
            delivery.rule = id;
            delivery.token = UUID.randomUUID();
            var request = new Request(delivery.token, rule.scene());
            PacketDistributor.sendToPlayer(player, new NpcNetwork.ToClient("ponderPrompt", 0, NpcConfig.JSON.toJson(request)));
            return;
        }
    }

    static void known(ServerPlayer player) {
        var world = NpcWorld.of(player.server);
        var state = world.ponders.progress(player.getUUID());
        var rules = world.ponders.rules.values().stream()
            .filter(rule -> state.shown.contains(rule.id()))
            .toList();
        knownPackets(rules, packet -> PacketDistributor.sendToPlayer(player, packet));
    }

    static void knownPackets(List<PonderTriggers.Rule> rules, java.util.function.Consumer<NpcNetwork.ToClient> send) {
        var panel = new PonderTool.Panel(rules, null, false);
        NpcNetwork.chunks(NpcConfig.JSON.toJson(panel), 48000, part ->
            send.accept(new NpcNetwork.ToClient("ponderKnownPart", 0, part)));
        send.accept(new NpcNetwork.ToClient("ponderKnown", 0, ""));
    }

    static void receipt(ServerPlayer player, NpcNetwork.ToServer message) {
        var delivery = deliveries.get(player);
        if (delivery == null || delivery.rule == null || !message.uuid().equals(delivery.token)) return;
        var world = NpcWorld.of(player.server);
        if (message.number() == 1) {
            if (world.ponders.progress(player.getUUID()).opened(delivery.rule)) world.setDirty();
        } else {
            // A missing add-on must not spam the player or hold up other scenes.
            delivery.unavailable.add(delivery.rule);
        }
        delivery.rule = delivery.token = null;
    }
}
