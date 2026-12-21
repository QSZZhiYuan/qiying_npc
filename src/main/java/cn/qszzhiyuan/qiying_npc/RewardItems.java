package cn.qszzhiyuan.qiying_npc;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Parse the vanilla item argument, including component patches, without running a command. */
final class RewardItems {
    static final int LIMIT=4096;
    static final String HEALING="minecraft:potion[minecraft:potion_contents={potion:\"minecraft:healing\"}]";
    static ItemStack parse(HolderLookup.Provider registries,String text) {
        if(text==null || text.isBlank() || text.length()>LIMIT) return ItemStack.EMPTY;
        try {
            var reader=new StringReader(LegacyIds.migrate(text.strip()));
            var parsed=new ItemParser(registries).parse(reader);
            if(reader.canRead()) return ItemStack.EMPTY;
            return new ItemInput(parsed.item(),parsed.components()).createItemStack(1,true);
        } catch(CommandSyntaxException | RuntimeException | StackOverflowError invalid) {return ItemStack.EMPTY;}
    }
    static void give(ServerPlayer p,NpcConfig.Reward reward) {
        var stack=parse(p.registryAccess(),reward.item);
        if(stack.isEmpty()) return;
        for(int remaining=reward.count;remaining>0;) {
            int count=Math.min(remaining,stack.getMaxStackSize());
            var part=stack.copyWithCount(count);
            p.getInventory().add(part);
            if(!part.isEmpty()) p.drop(part,false);
            remaining-=count;
        }
    }
}
