package cn.qszzhiyuan.qiying_npc;

import net.minecraft.server.level.ServerPlayer;

/** One server-side command list per option or successful quest turn-in. */
final class NpcActions {
    private NpcActions() {}
    static final int MAX_LENGTH=1024, MAX_LINES=12;
    static boolean valid(String text) {
        return text.length()<=MAX_LENGTH && text.lines().count()<=MAX_LINES;
    }
    static boolean mayConfigureConsole(ServerPlayer p) {
        return QiyingNpc.canManage(p) && p.hasPermissions(4);
    }
    static boolean hasConsole(NpcConfig c) {
        return c!=null && c.dialogue.stream().flatMap(n->n.options.stream()).anyMatch(o->Boolean.TRUE.equals(o.console));
    }
    // An entity tag alone is not authorization to install console commands into a world.
    static NpcConfig fromEntity(NpcConfig config) {
        if(!hasConsole(config) && config.quests.stream().noneMatch(q->Boolean.TRUE.equals(q.console))) return config;
        var copy=NpcConfig.parse(NpcConfig.JSON.toJson(config));
        if(copy==null) return NpcConfig.fresh();
        for(var n:copy.dialogue) for(var o:n.options)
            if(Boolean.TRUE.equals(o.console)) {o.console=null;o.commands="";}
        for(var q:copy.quests) if(Boolean.TRUE.equals(q.console)) {q.console=null;q.commands="";}
        return copy;
    }
    static String expand(String line,String player,String uuid) {
        return line.replace("{player}",player.matches("[a-zA-Z0-9_]{1,16}")?player:uuid).replace("{uuid}",uuid);
    }
    static void run(ServerPlayer player,String text,Boolean console) {
        if(text.isBlank() || !valid(text)) return;
        for(String line:text.lines().toList()) {
            if(line.isBlank()) continue;
            if(player.hasDisconnected()) break;
            var source=Boolean.TRUE.equals(console)?player.server.createCommandSourceStack()
                :player.createCommandSourceStack().withPermission(2);
            String command=expand(line.strip(),player.getGameProfile().getName(),player.getStringUUID());
            player.server.getCommands().performPrefixedCommand(source,command);
        }
    }
}
