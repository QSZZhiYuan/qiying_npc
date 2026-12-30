package cn.qszzhiyuan.qiying_npc;

import java.util.Collection;
import java.util.List;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.*;

final class QuestCommands {
    static void register(RegisterCommandsEvent event) {
        var root=literal("qiying_npc").requires(s->s.hasPermission(2) &&
            (!(s.getEntity() instanceof ServerPlayer p) || QiyingNpc.canManage(p)));
        var quests=literal("quest");
        quests.then(literal("reset").then(argument("players",EntityArgument.players())
            .then(argument("id",StringArgumentType.word())
                .suggests((ctx,builder)->SharedSuggestionProvider.suggest(
                    NpcWorld.of(ctx.getSource().getServer()).tasks.list().stream().map(q->q.id),builder))
                .executes(ctx->{
                    String id=StringArgumentType.getString(ctx,"id");
                    var q=NpcWorld.of(ctx.getSource().getServer()).tasks.get(id);
                    if(q==null) throw new SimpleCommandExceptionType(Component.translatable("qiying.reset.missing_quest",id)).create();
                    return reset(ctx.getSource(),EntityArgument.getPlayers(ctx,"players"),q);
                }))));
        quests.then(literal("resetall").then(argument("players",EntityArgument.players())
            .executes(ctx->reset(ctx.getSource(),EntityArgument.getPlayers(ctx,"players"),null))));
        event.getDispatcher().register(root.then(quests));
    }
    private static int reset(net.minecraft.commands.CommandSourceStack source,Collection<ServerPlayer> players,NpcConfig.Quest task) {
        Component label=task==null?Component.translatable("qiying.chapter.all_quests"):Component.translatable("qiying.reset.quest",task.title);
        for(var p:players) {
            clear(NpcNetwork.playerData(p),task);
            QuestBlocks.resetInput(p);
            NpcNetwork.resetView(p);
            QuestBlocks.sync(p);
            QuestTracker.sync(p);
            p.sendSystemMessage(Component.translatable("qiying.reset.player",label));
        }
        source.sendSuccess(()->Component.translatable("qiying.reset.success",players.size(),label),true);
        return players.size();
    }
    static void clear(CompoundTag data,NpcConfig.Quest task) {
        for(var bucket:QuestLogic.PLAYER_BUCKETS) {
            if(task==null) data.remove(bucket);
            else data.getCompound(bucket).remove(task.progressKey);
        }
        if(task==null || task.progressKey.equals(data.getString(QuestTracker.KEY))) data.remove(QuestTracker.KEY);
        if(task==null) data.remove("QiyingFollowups");
        else {
            var pending=data.getCompound("QiyingFollowups");
            for(var key:List.copyOf(pending.getAllKeys()))
                if(task.progressKey.equals(key) || task.progressKey.equals(pending.getString(key))) pending.remove(key);
        }
    }
}
