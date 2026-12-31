package cn.qszzhiyuan.qiying_npc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(QiyingNpc.MOD_ID)
public final class QiyingNpc {
    public static final String MOD_ID = "qiying_npc";
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final net.neoforged.neoforge.registries.DeferredBlock<SoundproofBlock> SOUNDPROOF =
        BLOCKS.registerBlock("soundproof_block",SoundproofBlock::new,
            net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().noCollission().noOcclusion()
                .strength(1.0f,3600000.0f).noLootTable().noTerrainParticles().dynamicShape());
    public static final DeferredItem<net.minecraft.world.item.BlockItem> SOUNDPROOF_ITEM =
        ITEMS.register("soundproof_block",SoundproofBlock.Placer::new);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<CustomNpc>> NPC = ENTITIES.register("npc", () ->
        EntityType.Builder.<CustomNpc>of(CustomNpc::new, MobCategory.MISC).sized(.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10).build(MOD_ID + ":npc"));
    public static final DeferredHolder<EntityType<?>,EntityType<NpcSeat>> SEAT=ENTITIES.register("seat",()->
        EntityType.Builder.<NpcSeat>of(NpcSeat::new,MobCategory.MISC).sized(.1f,.1f).clientTrackingRange(10).build(MOD_ID+":seat"));
    public static final DeferredItem<Item> RIDER=ITEMS.register("npc_rider",RidingTool::new);
    public static final DeferredItem<Item> EDITOR = ITEMS.register("npc_editor", () -> new EditorItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> COPY=ITEMS.register("npc_copy",CopyTool::new);
    public static final DeferredItem<Item> GUIDE=ITEMS.register("npc_guide",GuideTool::new);
    public static final DeferredItem<Item> PONDER=ITEMS.register("npc_ponder",PonderTool::new);
    public static final DeferredItem<Item> DISGUISE=ITEMS.register("npc_disguise",DisguiseTool::new);
    public static final DeferredItem<Item> ROUTER = ITEMS.register("npc_pathfinder", RouteTool::new);
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }
    public QiyingNpc(IEventBus modBus) {
        LegacyIds.registerAliases();
        BLOCKS.register(modBus); ITEMS.register(modBus); ENTITIES.register(modBus); BlockDisguises.TYPES.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) e.accept(SOUNDPROOF_ITEM);
        });
        modBus.addListener((EntityAttributeCreationEvent e) -> e.put(NPC.get(), CustomNpc.attributes().build()));
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> { if (e.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {e.accept(EDITOR);e.accept(ROUTER);e.accept(GUIDE);e.accept(PONDER);e.accept(COPY);e.accept(RIDER);e.accept(DISGUISE);} });
        modBus.addListener(NpcNetwork::register);
        if (ModList.get().isLoaded("carryon")) {
            CarryOnCompat.register();
        }
        NeoForge.EVENT_BUS.addListener(BlockDisguises::watch);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,RidingTool::interact);
        NeoForge.EVENT_BUS.addListener(QuestCommands::register);
        NeoForge.EVENT_BUS.addListener(NpcWorld::tick);
        NeoForge.EVENT_BUS.addListener(RouteActors::projectile);
        NeoForge.EVENT_BUS.addListener(RouteActors::leave);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e)->{
            if(e.getEntity() instanceof ServerPlayer p) NpcWorld.of(p.server).tasks.purge(NpcNetwork.playerData(p));
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,NpcWorld::join);
        NeoForge.EVENT_BUS.addListener(NpcWorld::leave);
        NeoForge.EVENT_BUS.addListener(PlayerTrades::tick);
        NeoForge.EVENT_BUS.addListener(QuestEvents::tick);
        NeoForge.EVENT_BUS.addListener(PonderPlayback::login);
        NeoForge.EVENT_BUS.addListener(PonderPlayback::tick);
        NeoForge.EVENT_BUS.addListener(QuestEvents::craft);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,QuestBlocks::place);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,QuestBlocks::destroy);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,QuestEvents::kill);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,CustomNpc::creatureDamage);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
            (net.neoforged.neoforge.event.entity.player.AttackEntityEvent event)->{
                if(event.getTarget() instanceof CustomNpc npc && !npc.level().isClientSide
                    && npc.protectedFrom(event.getEntity())) event.setCanceled(true);
            });
    }

    static boolean canManage(ServerPlayer player) {
        return player.hasPermissions(2) && player.server.getPlayerList().isOp(player.getGameProfile());
    }

    static boolean requireOperator(ServerPlayer player) {
        if (canManage(player)) return true;
        player.displayClientMessage(Component.translatable("qiying.no_permission"), true);
        return false;
    }

    static final class EditorItem extends Item {
        EditorItem(Properties properties) { super(properties); }
        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
            var result=player instanceof ServerPlayer p?NpcDirectory.open(p):InteractionResult.SUCCESS;
            return new InteractionResultHolder<>(result,player.getItemInHand(hand));
        }
        @Override public InteractionResult useOn(UseOnContext context) {
            if (context.getPlayer() == null) return InteractionResult.PASS;
            if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
            if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
            if (!requireOperator(player)) return InteractionResult.FAIL;
            BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
            var npc = NPC.get().create(context.getLevel());
            if (npc == null) return InteractionResult.FAIL;
            npc.config.name=NpcLang.initialName(player.clientInformation().language());
            npc.atDestination(false);
            var feet=Ground.home(context.getLevel(),pos);
            npc.moveTo(feet.x,feet.y,feet.z, player.getYRot()+180, 0);
            if (!context.getLevel().noCollision(npc) || !context.getLevel().addFreshEntity(npc)) return InteractionResult.FAIL;
            npc.anchor = pos.immutable();
            return NpcNetwork.openEditor(player, npc);
        }
    }
}
