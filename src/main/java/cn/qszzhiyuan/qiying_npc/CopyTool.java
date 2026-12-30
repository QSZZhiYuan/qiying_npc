package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.network.PacketDistributor;

final class CopyTool extends Item {
    record Template(String title,NpcRoute.Waypoint origin,NpcConfig config) {}
    record Card(UUID id,String title,String name) {}
    record Panel(UUID session,Template source,List<Card> cards,boolean atFeet) {}
    private record Session(UUID id,String dimension,BlockPos spot,Template source,StringBuilder upload,long until) {}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    static final int MAX_UPLOAD=NpcConfig.MAX_JSON+1024;
    static final class Library {
        private final Map<UUID,Template> values=new LinkedHashMap<>();
        void save(CompoundTag root) {
            var list=new ListTag();
            values.forEach((id,t)->{
                var row=new CompoundTag();row.putUUID("Id",id);row.putString("Title",t.title);
                row.putLong("Origin",t.origin.pos().asLong());row.putString("Config",NpcConfig.JSON.toJson(t.config));list.add(row);
            });
            root.put("NpcTemplates",list);
        }
        void load(CompoundTag root) {
            for(var tag:root.getList("NpcTemplates",Tag.TAG_COMPOUND)) {
                var row=(CompoundTag)tag;var config=NpcConfig.parse(row.getString("Config"));
                if(config!=null && row.hasUUID("Id")) values.put(row.getUUID("Id"),new Template(row.getString("Title"),
                    new NpcRoute.Waypoint(BlockPos.of(row.getLong("Origin"))),config));
            }
        }
        void remap(Set<String> removed,Map<String,String> renamed) {
            for(var t:values.values()) {NpcEdits.detach(t.config,removed);NpcEdits.remap(t.config,renamed);}
        }
    }
    CopyTool() {super(new Properties().stacksTo(1));}
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        var result=player instanceof ServerPlayer p?open(p,null,null):InteractionResult.SUCCESS;
        return new InteractionResultHolder<>(result,player.getItemInHand(hand));
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        if(ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        return ctx.getPlayer() instanceof ServerPlayer p?open(p,null,ctx.getClickedPos().relative(ctx.getClickedFace())):InteractionResult.PASS;
    }
    static InteractionResult open(ServerPlayer p,CustomNpc npc,BlockPos pos) {
        if(!QiyingNpc.requireOperator(p)) return InteractionResult.FAIL;
        var world=NpcWorld.of(p.server);
        var source=npc==null?null:new Template(NpcText.plain(npc.config.name),new NpcRoute.Waypoint(npc.anchor==null?npc.blockPosition():npc.anchor),world.editorCopy(npc));
        var session=new Session(UUID.randomUUID(),p.level().dimension().location().toString(),pos,source,new StringBuilder(),p.level().getGameTime()+12000);
        sessions.put(p,session);
        var cards=new ArrayList<Card>();
        if(npc==null) world.copies.values.forEach((id,t)->cards.add(new Card(id,t.title,NpcText.plain(t.config.name))));
        var panel=new Panel(session.id,source,cards,pos==null);
        PacketDistributor.sendToPlayer(p,new NpcNetwork.ToClient("copyPanel",0,NpcConfig.JSON.toJson(panel)));
        return InteractionResult.CONSUME;
    }
    private static void tip(ServerPlayer p,String key,Object... args) {p.displayClientMessage(Component.translatable(key,args),true);}
    static void receive(ServerPlayer p,NpcNetwork.ToServer msg) {
        var session=sessions.get(p);
        if(!p.isHolding(QiyingNpc.COPY.get()) || !QiyingNpc.requireOperator(p)) return;
        if(session==null || !session.id.equals(msg.uuid()) || p.level().getGameTime()>session.until
            || !session.dimension.equals(p.level().dimension().location().toString())) {tip(p,"qiying.copy.use_the_copy_tool_again");return;}
        var world=NpcWorld.of(p.server);
        if(msg.kind().equals("copyPart")) {
            if(session.source!=null || session.upload.length()+msg.data().length()>MAX_UPLOAD) {sessions.remove(p);return;}
            session.upload.append(msg.data());return;
        }
        sessions.remove(p);
        if(session.source!=null) {
            if(!msg.kind().equals("copySave")) return;
            String title=NpcConfig.text(msg.data(),48).strip();
            if(title.isBlank() || world.copies.values.size()>=256) {tip(p,"qiying.copy.name_is_empty_or_server_storage");return;}
            world.copies.values.put(UUID.randomUUID(),new Template(title,session.source.origin,session.source.config));
            world.setDirty();tip(p,"qiying.copy.saved",title);return;
        }
        try {
            if(msg.kind().equals("copyDelete")) {
                world.copies.values.remove(UUID.fromString(msg.data()));world.setDirty();open(p,null,session.spot);return;
            }
            boolean cage=msg.kind().equals("copyCage");
            if(!cage && !msg.kind().equals("copyPlace") || cage && session.spot!=null) return;
            var t=msg.data().isEmpty()?NpcConfig.JSON.fromJson(session.upload.toString(),Template.class):world.copies.values.get(UUID.fromString(msg.data()));
            if(t==null || t.config==null || t.origin==null) {tip(p,"qiying.copy.missing_or_invalid_template");return;}
            var config=NpcConfig.parse(NpcConfig.JSON.toJson(t.config));
            if(config==null) {tip(p,"qiying.copy.template_too_large_or_invalid");return;}
            var dest=session.spot==null?p.blockPosition():session.spot;
            if(!dest.closerToCenterThan(p.position(),12) || !p.level().hasChunkAt(dest) || !p.level().isInWorldBounds(dest)
                || !p.level().getWorldBorder().isWithinBounds(dest)) {tip(p,"qiying.copy.position_unavailable_select_another");return;}
            config.natural=false;
            if(cage) {
                config.unique=false;config.respawn=false;config.route=new NpcRoute();
            } else config.route.shift(t.origin.pos(),dest,session.dimension);
            config.quests=world.tasks.list();
            var references=new HashSet<String>();
            if(!config.openingQuest.isEmpty()) references.add(config.openingQuest);
            if(!config.route.quest.isEmpty()) references.add(config.route.quest);
            for(var n:config.dialogue) {
                collect(references,n);
                for(var o:n.options) {collect(references,o);references.addAll(o.taskIds());}
            }
            references.removeIf(id->world.tasks.get(id)!=null);
            if(!references.isEmpty()) {tip(p,"qiying.copy.missing_quest",references.iterator().next());return;}
            var error=NpcNetwork.validate(p,NpcNetwork.EMPTY,config,world.tasks.chapters());
            if(error==null) error=config.route.validate(config,p.serverLevel());
            config.quests=new ArrayList<>();
            if(error!=null) {p.displayClientMessage(Component.translatable(error),true);return;}
            if(!NpcNetwork.fits(config)) {tip(p,"qiying.copy.template_too_large");return;}
            if(cage) {
                var profile=UUID.randomUUID();
                if(NpcActions.hasConsole(config)) world.registerSpawner(profile,config);
                var stack=spawner(profile,config);
                if(!p.getInventory().add(stack)) p.drop(stack,false);
                tip(p,"qiying.copy.received_npc_spawner");return;
            }
            var npc=QiyingNpc.NPC.get().create(p.level());if(npc==null) return;
            var feet=Ground.home(p.level(),dest);
            npc.moveTo(feet.x,feet.y,feet.z,p.getYRot()+180,0);npc.anchor=dest;
            npc.configure(config,true,true);
            if(!p.level().noCollision(npc) || !p.level().addFreshEntity(npc)) {tip(p,"qiying.copy.placement_blocked");return;}
            world.update(npc,config);tip(p,"qiying.copy.copied",NpcText.plain(config.name));
        } catch(RuntimeException | StackOverflowError invalid) {tip(p,"qiying.copy.cannot_read_template_check_its_settings");}
    }
    private static void collect(Set<String> refs,NpcConfig.Line line) {
        for(int i=0;i<line.questCount();i++) refs.add(line.condition(i).gate);
    }
    static ItemStack spawner(UUID profile,NpcConfig config) {
        var entity=new CompoundTag();entity.putString("id",QiyingNpc.NPC.getId().toString());
        entity.putUUID("QiyingProfile",profile);entity.putBoolean("QiyingNatural",true);
        entity.putBoolean("QiyingSpawner",true);entity.putString("QiyingConfig",NpcConfig.JSON.toJson(NpcActions.fromEntity(config)));
        var spawn=new CompoundTag();spawn.put("entity",entity);
        var tag=new CompoundTag();tag.put("SpawnData",spawn);tag.putShort("Delay",(short)20);
        var stack=new ItemStack(Items.SPAWNER);
        BlockItem.setBlockEntityData(stack,BlockEntityType.MOB_SPAWNER,tag);
        stack.set(DataComponents.CUSTOM_NAME,Component.translatable("qiying.copy.spawner",NpcText.plain(config.name)));
        return stack;
    }
}
