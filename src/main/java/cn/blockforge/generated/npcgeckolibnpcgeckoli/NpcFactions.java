package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;

/** 只用于 NPC 的目标判定，不改写原版生物的 AI。 */
final class NpcFactions {
    private NpcFactions() {}

    static String of(Mob mob) {
        var type = mob.getType();
        // 铁傀儡也实现了 NeutralMob，先识别村庄守卫。
        if (mob instanceof AbstractVillager || type == EntityType.IRON_GOLEM || type == EntityType.SNOW_GOLEM)
            return NpcConfig.FRIENDLY;
        // 末影人、僵尸猪灵等也属于怪物生成类别，不能仅凭类别主动追杀。
        if (mob instanceof NeutralMob || type == EntityType.PIGLIN)
            return NpcConfig.NEUTRAL;
        if (mob instanceof Enemy || type.getCategory() == MobCategory.MONSTER)
            return NpcConfig.HOSTILE;
        return NpcConfig.NEUTRAL;
    }
}
