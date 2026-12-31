package cn.qszzhiyuan.qiying_npc;

import net.neoforged.neoforge.common.NeoForge;
import tschipp.carryon.events.EntityPickupEvent;

/** Loaded only when Carry On is present. */
final class CarryOnCompat {
    private CarryOnCompat() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(CarryOnCompat::onPickup);
    }

    private static void onPickup(EntityPickupEvent event) {
        if (event.target instanceof CustomNpc npc && npc.ignorePush(event.player)) {
            event.setCanceled(true);
        }
    }
}
