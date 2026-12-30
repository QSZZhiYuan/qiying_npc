package cn.qszzhiyuan.qiying_npc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.bus.api.SubscribeEvent;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.cache.object.GeoBone;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.WeakHashMap;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = QiyingNpc.MOD_ID, value = Dist.CLIENT)
public final class NpcClient {
    static final ResourceLocation STEVE_GEO = QiyingNpc.id("geo/steve.geo.json"), STEVE_ANIM = QiyingNpc.id("animations/steve.animation.json");
    static final ResourceLocation STEVE_TEX = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    static final ResourceLocation PLAYER_WIDE=QiyingNpc.id("geo/player_wide.geo.json"), PLAYER_SLIM=QiyingNpc.id("geo/player_slim.geo.json");
    @SubscribeEvent public static void packs(net.neoforged.neoforge.event.AddPackFindersEvent e) { LocalPack.register(e); }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(QiyingNpc.NPC.get(), Renderer::new);
        e.registerEntityRenderer(QiyingNpc.SEAT.get(),net.minecraft.client.renderer.entity.NoopRenderer::new);
        NpcNetwork.client = NpcClient::open;
        NpcNetwork.disguises = DisguiseClient::receive;
    }
    // Minecraft persists the original mapping name in options.txt. Only localize its display name.
    private static net.minecraft.client.KeyMapping binding(String savedName,String translation,int key) {
        return new net.minecraft.client.KeyMapping(savedName,key,"key.categories.gameplay") {
            @Override public net.minecraft.network.chat.Component getDisplayName() {
                return net.minecraft.network.chat.Component.translatable(translation);
            }
        };
    }
    static final net.minecraft.client.KeyMapping JOURNAL=binding("祈樱 · 任务日志","key.qiying_npc.journal",GLFW.GLFW_KEY_J);
    static final net.minecraft.client.KeyMapping PONDER_KEY=binding("祈樱 · 思索","key.qiying_npc.ponder",GLFW.GLFW_KEY_G);
    @SubscribeEvent public static void keys(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent e) { e.register(JOURNAL); e.register(PONDER_KEY); }
    @SubscribeEvent public static void ponderLayer(RegisterGuiLayersEvent e) {
        e.registerBelow(VanillaGuiLayers.SELECTED_ITEM_NAME, QiyingNpc.id("ponder_prompt"),
            (graphics, delta) -> PonderScreen.drawPrompt(graphics));
    }
    @EventBusSubscriber(modid=QiyingNpc.MOD_ID,value=Dist.CLIENT)
    static final class Inputs {
        @SubscribeEvent public static void hud(net.neoforged.neoforge.client.event.RenderGuiEvent.Post e) {
            QuestHud.draw(e.getGuiGraphics());
        }
        @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
        public static void input(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered e) {
            QuestBlockClient.input(e);
        }
        @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) {
            NpcEditorScreen.cancelPick();PonderScreen.clear();NpcSkins.clear();
            GuideScreen.clear();QuestHud.clear();QuestBlockClient.clear();editorParts.setLength(0);journalParts.setLength(0);directory.clear();
        }
        @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post e) {
            var mc=Minecraft.getInstance();
            GuideScreen.tick(mc);QuestHud.tick(mc);QuestBlockClient.tick(mc);
            PonderScreen.tick(mc);
            while(PONDER_KEY.consumeClick()) PonderScreen.openWithKey(mc);
            while(JOURNAL.consumeClick()) if(mc.screen==null && mc.player!=null) QuestScreen.request(false,0);
        }
    }
    private static double duration(CustomNpc npc,String name) {
        if(npc.visual().appearance().equals("vanilla")) return 0;
        var id=animation(npc.visual());
        var file=id==null?null:GeckoLibCache.getBakedAnimations().get(id);
        var clip=file==null?null:file.animations().get(name);
        if(clip==null) return 0;
        return Double.isFinite(clip.length()) && clip.length()>0?Math.min(clip.length(),1200):20;
    }
    private static void animate(CustomNpc npc,String group) {
        for(String name:NpcConfig.sequence(group)) {
            if(name.startsWith("@")) { npc.enqueue(name,20); continue; }
            var ticks=duration(npc,name);
            if(ticks>0) npc.enqueue(name,(int)Math.ceil(ticks));
        }
    }
    static net.minecraft.client.resources.sounds.SimpleSoundInstance sound(String value) {
        var id=ResourceLocation.tryParse(value);
        var manager=Minecraft.getInstance().getSoundManager();
        if(value.isBlank() || id==null || manager.getSoundEvent(id)==null) return null;
        var instance=net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvent.createVariableRangeEvent(id),1,1);
        manager.play(instance);
        return instance;
    }
    private static final List<NpcDirectory.Row> directory=new java.util.ArrayList<>();
    private static final StringBuilder editorParts=new StringBuilder();
    private static final StringBuilder journalParts=new StringBuilder();
    private static void open(NpcNetwork.ToClient packet) {
        var mc = Minecraft.getInstance();
        switch (packet.kind()) {
            case "ponderPart","ponderPanel","ponderKnownPart","ponderKnown","ponderPrompt","ponderDrop" ->
                PonderScreen.receive(packet.kind(),packet.data());
            case "markPart","marks" -> QuestBlockClient.receive(packet.data());
            case "attack" -> {
                if(mc.level!=null && mc.level.getEntity(packet.entity()) instanceof CustomNpc npc && npc.visibleHere()) {
                    var hit=NpcConfig.JSON.fromJson(packet.data(),NpcNetwork.Strike.class);
                    double ticks=duration(npc,hit.clip());
                    if(ticks>0) npc.strike(hit.clip(),ticks,hit.interval());
                }
            }
            case "motion" -> { if(mc.level!=null && mc.level.getEntity(packet.entity()) instanceof CustomNpc npc && npc.visibleHere()) animate(npc,packet.data()); }
            case "dirPart" -> {
                if(packet.entity()==0) directory.clear();
                directory.addAll(List.of(NpcConfig.JSON.fromJson(packet.data(),NpcDirectory.Row[].class)));
            }
            case "directory" -> {
                if(packet.entity()==0) directory.clear();
                if(directory.size()==packet.entity()) mc.setScreen(new NpcDirectoryScreen(List.copyOf(directory),mc.screen));
                directory.clear();
            }
            case "dirClose" -> {if(mc.screen instanceof NpcDirectoryScreen) mc.setScreen(null);}
            case "dirError" -> {if(mc.screen instanceof NpcDirectoryScreen s) s.error(packet.data());}
            case "copyPanel" -> mc.setScreen(new CopyScreen(NpcConfig.JSON.fromJson(packet.data(),CopyTool.Panel.class)));
            case "disguise" -> mc.setScreen(new DisguiseScreen(NpcConfig.JSON.fromJson(packet.data(),DisguiseTool.Panel.class)));
            case "guidePanel","guidePart","trail","trailDraft" -> GuideScreen.receive(packet.kind(),packet.data());
            case "questReset" -> {
                QuestHud.clearNotices();
                if(mc.screen instanceof QuestScreen || mc.screen instanceof NpcDialogueScreen) mc.setScreen(null);
            }
            case "tracking" -> QuestHud.receive(packet.data());
            case "plaque" -> QuestHud.plaque(packet.data());
            case "journalPart" -> journalParts.append(packet.data());
            case "journalTick","journal" -> {
                String data=packet.data().isEmpty()?journalParts.toString():packet.data();
                journalParts.setLength(0);
                if(packet.kind().equals("journalTick")) {
                    if(mc.screen instanceof QuestScreen s) {
                        var fresh=NpcConfig.JSON.fromJson(data,NpcNetwork.Journal.class);
                        if(s.canRefresh(fresh)) mc.setScreen(new QuestScreen(s,fresh));
                    }
                } else if(mc.screen==null || mc.screen instanceof QuestScreen)
                    mc.setScreen(new QuestScreen(mc.screen,NpcConfig.JSON.fromJson(data,NpcNetwork.Journal.class)));
            }
            case "route" -> mc.setScreen(new RouteScreen(packet.entity(),NpcConfig.JSON.fromJson(packet.data(),RouteTool.Panel.class)));
            case "routeSaved" -> {if(mc.screen instanceof RouteScreen s && s.entity==packet.entity()) mc.setScreen(null);}
            case "editPart" -> editorParts.append(packet.data());
            case "editRefresh" -> {
                String data=editorParts.toString();editorParts.setLength(0);
                if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity()) s.refreshed(Integer.parseInt(packet.data()),NpcConfig.JSON.fromJson(data,NpcNetwork.Editor.class));
            }
            case "edit" -> {
                String data=editorParts.toString(); editorParts.setLength(0);
                mc.setScreen(new NpcEditorScreen(packet.entity(),NpcConfig.JSON.fromJson(data,NpcNetwork.Editor.class)));
            }
            case "reset" -> {if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity()) s.resetDone();}
            case "scene" -> {
                var scene=NpcConfig.JSON.fromJson(packet.data(),NpcNetwork.Scene.class);
                mc.setScreen(new NpcDialogueScreen(packet.entity(),scene)); sound(scene.sound());
            }
            case "sound" -> sound(NpcConfig.JSON.fromJson(packet.data(),String.class));
            case "deleted" -> { if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity()) mc.setScreen(null); }
            case "people" -> { if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity())
                s.people(List.of(NpcConfig.JSON.fromJson(packet.data(),NpcTargets.Row[].class))); }
            case "structures","options","advancements" -> { if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity())
                s.targets(packet.kind(),List.of(NpcConfig.JSON.fromJson(packet.data(),String[].class))); }
            case "saved" -> { if (mc.screen instanceof NpcEditorScreen s && s.entity == packet.entity()) s.saved(NpcConfig.JSON.fromJson(packet.data(),NpcNetwork.Saved.class)); }
            case "rejected" -> {
                String error=NpcConfig.JSON.fromJson(packet.data(),String.class);
                if(mc.screen instanceof NpcEditorScreen s && s.entity==packet.entity()) s.rejected(error);
                if(mc.screen instanceof RouteScreen s && s.entity==packet.entity()) s.rejected(error);
            }
            case "close" -> { if (mc.screen instanceof NpcDialogueScreen) mc.setScreen(null); }
        }
    }
    static ResourceLocation resolved(String explicit, String prefix, String extension) {
        if (explicit == null || explicit.isBlank()) return null;
        var id = ResourceLocation.tryParse(explicit); if (id == null) return null;
        String p = id.getPath();
        if (!p.startsWith(prefix)) p = prefix + p;
        if (!p.endsWith(extension)) p += extension;
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(),p);
    }
    static boolean hasGeo(NpcConfig.Visual v) {
        var id = resolved(v.geometry(),"geo/",".geo.json"); return id != null && GeckoLibCache.getBakedModels().containsKey(id);
    }
    static ResourceLocation guessedAnimation(NpcConfig.Visual v) {
        var geom = resolved(v.geometry(),"geo/",".geo.json");
        if (geom == null) return STEVE_ANIM;
        var path = geom.getPath();
        return ResourceLocation.fromNamespaceAndPath(geom.getNamespace(),"animations/" + path.substring(4,path.length()-9)+".animation.json");
    }
    static ResourceLocation animation(NpcConfig.Visual v) {
        if (!v.appearance().equals("geo") || !hasGeo(v)) return STEVE_ANIM;
        return v.animation().isBlank() ? guessedAnimation(v) : resolved(v.animation(),"animations/",".animation.json");
    }
    static List<String> motions(NpcConfig.Visual v) {
        if (v.appearance().equals("vanilla")) return List.of();
        var id = animation(v); var clip = id == null ? null : GeckoLibCache.getBakedAnimations().get(id);
        return clip == null ? List.of() : clip.animations().keySet().stream().sorted().toList();
    }
    static void associate(NpcConfig c, String geometry) {
        var preset = NpcPreset.find(geometry);
        if (preset != null) { preset.apply(c); return; }
        c.geometry = geometry; c.appearance = "geo";
        c.texture = VisualAssets.candidates(geometry,true,true).stream().findFirst().orElse("");
        c.animation = VisualAssets.candidates(geometry,false,true).stream().findFirst().orElse("");
        if (STEVE_GEO.toString().equals(geometry)) c.texture=STEVE_TEX.toString();
        syncMotions(c);
    }
    static void syncMotions(NpcConfig c) {
        var names = motions(c.visual());
        c.idle = names.stream().filter(s -> s.toLowerCase(java.util.Locale.ROOT).contains("idle")).findFirst().orElse(names.isEmpty() ? "" : names.getFirst());
        c.ride=names.stream().filter(s->s.toLowerCase(java.util.Locale.ROOT).matches(".*(sit|ride|riding|sitting)$")).findFirst().orElse("");
        c.attack=names.stream().filter(s->s.toLowerCase(java.util.Locale.ROOT).matches(".*(attack|strike|slash|melee|攻击)[._ -]?[0-9]*$")).findFirst().orElse("");
        c.walk = names.stream().filter(s -> s.toLowerCase(java.util.Locale.ROOT).contains("walk")).findFirst().orElse(c.idle);
    }
    static final class Renderer extends GeoEntityRenderer<CustomNpc> {
        private final WeakHashMap<CustomNpc, LivingEntity> actors = new WeakHashMap<>();
        Renderer(EntityRendererProvider.Context ctx) {
            super(ctx,new GeoModel<CustomNpc>() {
                @Override public ResourceLocation getModelResource(CustomNpc n) {
                    var v=n.visual();
                    if(v.skin()!=null) return v.skin().slim()?PLAYER_SLIM:PLAYER_WIDE;
                    return v.appearance().equals("geo") && hasGeo(v) ? resolved(v.geometry(),"geo/",".geo.json") : STEVE_GEO;
                }
                @Override public ResourceLocation getTextureResource(CustomNpc n) {
                    var v = n.visual();
                    if(v.skin()!=null) return NpcSkins.texture(v.skin());
                    if (!v.appearance().equals("geo") || !hasGeo(v)) return STEVE_TEX;
                    var loc = resolved(v.texture(),"textures/",".png");
                    if (loc == null) {
                        var g = getModelResource(n); var path = g.getPath();
                        loc = ResourceLocation.fromNamespaceAndPath(g.getNamespace(),"textures/entity/"+path.substring(4,path.length()-9)+".png");
                    }
                    return Minecraft.getInstance().getResourceManager().getResource(loc).isPresent() ? loc : STEVE_TEX;
                }
                @Override public ResourceLocation getAnimationResource(CustomNpc n) { var a = animation(n.visual()); return a == null ? STEVE_ANIM : a; }
            });
            shadowRadius = .35f;
            CustomNpc.canAnimate = (n, motion) -> {
                var id = animation(n.visual()); var clips = id == null ? null : GeckoLibCache.getBakedAnimations().get(id);
                return clips != null && clips.animations().containsKey(motion);
            };
            addRenderLayer(new NpcHands(this,ctx.getItemInHandRenderer()));
            addRenderLayer(new NpcArmor(this,ctx));
        }
        @Override public void renderCubesOfBone(PoseStack pose,GeoBone bone,VertexConsumer vertices,int light,int overlay,int color) {
            if(!NpcArmor.coversOuterSkin(getAnimatable(),bone)) {
                super.renderCubesOfBone(pose,bone,vertices,light,overlay,color);
                return;
            }
            // The player rigs store the base skin first and the clothing layer second.
            // Skip the latter without mutating the shared skeleton or hiding hand children.
            if(bone.isHidden()) return;
            pose.pushPose();
            try {
                renderCube(pose,bone.getCubes().getFirst(),vertices,light,overlay,color);
            } finally {
                pose.popPose();
            }
        }
        @Override public void renderRecursively(PoseStack pose,CustomNpc npc,GeoBone bone,RenderType type,
                MultiBufferSource buffers,VertexConsumer vertices,boolean reRender,float tick,int light,int overlay,int color) {
            if(NpcHands.replacesProp(npc,bone)) return;
            float pitch=bone.getRotX();
            boolean holding=NpcHands.steveArm(npc,bone);
            // The baked skeleton is shared by all NPCs. Keep this pose local to the arm subtree.
            if(holding) bone.setRotX(NpcHands.heldPitch(pitch));
            try {
                super.renderRecursively(pose,npc,bone,type,buffers,vertices,reRender,tick,light,overlay,color);
            } finally {
                if(holding) bone.setRotX(pitch);
            }
        }
        private final WeakHashMap<CustomNpc,EntityType<?>> failed = new WeakHashMap<>();
        @Override public boolean shouldRender(CustomNpc npc,net.minecraft.client.renderer.culling.Frustum frustum,double x,double y,double z) {
            if(!npc.visibleHere()) return false;
            if(super.shouldRender(npc,frustum,x,y,z)) return true;
            if(npc.visual().scale()<=1 || !npc.shouldRender(x,y,z)) return false;
            var size=VisualAssets.size(npc.visual());
            float radius=size.width()*npc.visual().scale()/2;
            return frustum.isVisible(npc.getBoundingBox().inflate(radius,0,radius).expandTowards(0,size.height()*npc.visual().scale(),0));
        }
        private final WeakHashMap<CustomNpc,DialogueTurn> turns=new WeakHashMap<>();
        private static final class DialogueTurn {
            float from, start=-1, duration;
            float angle(CustomNpc npc,float tick,boolean talking) {
                float time=npc.tickCount+tick;
                if(talking) {
                    var viewer=Minecraft.getInstance().player.getPosition(tick);
                    var at=npc.getPosition(tick);
                    from=(float)Math.toDegrees(Math.atan2(at.x-viewer.x,viewer.z-at.z));
                    start=-1;
                    return from;
                }
                float target=net.minecraft.util.Mth.rotLerp(tick,npc.yBodyRotO,npc.yBodyRot);
                float delta=net.minecraft.util.Mth.wrapDegrees(target-from);
                if(start<0) {
                    start=time;
                    duration=10+Math.abs(delta)/9;
                }
                float t=Math.clamp((time-start)/duration,0,1);
                return t>=1?Float.NaN:from+delta*t*t*(3-2*t);
            }
        }
        @Override public void render(CustomNpc npc,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
            if(!npc.visibleHere()) return;
            var mc=Minecraft.getInstance();
            boolean speaking=!npc.isPreview() && mc.player!=null && mc.screen instanceof NpcDialogueScreen dialog && dialog.faces(npc);
            var turn=speaking?turns.computeIfAbsent(npc,n->new DialogueTurn()):turns.get(npc);
            float view=turn==null?Float.NaN:turn.angle(npc,tick,speaking);
            if(Float.isNaN(view)) {
                if(turn!=null) turns.remove(npc);
                renderModel(npc,yaw,tick,pose,buffers,light);
                return;
            }
            // Both GeckoLib and delegated mob renderers read the entity's interpolation fields.
            float body=npc.yBodyRot, ob=npc.yBodyRotO, head=npc.yHeadRot, oh=npc.yHeadRotO;
            float rot=npc.getYRot(), old=npc.yRotO, pitch=npc.getXRot(), op=npc.xRotO;
            try {
                npc.setYRot(view); npc.yRotO=npc.yBodyRot=npc.yBodyRotO=npc.yHeadRot=npc.yHeadRotO=view;
                npc.setXRot(0); npc.xRotO=0;
                renderModel(npc,view,tick,pose,buffers,light);
            } finally {
                npc.yBodyRot=body; npc.yBodyRotO=ob; npc.yHeadRot=head; npc.yHeadRotO=oh;
                npc.setYRot(rot); npc.yRotO=old; npc.setXRot(pitch); npc.xRotO=op;
            }
        }
        private void renderModel(CustomNpc npc,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
            float h=VisualAssets.size(npc.visual()).height();
            pose.pushPose();
            var v=npc.visual();
            float factor=npc.isPreview()?1:v.scale();
            var preset=NpcPreset.find(v.geometry());
            boolean seated=npc.isPassenger() && npc.cue().isEmpty() && v.appearance().equals("geo")
                && preset!=null && preset.animation.equals(v.animation()) && v.ride().equals("sit");
            // Position bent knees beyond the front edge of an ordinary block seat.
            if(seated && npc.getVehicle() instanceof NpcSeat && preset!=NpcPreset.MARCO && preset!=NpcPreset.OTTO) {
                double angle=Math.toRadians(net.minecraft.util.Mth.rotLerp(tick,npc.yBodyRotO,npc.yBodyRot));
                pose.translate(-.29*Math.sin(angle),0,.29*Math.cos(angle));
            }
            pose.scale(factor,factor,factor);
            float wave=(float)Math.sin((npc.tickCount+tick)*.4);
            if(npc.cue().equals("@bow")) pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-yaw));
            if(npc.cue().equals("@bow")) {
                pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-18-7*wave));
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(yaw));
            }
            if(npc.cue().equals("@hop")) pose.translate(0,.23*Math.abs(wave),0);
            try { h=factor*drawBody(npc,yaw,tick,pose,buffers,light,h); } finally { pose.popPose(); }
            if(seated) h-=factor*(preset==NpcPreset.OTTO || preset==NpcPreset.MARCO?5.5f:10f)/16;
            if(npc.isPassenger() && npc.cue().isEmpty() && v.appearance().equals("steve")
                && v.ride().equals("animation.steve.sit")) h-=factor*10/16;
            if(npc.isPreview() || npc.isInvisible() || !Minecraft.renderNames() || entityRenderDispatcher.distanceToSqr(npc)>4096 || v.name().isEmpty() && v.title().isEmpty()) return;
            // Occlude both lines together so a wall cannot clip individual letters.
            var mc=Minecraft.getInstance();
            var camera=mc.gameRenderer.getMainCamera().getPosition();
            var at=npc.getPosition(tick);
            if(!clear(npc,camera,at.add(0,h*.82,0)) && !clear(npc,camera,at.add(0,h*.45,0))) return;
            var font=mc.font;
            var nameText=NpcText.styled(v.name());
            var titleText=NpcText.styled(v.title());
            int max=Math.max(font.width(nameText),(int)Math.ceil(font.width(titleText)*NpcText.TITLE_SCALE));
            float scale=Math.clamp(3.15f/Math.max(1,max),.016f,.025f);
            int wrap=(int)(3.15f/scale);
            var name=font.split(nameText,wrap);
            var title=font.split(titleText,(int)(wrap/NpcText.TITLE_SCALE));
            pose.pushPose();
            pose.translate(0,h+.40+v.offset(),0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());pose.scale(scale,-scale,scale);
            if(!v.title().isEmpty()) lines(title,NpcText.TITLE_SCALE,0xffc2f1f2,pose,buffers);
            if(!v.name().isEmpty()) lines(name,1,0xffffe2a3,pose,buffers);
            pose.popPose();
        }
        private boolean clear(CustomNpc npc,net.minecraft.world.phys.Vec3 from,net.minecraft.world.phys.Vec3 to) {
            return npc.level().clip(new net.minecraft.world.level.ClipContext(from,to,
                net.minecraft.world.level.ClipContext.Block.VISUAL,net.minecraft.world.level.ClipContext.Fluid.NONE,npc))
                .getType()==net.minecraft.world.phys.HitResult.Type.MISS;
        }
        private void lines(List<net.minecraft.util.FormattedCharSequence> rows,float size,int color,PoseStack pose,MultiBufferSource buffers) {
            var font=Minecraft.getInstance().font;
            pose.pushPose();
            pose.scale(size,size,1);
            int y=0;
            for(var text:rows.reversed()) {
                int light=net.minecraft.client.renderer.LightTexture.FULL_BRIGHT;
                float half=font.width(text)/2f;
                var matrix=pose.last().pose();
                font.drawInBatch(text,-half,y,color,true,matrix,buffers,net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH,0,light);
                y-=font.lineHeight+3;
            }
            pose.popPose();
            pose.translate(0,y*size,0);
        }
        private float drawBody(CustomNpc npc,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light,float height) {
            if (npc.visual().appearance().equals("vanilla")) {
                var id = ResourceLocation.tryParse(npc.visual().vanilla());
                var type = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
                var actor = actors.get(npc);
                if (type != null && failed.get(npc)!=type && (actor == null || actor.getType() != type) && VisualAssets.living(type)) {
                    try {
                        if (type.create(npc.level()) instanceof LivingEntity living && !(living instanceof CustomNpc) && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(living)!=null) {
                            actor = living; actor.setCustomName(null); actor.setCustomNameVisible(false); actors.put(npc,living); failed.remove(npc);
                        } else failed.put(npc,type);
                    } catch(RuntimeException ex) { failed.put(npc,type); }
                }
                if (actor != null && actor.getType() == type) {
                    // A client-only stand-in must never be added to the real vehicle's passengers.
                    if(npc.isPassenger() && !actor.isPassenger()) actor.startRiding(new NpcSeat(QiyingNpc.SEAT.get(),npc.level()),true);
                    if(!npc.isPassenger() && actor.isPassenger()) actor.stopRiding();
                    actor.setPos(npc.position()); actor.tickCount = npc.tickCount; actor.yBodyRot = npc.yBodyRot; actor.yBodyRotO = npc.yBodyRotO;
                    actor.yHeadRot = npc.yHeadRot; actor.yHeadRotO = npc.yHeadRotO; actor.setXRot(npc.getXRot()); actor.xRotO = npc.xRotO;
                    actor.setYRot(npc.getYRot()); actor.yRotO = npc.yRotO; actor.setPose(npc.getPose()); actor.deathTime = npc.deathTime; actor.hurtTime = npc.hurtTime;
                    actor.swinging = npc.swinging; actor.attackAnim = npc.attackAnim; actor.oAttackAnim = npc.oAttackAnim;
                    actor.setDeltaMovement(npc.getDeltaMovement()); actor.setOnGround(npc.onGround());
                    actor.walkAnimation.update(npc.cue().equals("@walk") || npc.isPreview() && npc.previewAnimation.equals("walk") ? .6f : npc.walkAnimation.speed(),.5f);
                    for (var s : List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND)) {
                        var stack = npc.getItemBySlot(s); if (!ItemStack.matches(stack,actor.getItemBySlot(s))) actor.setItemSlot(s,stack.copy());
                    }
                    NpcHands.renderActor(actor,npc.visual(),yaw,tick,pose,buffers,light);
                    return actor.getBbHeight();
                }
            }
            if (GeckoLibCache.getBakedModels().containsKey(STEVE_GEO)) super.render(npc,yaw,tick,pose,buffers,light);
            return height;
        }
        @Override public boolean shouldShowName(CustomNpc npc) { return false; }
    }
}
