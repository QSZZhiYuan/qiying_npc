package cn.qszzhiyuan.qiying_npc;

import java.util.ArrayList;
import java.util.List;

/** Keep references inside the edited NPC consistent before it reaches the server. */
final class NpcEdits {
    private NpcEdits() {}

    private static void changeGate(NpcConfig.Line line,String old,String id) {
        for(int i=line.questCount()-1;i>=0;i--) if(line.condition(i).gate.equals(old)) {
            if(id==null) line.removeGate(i);
            else line.condition(i).gate=id;
        }
    }

    // Rebase an NPC-only edit on the latest global catalogue, matching by
    // stable identity so a reused task ID never attaches to an unrelated quest.
    static void rebase(NpcConfig config,java.util.Map<String,String> original,QuestCatalog current) {
        var removed=new java.util.HashSet<String>();
        var renamed=new java.util.HashMap<String,String>();
        original.forEach((id,key)->{
            var task=current.byKey(key);
            if(task==null) removed.add(id);
            else if(!task.id.equals(id)) renamed.put(id,task.id);
        });
        detach(config,removed);remap(config,renamed);
    }

    // Apply simultaneous renames once, including swaps between two task IDs.
    static boolean remap(NpcConfig c,java.util.Map<String,String> ids) {
        boolean changed=ids.containsKey(c.openingQuest);
        if(changed) c.openingQuest=ids.get(c.openingQuest);
        if(ids.containsKey(c.route.quest)) {c.route.quest=ids.get(c.route.quest);changed=true;}
        for(var n:c.dialogue) {
            changed|=remapLine(n,ids);
            for(var o:n.options) {
                changed|=remapLine(o,ids);
                if(ids.containsKey(o.quest)) {o.quest=ids.get(o.quest);changed=true;}
            }
        }
        return changed;
    }
    private static boolean remapLine(NpcConfig.Line line,java.util.Map<String,String> ids) {
        boolean changed=false;
        for(int i=0;i<line.questCount();i++) {
            var gate=line.condition(i);
            if(ids.containsKey(gate.gate)) {gate.gate=ids.get(gate.gate);changed=true;}
        }
        return changed;
    }
    static String rename(NpcConfig c, boolean task, String old, String id) {
        if (id.isEmpty() || !NpcConfig.key(id).equals(id)) return "请使用小写字母、数字、点、横线或下划线";
        if (old.equals(id)) return "";
        if (task ? c.quest(id)!=null : c.node(id)!=null) return "此编号已使用";
        if (task) {
            c.quest(old).id=id;
            for(var q:c.quests) {
                if(q.followUp.equals(old)) q.followUp=id;
                for(var g:q.goals) if(g.type.equals("QUEST") && g.target.equals(old)) g.target=id;
            }
            if(c.openingQuest.equals(old)) c.openingQuest=id;
            if(c.route.quest.equals(old)) c.route.quest=id;
            for(var n:c.dialogue) {
                changeGate(n,old,id);
                for(var o:n.options) changeGate(o,old,id);
            }
        }
        else {
            c.node(old).id=id; c.remapOpening(old,id);
            if (old.equals(c.opening)) c.opening=id;
        }
        for (var n:c.dialogue) for (var o:n.options) {
            if (task && old.equals(o.quest)) o.quest=id;
            if (!task && old.equals(o.next)) o.next=id;
        }
        return "";
    }

    static void deleteNode(NpcConfig c, NpcConfig.Node target) {
        c.dialogue.remove(target); c.remapOpening(target.id,"");
        if (target.id.equals(c.opening)) c.opening=c.dialogue.isEmpty()?"":c.dialogue.getFirst().id;
        for (var n:c.dialogue) for (var o:n.options) if (target.id.equals(o.next)) o.next="";
    }

