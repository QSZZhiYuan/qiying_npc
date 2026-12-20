package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;

final class PlayerTrades {
    private record Pending(UUID npc, String node, int revision) {}
    private static final Map<ServerPlayer,Pending> pending = new WeakHashMap<>();
    static void defer(ServerPlayer p, CustomNpc npc, String node) { pending.put(p,new Pending(npc.getUUID(),node,npc.revision)); }
    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.containerMenu instanceof MerchantMenu) return;
        var task = pending.remove(p);
        if (task != null && p.isAlive() && p.serverLevel().getEntity(task.npc) instanceof CustomNpc npc && npc.revision == task.revision && p.distanceToSqr(npc) <= 64) {
            if (npc.getTradingPlayer() == p) npc.setTradingPlayer(null);
            NpcNetwork.continueAfterTrade(p,npc,task.node);
        }
    }
}
