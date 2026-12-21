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
    // Vanilla serializes the patch, including removed components. Reject lossy conversions.
    static String describe(HolderLookup.Provider registries,ItemStack stack) {
        if(stack.isEmpty()) return "";
        try {
            var text=new ItemInput(stack.getItemHolder(),stack.getComponentsPatch()).serialize(registries);
            return ItemStack.isSameItemSameComponents(stack,parse(registries,text))?text:"";
        } catch(RuntimeException | StackOverflowError invalid) {return "";}
    }
    static ItemStack stack(HolderLookup.Provider registries,String text,int count) {
        if(!text.contains("[")) return NpcConfig.stack(text,count);
        var item=parse(registries,text);
        return item.isEmpty()?ItemStack.EMPTY:item.copyWithCount(Math.min(count,item.getMaxStackSize()));
    }
    static boolean valid(HolderLookup.Provider registries,String text) {
        return text.isBlank() || !parse(registries,text).isEmpty();
    }
    static boolean validInventory(HolderLookup.Provider registries,NpcConfig c) {
        for(var text:java.util.List.of(c.head,c.chest,c.legs,c.feet,c.main,c.off))
            if(!valid(registries,text)) return false;
        for(var loot:c.loot) if(!valid(registries,loot.item)) return false;
        for(var trade:c.trades) {
            if(!valid(registries,trade.cost) || !valid(registries,trade.result)) return false;
            // Vanilla trades can require component values but cannot require absent components.
            if(!parse(registries,trade.cost).getComponentsPatch().split().removed().isEmpty()) return false;
        }
        return true;
    }
    static void give(ServerPlayer p,NpcConfig.Reward reward) {
        for(int i=0;i<reward.size();i++) giveItem(p,reward.entry(i));
    }
    private static void giveItem(ServerPlayer p,NpcConfig.RewardItem reward) {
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