    static void deleteQuest(NpcConfig c, NpcConfig.Quest target) {
        c.quests.remove(target);
        for(var q:c.quests) {
            if(q.followUp.equals(target.id)) q.followUp="";
            q.goals.removeIf(g->g.type.equals("QUEST") && g.target.equals(target.id));
        }
        detach(c,java.util.Set.of(target.id));
    }
    static boolean detach(NpcConfig c,java.util.Set<String> removed) {
        boolean changed=false;
        if(removed.contains(c.openingQuest)) { c.clearOpeningQuest();changed=true; }
        if(removed.contains(c.route.quest)) {
            c.route.quest="";
            if(c.route.personal()) c.route.mode="OFF";
            changed=true;
        }
        for(var node:c.dialogue) {
            changed|=detachLine(node,removed);
            for(var o:node.options) {
                changed|=detachLine(o,removed);
                if(removed.contains(o.quest)) {
                    o.action="NONE";o.quest="";changed=true;
                }
            }
        }
        return changed;
    }
    private static boolean detachLine(NpcConfig.Line line,java.util.Set<String> removed) {
        int count=line.questCount();
        for(int i=count-1;i>=0;i--) if(removed.contains(line.condition(i).gate)) line.removeGate(i);
        return count!=line.questCount();
    }

    static String link(NpcConfig.Node node, NpcConfig.Quest q) {
        var additions=new ArrayList<NpcConfig.Option>();
        for (String action:List.of("ACCEPT","COMPLETE")) {
            if(action.equals("COMPLETE") && !q.recipient.isEmpty()) continue;
            if (node.options.stream().anyMatch(o->o.action.equals(action) && o.quest.equals(q.id))) continue;
            var o=new NpcConfig.Option();
            o.action=action;
            o.quest=q.id;
            o.gate=q.id;
            o.when=action.equals("ACCEPT")?"NEW":"READY";
            o.next=node.id;
            o.label=(action.equals("ACCEPT")?"接取 · ":"提交 · ")+q.title;
            additions.add(o);
        }
        if (node.options.size()+additions.size()>8) return "该段空位不足，请腾出 "+additions.size()+" 个位置";
        if (additions.isEmpty()) return "该段已绑定接取和提交";
        node.options.addAll(additions);
        return "";
    }

    // Build the whole branch only when both the directory and the source have space.
    static String hunt(NpcConfig config,NpcConfig.Node source,NpcConfig.Quest task) {
        if(config.dialogue.size()>=24 || source.options.size()>5) return "需要一个空段落名额和三个选项空位";
        if(source.options.stream().anyMatch(o->o.quest.equals(task.id) || java.util.stream.IntStream.range(0,o.questCount()).anyMatch(i->o.condition(i).gate.equals(task.id))))
            return "该段已有此任务的选项，请选择其他段落";
        if(!source.when.equals("ANY")) return "请选择不限制任务状态的段落";
        var report=new NpcConfig.Node();
        int i=1;
        do {report.id="report"+i++;} while(config.node(report.id)!=null);
        report.text="你杀掉那些怪物了吗？";
        report.gate=task.id; report.when="ACTIVE";
        if(task.goals.isEmpty()) {
            task.goals.add(new NpcConfig.Goal("KILL","minecraft:zombie",1));
            task.goals.add(new NpcConfig.Goal("KILL","minecraft:skeleton",2));
            task.goals.add(new NpcConfig.Goal("STRUCTURE","#minecraft:village",1));
        }
        task.npcOnly=true;
        config.dialogue.add(report);
        branch(source,task,"接取 · "+task.title,"NEW","ACCEPT",source.id);
        branch(source,task,"你杀掉那些怪物了吗？","ACTIVE","NONE",report.id);
        branch(source,task,"交易","DONE","NONE","").trade=true;
        branch(report,task,"还没有","INCOMPLETE","NONE","");
        branch(report,task,"杀掉了","READY","COMPLETE",source.id);
        return "";
    }
    private static NpcConfig.Option branch(NpcConfig.Node node,NpcConfig.Quest task,String text,String when,String action,String next) {
        var o=new NpcConfig.Option();
        o.label=text; o.when=when; o.gate=task.id; o.action=action; o.next=next;
        if(!action.equals("NONE")) o.quest=task.id;
        node.options.add(o); return o;
    }
}
