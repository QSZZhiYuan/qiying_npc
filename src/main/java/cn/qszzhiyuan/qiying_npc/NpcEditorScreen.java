package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.cache.GeckoLibCache;

import java.util.*;
import java.util.function.*;

final class NpcEditorScreen extends Screen {
    private static final int GOLD = RpgUi.GOLD;
    private final String[] TABS = {tr("qiying.ui.home"), tr("qiying.ui.ai"), tr("qiying.ui.inventory"), tr("qiying.ui.dialogue"), tr("qiying.ui.quests"), tr("qiying.ui.faction"), tr("qiying.ui.spawn")};
    int entity;
    private UUID uuid;
    private final UUID profile;
    private int catalog;
    private final List<QuestCatalog.Chapter> chapters;
    private final Map<String,Integer> categories;
    private String categoryDraft="";
    private boolean questDisplay;
    private boolean managingChapters,editingStats,openingRules,choosingType;
    private int chapterIndex,chapterScroll;
    private String chapterFilter=QuestCatalog.ALL;
    private final NpcConfig c;
    private final List<Row> rows = new ArrayList<>();
    private record Row(String label, ObjIntConsumer<int[]> add) {}
    private int rev, tab, page, x, y, w, formW;
    private int node = -1, opt = -1, quest = -1, loot = -1, trade = -1;
    private int nodeScroll, optionScroll, questScroll;
    private int pickPage;
    private String picker = "", status = "", previewMotion = "";
    private CustomNpc dummy;
    private boolean rebuilding, saving;
    private String skinQuery;
    private EditBox skinInput;
    private Button skinFetch, skinReset;
    private java.util.concurrent.CompletableFuture<NpcSkin> skinRequest;
    private boolean editingHands,offhand,draggingHands;
    private float handYaw,handPitch,handZoom=1;
    private NpcConfig fitting;
    private String candidate="";
    private long clickAt;
    private NpcConfig.Line condition;
    private NpcConfig.Goal goalEdit;
    private static NpcEditorScreen pickingEditor;
    private NpcConfig.Option effects;
    private boolean commands;
    private final boolean allowConsole;
    private int goalScroll;
    private net.minecraft.client.resources.sounds.SimpleSoundInstance audition;
    private final Map<String,String> npcNames=new HashMap<>();
    private final Map<String,String> pickerLocations=new HashMap<>();
    private boolean subpage() { return editingHands || commands || questDisplay || editingStats || openingRules || condition!=null || goalEdit!=null || effects!=null || dialogueSettings || rewardEdit!=null; }
    private void resetPicker() {
        cancelSkinRequest();
        stopAudio(); itemSelection=null; backpack=null; fitting=null; candidate=""; picker=""; clickAt=0; filter=""; dummy=null;
    }
    private void stopAudio() { if(audition!=null) {minecraft.getSoundManager().stop(audition); audition=null;} }
    @Override public void removed() { stopAudio(); cancelSkinRequest(); }
    private String submitted,originalCatalogue,submittedCatalogue;
    private String catalogueJson() {return NpcConfig.JSON.toJson(List.of(c.quests,chapters,categories));}
    void refreshed(int id,NpcNetwork.Editor fresh) {
        if(!saving) return;
        var screen=new NpcEditorScreen(id,fresh);
        screen.tab=tab;screen.status=tr("qiying.ui.saved_synced");
        minecraft.setScreen(screen);
    }

    NpcEditorScreen(int entity, NpcNetwork.Editor data) {
        super(Component.literal(tr("qiying.ui.editor_title"))); this.entity = entity; uuid = data.uuid(); rev = data.revision(); c = data.config();
        skinQuery=c.skin==null?"":c.skin.name();
        profile=data.profile(); catalog=data.catalog(); chapters=data.chapters();categories=data.categories(); npcNames.putAll(data.names());
        if(c.legacyGreeting()) c.dialogue.getFirst().text="";
        allowConsole=data.allowConsole();
        originalCatalogue=catalogueJson();
    }
    void resetDone() { status=tr("qiying.ui.recalled"); }
    void saved(NpcNetwork.Saved result) {
        boolean unchanged=saving && submittedCatalogue.equals(catalogueJson()) && draftJson().equals(submitted);
        originalCatalogue=submittedCatalogue;
        rev=result.npc();catalog=result.catalog();
        entity=result.entity();uuid=result.uuid();
        if(unchanged) {status=tr("qiying.ui.saved_world");dirty=false;}
        else if(dirty) status=tr("qiying.ui.pending");
        saving=false;
    }
    void rejected(String key) { saving = false; status = Component.translatable(key).getString(); }
    private void relayout() { rebuilding = true; clearWidgets(); setFocused(null); init(); rebuilding = false; }
    private void change() { dirty=true; status = tr("qiying.ui.unsaved"); }
    private void nav(Runnable operation) { operation.run(); page = 0; relayout(); }
    @Override protected void init() {
        w = Math.min(760, width - 12); x = (width - w) / 2; y = 7;
        longText=null;skinInput=null;
        if(confirm!=null) {confirmation();return;}
        if(renameDraft!=null) {renameScreen();return;}
        var names = TABS.length;
        for (int i = 0; i < names; i++) {
            int idx = i, l = x + i*w/names, r = x + (i+1)*w/names;
            button(l+1,y+16,r-l-2,19,(tab==i ? "◆ " : "") + TABS[i], () -> nav(() -> { tab=idx; editingHands=questDisplay=managingChapters=editingStats=openingRules=choosingType=false; resetPicker(); dialogueSettings=false;rewardEdit=null;trade=-1;condition=null;effects=null;commands=false;goalEdit=null; }));
        }
        boolean preview = (tab == 0 || tab == 1 && !editingStats) && w >= 300 && picker.isEmpty();
        formW = preview ? w - Math.min(145,w/3) : w;
        button(x+w-158,height-26,51,20,tr("qiying.ui.recall"),()->{
            if(saving) return;
            PacketDistributor.sendToServer(new NpcNetwork.ToServer("reset",entity,uuid,rev,""));
        }).setTooltip(Tooltip.create(Component.literal(tr("qiying.ui.return_home_now_personal_routes_return"))));
        button(x+w-105,height-26,51,20,tr("qiying.ui.save"),this::save);
        button(x+w-52,height-26,51,20,(!picker.isEmpty() || subpage() || managingChapters)?tr("qiying.ui.back"):tr("qiying.ui.close"),this::onClose);
        if(backpack!=null) {
            int top=y+37,bottom=height-32;
            addRenderableOnly((g,mx,my,t)->backpack.draw(g,x+3,top,w-6,bottom));
            backpack.layout(x+3,top,w-6,bottom,this::addRenderableWidget,this::onClose);
            return;
        }
        if (picker.equals("preset")) { presetGallery(); return; }
        if (!picker.isEmpty()) { picker(); return; }
        if(editingHands) {handEditor();return;}
        if(commands) {commandEditor();return;}
        if (tab == 3 && !subpage()) { dialogueWorkspace(); return; }
        if(managingChapters) {chapterWorkspace();return;}
        if (tab == 4 && !subpage()) { questWorkspace(); return; }
        rows.clear();
        addRenderableOnly((g,mx,my,t) -> RpgUi.panel(g,x+3,y+37,formW-1,height-y-69));
        if(rewardEdit!=null) reward(rewardEdit);
        else if(questDisplay) displayForm();
        else if(editingStats) statForm();
        else if(openingRules) openingForm();
        else if(condition!=null) conditionForm();
        else if(goalEdit!=null) goalForm();
        else if(effects!=null) effectForm();
        else switch (tab) { case 0 -> home(); case 1 -> ai(); case 2 -> inventory(); case 3 -> dialogue();  case 5 -> faction(); case 6 -> spawn(); }
        int rowHeight=22, fixed=rewardEdit==null?0:1;
        int per=Math.max(1,(height-81)/rowHeight-fixed),pages=Math.max(1,(rows.size()-fixed+per-1)/per);
        page = Math.max(0, Math.min(page,pages-1));
        for (int i=0;i<fixed+per;i++) {
            int index=i<fixed?i:page*per+i;
            if(index>=rows.size()) break;
            int yy=y+39+i*rowHeight; var row=rows.get(index);
            int lw = row.label.isEmpty() ? 0 : Math.min(104,formW/2-5);
            if (lw != 0) addRenderableOnly((g,mx,my,t) -> {
                RpgUi.fit(g,row.label,x+8,yy+6,lw-8,RpgUi.TEXT);
                if(mx>=x+8 && mx<x+lw && my>=yy && my<yy+19 && font.width(row.label)>lw-8)
                    setTooltipForNextRenderPass(Component.literal(row.label));
            });
            row.add.accept(new int[]{x+8+lw,Math.max(10,formW-16-lw)},yy);
        }
        if (pages > 1) {
            button(x+1,height-26,20,20,"‹",() -> { page--; relayout(); });
            button(x+24,height-26,20,20,"›",() -> { page++; relayout(); });
            int p = page;
            addRenderableOnly((g,mx,my,t) -> g.drawString(font,(p+1)+" / "+pages,x+48,height-20,GOLD,false));
        }
        if (preview) preview(x+formW+4,x+w-4);
    }
    private void preview(int xx,int rr) {
        int bottom=height-33;
        addRenderableOnly((g,mx,my,t)->{
            if(dummy==null && minecraft.level!=null) dummy=QiyingNpc.NPC.get().create(minecraft.level);
            if(dummy==null) return;
            var v=fitting==null?c:fitting;
            RpgUi.panel(g,xx,y+39,rr-xx,bottom-y-39);
            String name=switch(v.appearance) {
                case "vanilla" -> NpcLabels.entity(v.vanilla);
                case "geo" -> NpcLabels.model(v.geometry);
                default -> v.skin==null?tr("qiying.ui.steve"):v.skin.name();
            };
            RpgUi.center(g,font.plainSubstrByWidth(name,rr-xx-10),(xx+rr)/2,y+46,RpgUi.GOLD);
            dummy.preview(v); dummy.previewAnimation=fitting==null?previewMotion:"";
            var size=VisualAssets.size(v.visual());
            int scale=(int)Math.clamp(Math.min((rr-xx-12)/Math.max(.6f,size.width()),(bottom-y-80)/Math.max(.5f,size.height())),1,90);
            if(bottom-y>90) {
                // Keep the entire model in front of the opaque parchment, including rotated heads.
                g.pose().pushPose();
                g.pose().translate(0,0,200);
                float yaw=Math.clamp(((xx+rr)*.5f-mx)/128f,-.85f,.85f);
                float pitch=Math.clamp(((y+40+bottom)*.5f-my)/240f,-.28f,.28f);
                InventoryScreen.renderEntityInInventoryFollowsAngle(g,xx+2,y+58,rr-2,bottom-18,
                    Math.max(1,(int)(scale*.91)),(size.height()-dummy.getBbHeight())/2,yaw,pitch,dummy);
                g.pose().popPose();
            }
            String hint=picker.isEmpty()?(previewMotion.isBlank()?tr("qiying.ui.move_mouse_to_rotate"):display(previewMotion)):tr("qiying.ui.preview_hint");
            RpgUi.centerFit(g,hint,(xx+rr)/2,bottom-14,rr-xx-6,RpgUi.MINT);
        });
    }
    private Button button(int x,int y,int w,int h,String caption,Runnable run) {
        return addRenderableWidget(RpgUi.button(x,y,w,h,caption,run));
    }
    private void row(String label,ObjIntConsumer<int[]> draw) { rows.add(new Row(label,draw)); }
    private void act(String text,Runnable r) { row("",(p,y) -> button(p[0],y,p[1],19,text,r)); }
    private void info(String text) {
        row("",(p,y)->addRenderableOnly((g,mx,my,t)->{
            RpgUi.fit(g,text,p[0],y+6,p[1],GOLD);
            if(font.width(text)>p[1] && mx>=p[0] && mx<p[0]+p[1] && my>=y && my<y+19)
                setTooltipForNextRenderPass(Component.literal(text));
        }));
    }
    private void field(String label, Supplier<String> get, Consumer<String> set, int max) {
        row(label,(p,y) -> {
            var box = RpgUi.input(p[0],y+1,p[1],17,label);
            box.setMaxLength(max); box.setValue(get.get()); box.setResponder(s -> { if (!rebuilding) { set.accept(s); change(); } }); addRenderableWidget(box);
        });
    }
    private void num(String label,IntSupplier get,IntConsumer set) { field(label,() -> Integer.toString(get.getAsInt()),s -> { try { set.accept(Integer.parseInt(s)); } catch (NumberFormatException ignored) {} },10); }
    private void decimal(String label,DoubleSupplier get,DoubleConsumer set) { field(label,() -> Double.toString(get.getAsDouble()),s -> { try { double value = Double.parseDouble(s); if (Double.isFinite(value)) set.accept(value); } catch (NumberFormatException ignored) {} },12); }
    private void flag(String label,BooleanSupplier get,Consumer<Boolean> set) { row(label,(p,y) -> button(p[0],y,p[1],19,get.getAsBoolean()?tr("qiying.ui.on"):tr("qiying.disguise.off"),() -> { set.accept(!get.getAsBoolean()); change(); relayout(); })); }
    private void cycle(String label,Supplier<String> get,Consumer<String> set,String[] values,String[] captions) {
        row(label,(p,y) -> {
            int i=Math.max(0,Arrays.asList(values).indexOf(get.get()));
            button(p[0],y,p[1],19,captions[i]+"  ›",() -> { set.accept(values[(i+1)%values.length]); change(); relayout(); });
        });
    }
    private void pick(String key) { resetPicker(); picker=key; pickPage=0; relayout(); }
    static String display(String value) {
        return switch(value) {
            case "@bow" -> tr("qiying.motion.bow"); case "@hop" -> tr("qiying.motion.hop"); case "@walk" -> tr("qiying.motion.walk_in_place");
            case "attack","animation.steve.attack" -> tr("qiying.motion.attack");
            case "animation.steve.sit" -> tr("qiying.motion.sit"); case "idle" -> tr("qiying.motion.idle"); case "walk" -> tr("qiying.motion.walk"); case "run" -> tr("qiying.motion.run");
            case "talk" -> tr("qiying.motion.talk"); case "interact" -> tr("qiying.motion.interact"); case "lean_wall" -> tr("qiying.motion.lean_on_wall");
            case "salute" -> tr("qiying.motion.salute"); case "repair" -> tr("qiying.motion.repair"); case "present" -> tr("qiying.motion.show"); case "sit" -> tr("qiying.motion.sit");
            case "" -> tr("qiying.motion.none"); default -> value;
        };
    }
    private List<String> actionValues() {
        var list=new ArrayList<>(List.of("","@bow","@hop","@walk"));
        list.addAll(NpcClient.motions(c.visual())); return list;
    }
    private void tryModel(String id) {
        long now=net.minecraft.Util.getMillis();
        if(candidate.equals(id) && fitting!=null && now-clickAt<=400) {
            c.appearance=fitting.appearance; c.vanilla=fitting.vanilla;
            c.geometry=fitting.geometry; c.texture=fitting.texture; c.animation=fitting.animation;
            c.idle=fitting.idle; c.walk=fitting.walk; c.ride=fitting.ride; c.attack=fitting.attack;
            resetPicker(); previewMotion=""; change(); page=0; relayout(); return;
        }
        candidate=id;
        fitting=NpcConfig.JSON.fromJson(NpcConfig.JSON.toJson(c),NpcConfig.class);
        if(id.equals("@steve")) {
            fitting.appearance="steve"; fitting.idle="animation.steve.idle"; fitting.walk="animation.steve.walk"; fitting.ride="animation.steve.sit"; fitting.attack="animation.steve.attack";
        } else if(picker.equals("vanilla")) {fitting.appearance="vanilla"; fitting.vanilla=id; fitting.attack="";}
        else NpcClient.associate(fitting,id);
        dummy=null; clickAt=net.minecraft.Util.getMillis();
        if(picker.equals("preset")) relayout();
    }
    private void presetGallery() {
        int top=y+38,bottom=height-32,gap=3,pad=5,gw=w-Math.min(w/3,175)-5;
        var presets=NpcPreset.values();
        int columns=gw>=492 && height>=310?6:gw>=335?4:gw>=260?3:2;
        int count=(presets.length+columns-1)/columns;
        int cellH=(bottom-top-29)/count;
        int cellW=(gw-2*pad+gap)/columns;
        workspacePanel(x,top,gw,bottom-top,tr("qiying.preset.character_gallery"));
        button(x+gw-56,top+3,48,16,tr("qiying.ui.back"),this::onClose);
        for(int i=0;i<presets.length;i++) {
            var preset=presets[i];
            int px=x+pad+(i%columns)*cellW, py=top+24+(i/columns)*cellH;
            String caption=tr(preset.nameKey);
            if(cellW<112) caption=net.minecraft.locale.Language.getInstance().getOrDefault(preset.nameKey+".short",caption);
            var tile=addRenderableWidget(RpgUi.portrait(px,py,cellW-gap,cellH-3,
                (preset.geometry.equals(candidate)?"◆ ":"")+caption,()->tryModel(preset.geometry),
                QiyingNpc.id(preset.portrait)));
            tile.setTooltip(Tooltip.create(Component.literal(tr(preset.nameKey))));
        }
        preview(x+gw+4,x+w-2);
    }
    private void identity(boolean name) {
        row("",(p,yy)->{
            workspaceLabel(p[0],yy+5,name?tr("qiying.home.name"):tr("qiying.home.title"));
            workspaceField(p[0]+27,yy,p[1]-84,name?tr("qiying.home.name"):tr("qiying.home.title"),()->name?c.name:c.title,
                v->{if(name)c.name=v;else c.title=v;},name?64:60)
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.home.color_hint"))));
            boolean hidden=name?c.hideName:c.hideTitle;
            button(p[0]+p[1]-54,yy,54,18,hidden?"◆ "+tr("qiying.home.hidden"):tr("qiying.home.hide"),()->{
                if(name)c.hideName=!hidden;else c.hideTitle=!hidden; change(); relayout();
            });
        });
    }
    private void skinControls() {
        row("",(p,yy)->{
            int labelWidth=Math.min(font.width(tr("qiying.home.player_id")),Math.max(30,p[1]-138));
            int left=p[0]+labelWidth+6,right=p[0]+p[1];
            addRenderableOnly((g,mx,my,t)->RpgUi.fit(g,tr("qiying.home.player_id"),p[0],yy+5,labelWidth,RpgUi.MUTED));
            skinInput=addRenderableWidget(RpgUi.input(left,yy+1,right-left-99,17,tr("qiying.home.player_id")));
            skinInput.setMaxLength(40);
            skinInput.setValue(skinQuery);
            skinInput.setTooltip(Tooltip.create(Component.literal(tr("qiying.home.skin_help"))));
            skinInput.setResponder(s->{
                skinQuery=s;updateSkinButtons();
                if(skinInput.isFocused() && !s.isBlank()) status=tr("qiying.home.skin_preview");
            });
            skinFetch=button(right-96,yy,56,19,tr("qiying.home.get_skin"),this::fetchSkin);
            skinReset=button(right-37,yy,37,19,tr("qiying.home.reset_skin"),()->{
                cancelSkinRequest();
                if(c.skin!=null) { c.skin=null; dummy=null; change(); }
                skinInput.setValue("");
                status=tr("qiying.home.restored_steve")+(dirty?tr("qiying.home.unsaved"):"");
            });
            skinReset.setTooltip(Tooltip.create(Component.literal(tr("qiying.home.clear_the_skin_and_restore_steve"))));
            updateSkinButtons();
        });
    }
    private void updateSkinButtons() {
        if(skinInput==null) return;
        skinInput.setEditable(skinRequest==null);
        skinFetch.active=skinRequest==null && !skinQuery.isBlank();
        skinFetch.setMessage(Component.literal(skinRequest==null?tr("qiying.home.get_skin"):tr("qiying.home.loading")));
        skinReset.active=c.skin!=null || !skinQuery.isEmpty();
    }
    private void cancelSkinRequest() {
        if(skinRequest==null) return;
        var request=skinRequest;
        skinRequest=null;
        request.cancel(false);
        status=tr("qiying.home.skin_request_canceled");
        updateSkinButtons();
    }
    private void fetchSkin() {
        if(saving || skinRequest!=null || skinQuery.isBlank()) return;
        status=tr("qiying.home.skin_loading");
        var request=NpcSkins.fetch(skinQuery.trim());
        skinRequest=request;
        updateSkinButtons();
        request.whenCompleteAsync((skin,error)->{
            if(skinRequest!=request || minecraft.screen!=this) return;
            skinRequest=null;
            if(error!=null) status=NpcSkins.error(error);
            else {
                if(!skin.equals(c.skin)) { c.skin=skin; dummy=null; change(); }
                skinQuery=skin.name();
                if(skinInput!=null) skinInput.setValue(skinQuery);
                status=tr("qiying.home.skin_loaded", skin.name())+(dirty?tr("qiying.home.save_to_apply"):"");
            }
            updateSkinButtons();
        },minecraft);
    }
    private void home() {
        identity(true);identity(false);
        row("",(p,yy)->{
            String[] keys={"preset","vanilla","geo"}, caps={tr("qiying.home.presets"),tr("qiying.home.mobs"),tr("qiying.home.custom_models")};
            for(int i=0;i<3;i++) {
                int idx=i;
                button(p[0]+i*p[1]/3,yy,p[1]/3-2,19,caps[i],()->pick(keys[idx]));
            }
        });
        if("steve".equals(c.appearance)) skinControls();
        row("",(p,yy)->{
            button(p[0],yy,p[1]/2-2,19,tr("qiying.home.reload_local_assets"),()->{
                status=tr("qiying.home.reloading_assets");
                minecraft.reloadResourcePacks().thenRunAsync(()->{status=tr("qiying.home.local_assets_reloaded");dummy=null;relayout();},minecraft);
            });
            button(p[0]+p[1]/2,yy,p[1]/2,19,tr("qiying.home.delete_npc"),()->{
                if(saving) return;
                askDelete(tr("qiying.home.remove_npc", NpcText.plain(c.name)),()->{
                    PacketDistributor.sendToServer(new NpcNetwork.ToServer("delete",entity,uuid,rev,""));
                    status=tr("qiying.home.removing_npc");relayout();
                });
            });
        });
        decimal(tr("qiying.home.scale_0_1_20"),()->c.modelScale,v->c.modelScale=Math.clamp(v,.1,20));
        if (c.appearance.equals("vanilla")) { field(tr("qiying.home.entity_id"),() -> c.vanilla,s -> c.vanilla=s,220); info(tr("qiying.home.mob_help")); }
        if (c.appearance.equals("geo")) {
            field(tr("qiying.home.model_file"),() -> c.geometry,s -> c.geometry=s,220);
            field(tr("qiying.home.animation_opt"),() -> c.animation,s -> c.animation=s,220); field(tr("qiying.home.texture_opt"),() -> c.texture,s -> c.texture=s,220);
            act(tr("qiying.home.match_by_model_name"),()->{NpcClient.associate(c,c.geometry); dummy=null; previewMotion=""; change(); relayout();});
            act(tr("qiying.home.texture")+" · "+(c.texture.isBlank()?tr("qiying.home.no_match"):c.texture),()->pick("texture"));
            act(tr("qiying.home.animation_file")+" · "+(c.animation.isBlank()?tr("qiying.home.no_match"):c.animation),()->pick("animation"));
        }


        decimal(tr("qiying.home.name_tag_offset"),()->c.nameOffset,v->c.nameOffset=v);
        info(tr("qiying.home.offset_help"));
        flag(tr("qiying.home.boss_bar"),() -> c.boss,v -> c.boss=v);
        cycle(tr("qiying.home.bar_color"),() -> c.color,v -> c.color=v,new String[]{"PURPLE","PINK","BLUE","RED","GREEN","YELLOW","WHITE"},new String[]{tr("qiying.color.purple"),tr("qiying.color.pink"),tr("qiying.color.blue"),tr("qiying.color.red"),tr("qiying.color.green"),tr("qiying.color.yellow"),tr("qiying.color.white")});
    }
    private void statForm() {
        act("＋ "+tr("qiying.ai.add_attribute")+"   "+c.attributes.size()+" / 32",()->{
            if(c.attributes.size()>=32) return;
            c.attributes.add(new NpcConfig.Stat());change();page=Integer.MAX_VALUE;relayout();
        });
        info(tr("qiying.ai.attribute_help"));
        for(var stat:c.attributes) row("",(p,yy)->{
            int l=p[0], end=l+p[1], dw=Math.clamp(p[1]/5,53,110), idWidth=p[1]-dw-105;
            var id=workspaceField(l,yy,idWidth,tr("qiying.ai.attribute_id"),()->stat.id,v->stat.id=v,220);
            id.setTooltip(Tooltip.create(Component.literal(tr("qiying.ai.attribute_example"))));
            var value=workspaceField(l+idWidth+3,yy,dw,tr("qiying.ai.amount"),()->Double.toString(stat.value),v->{
                try {stat.value=Double.parseDouble(v);}catch(NumberFormatException ignored){stat.value=0;}
            },14);
            value.setFilter(v->v.matches("-?[0-9]*([.][0-9]*)?"));
            button(end-98,yy,54,18,stat.percent?tr("qiying.ai.percent"):tr("qiying.ai.flat"),()->{stat.percent=!stat.percent;change();relayout();});
            button(end-41,yy,41,18,tr("qiying.ai.delete"),()->askDelete(tr("qiying.ai.remove_attribute", stat.id),()->{c.attributes.remove(stat);change();relayout();}));
        });
    }
    private void ai() {
        cycle(tr("qiying.ai.protection"),()->c.protection,v->c.protection=v,new String[]{"NORMAL","INVINCIBLE","PLAYERS"},
            new String[]{tr("qiying.ai.normal"),tr("qiying.ai.invincible"),tr("qiying.ai.immune_to_players")});
        cycle(tr("qiying.ai.pushing"),()->c.pushing,v->c.pushing=v,new String[]{"ALL","EXCEPT_PLAYERS","NONE"},
            new String[]{tr("qiying.ai.allow"),tr("qiying.ai.block_players"),tr("qiying.ai.push_none")});
        act(tr("qiying.ai.custom_attributes")+" · "+c.attributes.size()+" "+tr("qiying.ai.entries")+"  ›",()->nav(()->editingStats=true));
        flag(tr("qiying.ai.free_rotation"),()->c.rotate,v->c.rotate=v);
        if(!c.rotate) {
            decimal(tr("qiying.ai.fixed_angle"),()->c.yaw,v->c.yaw=v);
            row("",(p,yy)->{
                String[] names={tr("qiying.ai.s_0"),tr("qiying.ai.w_90"),tr("qiying.ai.n_180"),tr("qiying.ai.e_90")};
                for(int i=0;i<4;i++) {
                    int index=i;
                    button(p[0]+p[1]*i/4,yy,p[1]/4-2,19,names[i],()->{c.yaw=index==3?-90:index*90;change();relayout();});
                }
            });
        }
        flag(tr("qiying.ai.return_home"),()->c.returnHome,v->c.returnHome=v);
        flag(tr("qiying.ai.ignore_leads"),()->c.leashImmune,v->c.leashImmune=v);
        flag(tr("qiying.ai.face_speaker"),()->c.facePlayer,v->c.facePlayer=v);
        cycle(tr("qiying.ai.mob_type"),() -> c.creature,s -> c.creature=s,new String[]{"NORMAL","UNDEAD","ARTHROPOD","AQUATIC","ILLAGER"},new String[]{tr("qiying.ai.regular"),tr("qiying.ai.undead"),tr("qiying.ai.arthropod"),tr("qiying.ai.aquatic"),tr("qiying.ai.illager")});
        flag(tr("qiying.ai.effect_immunity"),() -> c.noEffects,v -> c.noEffects=v); flag(tr("qiying.ai.no_suffocation"),() -> c.noSuffocate,v -> c.noSuffocate=v); flag(tr("qiying.ai.burn_in_sunlight"),() -> c.sunburn,v -> c.sunburn=v);
        decimal(tr("qiying.ai.max_health"),() -> c.health,v -> c.health=v); decimal(tr("qiying.ai.attack_damage"),() -> c.damage,v -> c.damage=v); decimal(tr("qiying.ai.attacks_sec"),() -> c.attacks,v -> c.attacks=v);
        decimal(tr("qiying.ai.attack_range"),() -> c.range,v -> c.range=v); decimal(tr("qiying.ai.move_speed"),() -> c.speed,v -> c.speed=v);
        cycle(tr("qiying.ai.movement"),() -> c.movement,v -> c.movement=v,new String[]{"GROUND","FLY","BOTH"},new String[]{tr("qiying.ai.walk"),tr("qiying.ai.fly"),tr("qiying.ai.walk_and_fly")});
        flag(tr("qiying.ai.attack_enemies"),() -> c.aggressive,v -> c.aggressive=v); flag(tr("qiying.ai.respawn"),() -> c.respawn,v -> c.respawn=v); num(tr("qiying.ai.respawn_delay_s"),() -> c.cooldown,v -> c.cooldown=v);
        if (c.appearance.equals("vanilla")) {
            act(tr("qiying.ai.preview_walking"),() -> { previewMotion=previewMotion.equals("walk")?"":"walk"; });
            info(tr("qiying.ai.mob_animations_use_the_mob_s"));
        } else {
            act(tr("qiying.ai.idle_animations")+" · "+NpcConfig.sequence(c.idle).size()+" / 8  "+c.idle,() -> pick("idle"));
            num(tr("qiying.ai.interval_s"),()->c.idleSeconds,v->c.idleSeconds=Math.clamp(v,0,3600));
            info(tr("qiying.ai.idle_help"));
            act(tr("qiying.ai.move_animation")+" · "+c.walk,() -> pick("walk"));
            act(tr("qiying.ai.attack_animation")+" · "+display(c.attackClip()),()->pick("attack"));
            act(tr("qiying.ai.ride_sit")+" · "+(c.ridingClip().isEmpty()?tr("qiying.ai.use_idle"):c.ridingClip()),()->pick("ride"));
            act(tr("qiying.ai.preview_only"),() -> pick("preview"));
        }
    }
    private void inventory() {
        if (loot >= 0 && loot < c.loot.size()) {
            var l = c.loot.get(loot); act("‹ "+tr("qiying.ai.back_to_gear"),() -> nav(() -> loot=-1));
            inventoryField(tr("qiying.gear.item_id"),()->l.item,v->l.item=v,n->l.count=n); num(tr("qiying.gear.count"),() -> l.count,v -> l.count=v); num(tr("qiying.gear.drop_chance"),() -> l.chance,v -> l.chance=v);
            num(tr("qiying.gear.weight"),() -> l.weight,v -> l.weight=v); info(tr("qiying.gear.zero_weight_rolls_this_drop_independently")); act(tr("qiying.gear.delete_drop"),()->askDelete(tr("qiying.gear.confirm_drop", itemLabel(l.item)),()->nav(()->{c.loot.remove(loot);loot=-1;change();}))); return;
        }
        inventoryField(tr("qiying.gear.head"),()->c.head,v->c.head=v,null);
        inventoryField(tr("qiying.gear.chest"),()->c.chest,v->c.chest=v,null);
        inventoryField(tr("qiying.gear.legs"),()->c.legs,v->c.legs=v,null);
        inventoryField(tr("qiying.gear.feet"),()->c.feet,v->c.feet=v,null);
        handItem(false);
        handItem(true);
        flag(tr("qiying.gear.enable_drops"),() -> c.drops,v -> c.drops=v); num(tr("qiying.gear.xp_dropped"),() -> c.deathXp,v -> c.deathXp=v); num(tr("qiying.gear.weighted_rolls"),() -> c.lootRolls,v -> c.lootRolls=v);
        if (c.loot.size()<24) act("＋ "+tr("qiying.gear.add_drop"),() -> nav(() -> { c.loot.add(new NpcConfig.Loot()); loot=c.loot.size()-1; change(); }));
        for (int i=0;i<c.loot.size();i++) {
            int idx=i; var item=c.loot.get(i);
            act(tr("qiying.gear.edit_drop")+" · "+itemLabel(item.item)+" × "+item.count,() -> nav(() -> loot=idx));
        }
    }
    private void handItem(boolean left) {
        row("",(p,yy)->{
            int label=Math.min(101,p[1]/3);
            button(p[0],yy,label,18,left?tr("qiying.gear.offhand_pose"):tr("qiying.gear.main_hand_pose"),()->showHand(left))
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.gear.adjust_the_held_item_s_xyz"))));
            itemField(p[0]+label+3,yy,p[1]-label-3,left?tr("qiying.gear.offhand_item"):tr("qiying.gear.main_hand_item"),
                ()->left?c.off:c.main,value->{if(left)c.off=value;else c.main=value;},null,false,false);
        });
    }
    private void showHand(boolean secondary) {
        editingHands=true;offhand=secondary;
        handYaw=secondary?40:-40;
        handPitch=0;handZoom=1;
        relayout();
    }
    private void handEditor() {
        draggingHands=false;
        int top=y+37,bottom=height-32;
        formW=w-Math.clamp(w*2/5,96,Math.max(96,w-202));
        int left=x+8,inner=formW-14,half=(inner-4)/2;
        int step=Math.clamp((bottom-top-10)/7,19,26);
        addRenderableOnly((g,mx,my,t)->RpgUi.panel(g,x+3,top,formW-1,bottom-top));
        int row=top+5;
        for(int i=0;i<2;i++) {
            boolean secondary=i==1;
            button(left+i*(half+4),row,half,18,(offhand==secondary?"◆ ":"")+(secondary?tr("qiying.gear.offhand"):tr("qiying.gear.main_hand")),
                ()->showHand(secondary));
        }
        row+=step;
        itemField(left,row,inner,offhand?tr("qiying.gear.offhand_item"):tr("qiying.gear.main_hand_item"),()->offhand?c.off:c.main,
            value->{if(offhand)c.off=value;else c.main=value;},null,false,false);
        row+=step;
        int header=row+(step-9)/2;
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.center(g,tr("qiying.gear.offset_px"),left+half/2,header,GOLD);
            RpgUi.center(g,tr("qiying.gear.rotation"),left+half+4+half/2,header,GOLD);
        });
        var grip=c.handPose(offhand);
        float[] values={grip.x(),grip.y(),grip.z(),grip.rx(),grip.ry(),grip.rz()};
        for(int i=0;i<6;i++) handAxis(left+(i/3)*(half+4),row+(i%3+1)*step,half,values,i);
        row+=4*step;
        button(left,row,half,18,tr("qiying.gear.reset_hand"),()->{
            c.handPose(offhand,null);change();relayout();
        }).setTooltip(Tooltip.create(Component.literal(tr("qiying.gear.reset_only_this_hand_s_offset"))));
        button(left+half+4,row,half,18,tr("qiying.gear.front_view"),()->{handYaw=handPitch=0;handZoom=1;});
        if(bottom-row>=38) workspaceLabel(left,row+24,inner>=235?tr("qiying.gear.x_right_y_up_z_forward"):tr("qiying.gear.direction"));
        if(bottom-row>=54) workspaceLabel(left,row+40,tr("qiying.gear.shift_click_or_for_fine_adjustments"));
        handPreview(x+formW+5,x+w-2,top,bottom);
    }
    private void handAxis(int left,int top,int width,float[] values,int i) {
        boolean angle=i>=3;
        String axis="XYZ".substring(i%3,i%3+1);
        int limit=angle?NpcConfig.HandPose.ANGLE_LIMIT:NpcConfig.HandPose.OFFSET_LIMIT;
        int bw=width<110?14:18;
        int boxWidth=width-17-2*bw;
        workspaceLabel(left+1,top+5,axis);
        var box=workspaceField(left+14+bw,top,boxWidth,(angle?tr("qiying.gear.rotate"):tr("qiying.gear.offset"))+axis,()->handNumber(values[i]),s->{
            values[i]=s.isEmpty() || s.equals("-") || s.equals(".") || s.equals("-.") ? 0 : Float.parseFloat(s);
            c.handPose(offhand,new NpcConfig.HandPose(values[0],values[1],values[2],values[3],values[4],values[5]));
        },10);
        box.setFilter(s->s.matches("-?\\d{0,3}(\\.\\d{0,5})?") && (s.length()<=1 || s.equals("-.") || Math.abs(Float.parseFloat(s))<=limit));
        String hint=angle?tr("qiying.gear.rotation_degrees"):tr("qiying.gear.positive_direction", switch(i) { case 0->tr("qiying.gear.right"); case 1->tr("qiying.gear.up"); default->tr("qiying.gear.forward"); });
        box.setTooltip(Tooltip.create(Component.literal(tr("qiying.gear.axis", axis, hint, limit))));
        box.setTooltipDelay(java.time.Duration.ofMillis(850));
        for(int sign:new int[]{-1,1}) {
            int pos=sign<0?left+12:left+width-bw-1;
            button(pos,top,bw,18,sign<0?"-":"+",()->{
                float delta=angle?(hasShiftDown()?1:5):(hasShiftDown()?.1f:1);
                float value=Math.clamp(values[i]+sign*delta,-limit,limit);
                box.setValue(handNumber(value));
            }).setTooltip(Tooltip.create(Component.literal(angle?tr("qiying.gear.5_per_step_1_with_shift"):tr("qiying.gear.1_px_per_step_0_1"))));
        }
    }
    private static String handNumber(float value) {
        return new java.math.BigDecimal(Float.toString(value)).setScale(5,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
    private void handPreview(int l,int r,int top,int bottom) {
        var size=VisualAssets.size(c.visual());
        addRenderableOnly(new net.minecraft.client.gui.components.Renderable() {
            private NpcConfig.HandPose previous;
            private String item,name;
            @Override public void render(GuiGraphics g,int mx,int my,float t) {
                if(dummy==null) dummy=QiyingNpc.NPC.get().create(minecraft.level);
                if(dummy==null) return;
                String current=offhand?c.off:c.main;
                if(!current.equals(item) || !c.handPose(offhand).equals(previous)) {
                    previous=c.handPose(offhand);
                    item=current;
                    name=itemLabel(item);
                    dummy.preview(c);
                    dummy.previewAnimation="";
                }
                RpgUi.panel(g,l,top,r-l,bottom-top);
                RpgUi.center(g,font.plainSubstrByWidth(name,r-l-10),(l+r)/2,top+7,GOLD);
                int scale=(int)(handZoom*Math.min((r-l-12)/Math.max(1.95f,size.width()),(bottom-top-49)/Math.max(.5f,size.height())));
                g.pose().pushPose();
                g.pose().translate(0,0,200);
                dummy.yBodyRotO=dummy.yBodyRot=dummy.yHeadRot=dummy.yHeadRotO=180+handYaw;
                dummy.setYRot(180+handYaw);
                var tilt=com.mojang.math.Axis.XP.rotationDegrees(handPitch);
                g.enableScissor(l+2,top+18,r-2,bottom-17);
                InventoryScreen.renderEntityInInventory(g,(l+r)/2f,(top+bottom)/2f,Math.max(1,scale),
                    new org.joml.Vector3f(0,size.height()/2,0),com.mojang.math.Axis.ZP.rotationDegrees(180).mul(tilt),tilt,dummy);
                g.disableScissor();
                g.pose().popPose();
                RpgUi.center(g,r-l<116?tr("qiying.gear.drag_zoom"):tr("qiying.gear.drag_to_rotate_scroll_to_zoom"),(l+r)/2,bottom-13,RpgUi.MINT);
            }
        });
    }
    private boolean overHandPreview(double mx,double my) {
        return editingHands && picker.isEmpty() && confirm==null && mx>=x+formW+5 && mx<x+w-2 && my>=y+37 && my<height-32;
    }
    private String itemLabel(String value) {
        if(value.isBlank()) return tr("qiying.gear.not_selected");
        var stack=RewardItems.parse(minecraft.level.registryAccess(),value);
        if(stack.isEmpty()) return tr("qiying.gear.invalid_item");
        String name=stack.getHoverName().getString().replace('\n',' ').replace('\r',' ');
        return font.width(name)>176?font.plainSubstrByWidth(name,166)+"…":name;
    }

    private void workspacePanel(int px,int py,int pw,int ph,String title) {
        addRenderableOnly((g,mx,my,t) -> { RpgUi.panel(g,px,py,pw,ph); RpgUi.section(g,px,py,pw,title); });
    }
    private EditBox workspaceField(int px,int py,int pw,String label,Supplier<String> get,Consumer<String> set,int max) {
        var box=RpgUi.input(px,py,pw,18,label);
        box.setMaxLength(max); box.setValue(Objects.toString(get.get(),""));
        box.setResponder(value -> { if(renameDraft!=null) {set.accept(value);return;} if(!rebuilding) { set.accept(value); change(); } });
        addRenderableWidget(box); return box;
    }
    private void workspaceLabel(int px,int py,String text) {
        workspaceLabel(px,py,text,x+w-9-px);
    }
    private void workspaceLabel(int px,int py,String text,int max) {
        addRenderableOnly((g,mx,my,t) -> {
            RpgUi.fit(g,text,px,py,max,RpgUi.MUTED);
            if(font.width(text)>max && mx>=px && mx<px+max && my>=py-3 && my<py+12)
                setTooltipForNextRenderPass(Component.literal(text));
        });
    }
    private int fieldLabel(int px,int py,String text,int available) {
        int span=Math.min(font.width(text)+6,Math.max(12,available-32));
        workspaceLabel(px,py+5,text,span-4);
        return span;
    }
    private boolean dialogueSettings, showOptions;
    private int taskPart;
    private NpcConfig.Reward rewardEdit;
    private BackpackPicker backpack;
    private Consumer<String> itemSelection;
    private MultiLineEditBox longText;
    private int directoryWidth, optionX, listVisible, optionsVisible;
    private String renameDraft;
    private Runnable confirm;
    private String confirmMessage,confirmLabel;
    private boolean dirty;

    private void ask(String message,Runnable operation) {
        confirmLabel=tr("qiying.dialog.confirm");
        confirmMessage=message;confirm=operation;relayout();
    }
    private void askDelete(String message,Runnable operation) {
        confirmLabel=tr("qiying.dialog.confirm_delete");
        confirmMessage=message;confirm=operation;relayout();
    }
    private void confirmation() {
        int pw=Math.min(w-16,430),px=(width-pw)/2;
        var lines=font.split(Component.literal(confirmMessage),pw-18);
        int ph=Math.max(94,64+lines.size()*11),py=(height-ph)/2;
        workspacePanel(px,py,pw,ph,tr("qiying.dialog.please_confirm"));
        addRenderableOnly((g,mx,my,t)->{
            for(int i=0;i<lines.size();i++) g.drawString(font,lines.get(i),px+9,py+27+i*11,RpgUi.TEXT,false);
        });
        button(px+9,py+ph-28,pw/2-12,19,tr("qiying.dialog.cancel"),()->{confirm=null;relayout();});
        button(px+pw/2+3,py+ph-28,pw/2-12,19,confirmLabel,()->{var run=confirm;confirm=null;run.run();});
    }
    @Override public void onClose() {
        if(confirm!=null) {confirm=null;relayout();return;}
        if(renameDraft!=null) {renameDraft=null;relayout();return;}
        if(!picker.isEmpty()) {if(audioPicker() || multiOffer()!=null)status=dirty?tr("qiying.ui.unsaved"):"";resetPicker();relayout();return;}
        if(editingHands) {editingHands=draggingHands=false;dummy=null;relayout();return;}
        if(questDisplay || choosingType || editingStats || openingRules) {questDisplay=choosingType=editingStats=openingRules=false;page=0;relayout();return;}
        if(managingChapters) {managingChapters=false;relayout();return;}
        if(commands) { commands=false; relayout(); return; }
        if(condition!=null || goalEdit!=null || effects!=null) { condition=null;goalEdit=null;effects=null;page=0;relayout();return; }
        if(rewardEdit!=null) {rewardEdit=null;if(tab==3) effects=c.dialogue.get(node).options.get(opt);page=0;relayout();return;}
        if(dialogueSettings) {dialogueSettings=false;trade=-1;page=0;relayout();return;}
        if(dirty) ask(tr("qiying.dialog.discard"),super::onClose);
        else super.onClose();
    }
    private void renameScreen() {
        boolean task=tab==4;
        String old=task?c.quests.get(quest).id:c.dialogue.get(node).id;
        int px=x+8,py=height/2-58,pw=w-16;
        workspacePanel(px,py,pw,126,task?tr("qiying.dialog.change_quest_id"):tr("qiying.dialog.change_node_id"));
        workspaceField(px+10,py+28,pw-20,tr("qiying.dialog.new_id"),()->renameDraft,v->renameDraft=v,48);
        workspaceLabel(px+10,py+54,tr("qiying.dialog.use_lowercase_letters_numbers_dots_hyphens"));
        workspaceLabel(px+10,py+69,task?tr("qiying.dialog.updates_all_references_and_keeps_player"):tr("qiying.dialog.openings_and_choice_links_update_automatically"));
        button(px+10,py+96,pw/2-13,19,tr("qiying.dialog.cancel"),()->{renameDraft=null;relayout();});
        button(px+pw/2+3,py+96,pw/2-13,19,tr("qiying.dialog.apply_id"),()->{
            String error=NpcEdits.rename(c,task,old,renameDraft.trim());
            if(!error.isEmpty()) {status=error;return;}
            renameDraft=null;change();relayout();
        });
    }
    private void prose(int px,int py,int pw,int ph,String label,String value,int max,Consumer<String> set) {

        longText=RpgUi.prose(px,py,pw-7,ph,label);
        longText.setCharacterLimit(max);
        longText.setValue(value);
        longText.setValueListener(v->{set.accept(v);change();});
        addRenderableWidget(longText);
    }
    private String chapterName(String id) {
        if(id.equals(QuestCatalog.ALL)) return tr("qiying.chapter.all_chapters");
        for(var ch:chapters) if(ch.id.equals(id)) return ch.title;
        return tr("qiying.chapter.unassigned");
    }
    private void showChapter(String id) {
        chapterFilter=id;
        questScroll=taskPart=goalScroll=0;
        quest=-1;
        managingChapters=false;
        resetPicker();relayout();
    }
    private void moveChapter(int delta) {
        Collections.swap(chapters,chapterIndex,chapterIndex+delta);
        chapterIndex+=delta;chapterScroll=chapterIndex;
        change();relayout();
    }
    private void chapterWorkspace() {
        int top=y+39,bottom=height-33;
        directoryWidth=Math.clamp(w/4,96,176);
        int left=x+6,bw=directoryWidth-12,right=x+directoryWidth+5,pw=x+w-right;
        workspacePanel(x,top,directoryWidth,bottom-top,tr("qiying.chapter.chapter")+"  "+chapters.size());
        button(left,top+24,bw,18,"＋ "+tr("qiying.chapter.new_chapter"),()->{
            var ch=new QuestCatalog.Chapter();
            int next=chapters.size()+1;
            var used=new HashSet<String>();
            chapters.forEach(group->used.add(group.title));
            while(used.contains(tr("qiying.chapter.number", next))) next++;
            ch.title=tr("qiying.chapter.number", next);
            chapters.add(ch);chapterIndex=chapterScroll=chapters.size()-1;
            change();relayout();
        }).active=chapters.size()<QuestCatalog.MAX_CHAPTERS;
        int per=Math.max(1,(bottom-top-70)/21);
        chapterScroll=Math.clamp(chapterScroll,0,Math.max(0,chapters.size()-per));
        for(int i=chapterScroll;i<Math.min(chapters.size(),chapterScroll+per);i++) {
            int index=i;
            button(left,top+46+21*(i-chapterScroll),bw,18,(i==chapterIndex?"◆ ":"")+chapters.get(i).title,()->{chapterIndex=index;relayout();});
        }
        button(left,bottom-24,bw/2-1,18,"↑",()->{chapterScroll-=per;relayout();}).active=chapterScroll>0;
        button(left+bw/2+1,bottom-24,bw/2-1,18,"↓",()->{chapterScroll+=per;relayout();}).active=chapterScroll+per<chapters.size();
        workspacePanel(right,top,pw,bottom-top,bottom-top>=156?tr("qiying.chapter.chapters"):"");
        int l=right+7,b=pw-14,half=(b-3)/2;
        button(l+b-68,top+2,68,16,tr("qiying.chapter.back_to_quests"),this::onClose);
        if(chapters.isEmpty()) {
            workspaceLabel(l,top+34,tr("qiying.chapter.empty"));
            workspaceLabel(l,top+51,tr("qiying.chapter.no_prerequisite_allows_free_access"));
            return;
        }
        var ch=chapters.get(chapterIndex);
        workspaceLabel(l,top+30,tr("qiying.chapter.name"));
        workspaceField(l+27,top+24,b-27,tr("qiying.chapter.chapter_name"),()->ch.title,v->ch.title=v,48);
        button(l,top+46,b,18,ch.prerequisite.isEmpty()?tr("qiying.chapter.prerequisite_none_open"):tr("qiying.chapter.prerequisite")+" · "+chapterName(ch.prerequisite),()->pick("prerequisite"))
            .setTooltip(Tooltip.create(Component.literal(tr("qiying.chapter.prerequisite_help"))));
        button(l,top+68,half,18,tr("qiying.chapter.up"),()->moveChapter(-1)).active=chapterIndex>0;
        button(l+half+3,top+68,half,18,tr("qiying.chapter.down"),()->moveChapter(1)).active=chapterIndex+1<chapters.size();
        long count=c.quests.stream().filter(q->q.chapter.equals(ch.id)).count();
        button(l,top+90,b,18,tr("qiying.chapter.view_chapter_quests")+" · "+count+"  ›",()->showChapter(ch.id));
        if(bottom-top>=156) button(l,top+111,b,18,tr("qiying.chapter.chapter_completion_banner")+" · "+(ch.plaque?tr("qiying.ui.on"):tr("qiying.disguise.off")),()->{ch.plaque=!ch.plaque;change();relayout();});
        else button(l,top+2,b-71,16,tr("qiying.chapter.completion_banner")+" · "+(ch.plaque?tr("qiying.ui.on"):tr("qiying.disguise.off")),()->{ch.plaque=!ch.plaque;change();relayout();});
        button(l,bottom-24,half,18,tr("qiying.chapter.all_quests"),()->showChapter(QuestCatalog.ALL));
        button(l+half+3,bottom-24,half,18,tr("qiying.chapter.delete_chapter"),()->{
            if(chapters.stream().anyMatch(it->it.prerequisite.equals(ch.id))) {status=tr("qiying.chapter.remove_this_chapter_as_a_prerequisite");return;}
            askDelete(tr("qiying.chapter.remove", ch.title, count),()->{
                chapters.remove(ch);chapterIndex=Math.max(0,chapterIndex-1);
                for(var q:c.quests) if(q.chapter.equals(ch.id)) q.chapter="";
                if(chapterFilter.equals(ch.id)) chapterFilter=QuestCatalog.ALL;
                change();relayout();
            });
        });
    }
    private void directory(boolean task,int top,int bottom) {
        directoryWidth=Math.clamp(w/4,96,176);
        int dw=directoryWidth, left=x+6, bw=dw-12;
        var indices=new ArrayList<Integer>();
        if(task) {
            for(int i=0;i<c.quests.size();i++) if(chapterFilter.equals(QuestCatalog.ALL) || c.quests.get(i).chapter.equals(chapterFilter)) indices.add(i);
            if(!indices.contains(quest)) {quest=indices.isEmpty()?-1:indices.getFirst();taskPart=goalScroll=0;}
        }
        int size=task?indices.size():c.dialogue.size();
        workspacePanel(x,top,dw,bottom-top,task?"":tr("qiying.dialogue.node")+"  "+size+"/24");
        if(task) button(left,top+2,bw,17,chapterName(chapterFilter)+" ▾",()->pick("chapterFilter"));
        button(left,top+24,bw,18,task?"＋ "+tr("qiying.dialogue.new_quest"):"＋ "+tr("qiying.dialogue.new_node"),()->{
            if(task) {
                var q=new NpcConfig.Quest();q.title=tr("qiying.default.quest_title");
                q.id=uniqueKey("quest",s->c.quest(s)!=null);
                if(!chapterFilter.equals(QuestCatalog.ALL)) q.chapter=chapterFilter;
                c.quests.add(q);quest=c.quests.size()-1;taskPart=goalScroll=0;questScroll=size;
            } else {
                var n=new NpcConfig.Node();
                n.id=uniqueKey("scene",s->c.node(s)!=null);
                if(c.dialogue.isEmpty()) c.opening=n.id;
                c.dialogue.add(n);node=size;nodeScroll=size;opt=-1;optionScroll=0;showOptions=false;
            }
            change();relayout();
        }).active=task || size<24;
        int end=bottom-27;
        listVisible=Math.max(1,(end-top-46)/21);
        boolean scroll=size>listVisible;
        if(scroll) listVisible=Math.max(1,(end-top-66)/21);
        int first=Math.clamp(task?questScroll:nodeScroll,0,Math.max(0,size-listVisible));
        if(task) questScroll=first; else nodeScroll=first;
        for(int i=first;i<Math.min(size,first+listVisible);i++) {
            int idx=task?indices.get(i):i;
            String name=task?c.quests.get(idx).title:c.dialogue.get(i).text;
            String id=task?c.quests.get(idx).id:c.dialogue.get(i).id;
            String marker=(!task && id.equals(c.opening))?"★ ":"";
            String label=name.replace('\n',' ').strip();
            String text=marker+(label.isEmpty()?id:label);
            var entry=button(left,top+46+(i-first)*21,bw,18,((task?quest:node)==idx?"◆ ":"")+text,()->{
                if(task) {quest=idx;taskPart=0;goalScroll=0;}
                else {node=idx;opt=-1;optionScroll=0;showOptions=false;}
                relayout();
            });
            entry.setTooltip(Tooltip.create(Component.literal((task?chapterName(c.quests.get(idx).chapter)+" · ":"")+id+" · "+text)));
        }
        if(scroll) {
            button(left,end-19,bw/2-1,17,"↑",()->scrollDirectory(-listVisible)).active=first>0;
            button(left+bw/2+1,end-19,bw/2-1,17,"↓",()->scrollDirectory(listVisible)).active=first+listVisible<size;
        }
        if(task) button(left,bottom-24,bw,18,tr("qiying.chapter.chapters"),()->{
            String id=quest<0?chapterFilter:c.quests.get(quest).chapter;
            for(int i=0;i<chapters.size();i++) if(chapters.get(i).id.equals(id)) chapterScroll=chapterIndex=i;
            managingChapters=true;relayout();
        });
        else button(left,bottom-24,bw,18,tr("qiying.dialogue.ending_trade"),()->nav(()->dialogueSettings=true));
    }
    private void scrollDirectory(int amount) {
        if(tab==4) questScroll+=amount; else nodeScroll+=amount;
        relayout();
    }
    private String openingName(String id) {
        var n=c.node(id);
        return n==null?tr("qiying.dialogue.use_existing_opening"):n.id+" · "+n.text.replace('\n',' ');
    }
    private void openingForm() {
        act(tr("qiying.dialogue.default_opening")+" · "+openingName(c.opening),()->pick("opening"));
        var q=c.quest(c.openingQuest);
        act(tr("qiying.dialogue.quest_openings")+" · "+(q==null?tr("qiying.dialogue.select_quest"):q.title),()->pick("openingTask"));
        if(q==null) {info(tr("qiying.dialogue.pick_a_quest_and_set_the")+" ");return;}
        act(tr("qiying.dialogue.not_accepted")+" · "+openingName(c.openingNew),()->pick("introNew"));
        act(tr("qiying.dialogue.active_incl_ready")+" · "+openingName(c.openingActive),()->pick("introActive"));
        act(tr("qiying.dialogue.completed")+" · "+openingName(c.openingDone),()->pick("introDone"));
        info(tr("qiying.dialogue.node_conditions_still_apply_missing_or"));
        act(tr("qiying.dialogue.clear_quest_openings"),()->askDelete(tr("qiying.dialogue.clear_all_three_openings_dialogue_nodes"),()->{c.clearOpeningQuest();change();relayout();}));
    }
    private void dialogueWorkspace() {
        int top=y+39,bottom=height-33;
        directory(false,top,bottom);
        if(c.dialogue.isEmpty()) {
            workspaceLabel(x+directoryWidth+12,top+32,tr("qiying.dialogue.click_new_node_to_start_writing"));
            workspaceLabel(x+directoryWidth+12,top+48,tr("qiying.dialogue.no_dialogue_means_no_empty_hand"));
            return;
        }
        if(node<0 || node>=c.dialogue.size()) node=Math.max(0,c.dialogue.indexOf(c.node(c.opening)));
        var n=c.dialogue.get(node);
        boolean wide=w>=542;
        int cx=x+directoryWidth+5, remaining=x+w-cx;
        int cw=wide?remaining-Math.min(230,remaining/2)-5:remaining;
        optionX=wide?cx+cw+5:cx;
        if(wide || !showOptions) {
            String nodeTitle=tr("qiying.dialogue.dialogue_p_player");
            if(font.width(nodeTitle)>cw-108) nodeTitle=tr("qiying.dialogue.dialogue_text");
            if(font.width(nodeTitle)>cw-108) nodeTitle=tr("qiying.dialogue.text");
            workspacePanel(cx,top,cw,bottom-top,nodeTitle);
            button(cx+cw-94,top+3,88,16,c.facePlayer?"◆ "+tr("qiying.dialogue.face_player"):tr("qiying.dialogue.keep_facing"),()->{c.facePlayer=!c.facePlayer;change();relayout();})
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.dialogue.face_the_player_during_all_dialogue"))));
            int l=cx+7,b=cw-14,half=(b-3)/2;
            button(l,top+24,half,18,tr("qiying.dialogue.id")+" · "+n.id,()->{renameDraft=n.id;relayout();});
            button(l+half+3,top+24,b-half-3,18,c.openingQuest.isEmpty()?tr("qiying.dialogue.openings")+" ›":"◆ "+tr("qiying.dialogue.openings")+" ›",()->nav(()->openingRules=true))
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.dialogue.opening_help"))));
            int controls=bottom-67;
            prose(l,top+46,b,controls-top-61,tr("qiying.dialogue.add_text_or_choices_empty_nodes"),n.text,420,n::editText);
            button(l,controls,half,18,tr("qiying.dialogue.action")+" · "+display(n.motion),()->pick("nodeMotion"));
            button(l+half+3,controls,b-half-3,18,(n.leave?"◆ ":"")+tr("qiying.dialogue.allow_exit"),()->{n.leave=!n.leave;change();relayout();});
            button(l,controls+21,half,18,n.sound.isBlank()?tr("qiying.dialogue.sound"):"◆ "+tr("qiying.dialogue.sound")+" · "+LocalPack.label(n.sound,n.sound),()->pick("nodeSound"));
            button(l+half+3,controls+21,b-half-3,18,gateLabel(n),()->editConditions(n));
            button(l,controls+42,half,18,tr("qiying.dialogue.delete_node"),()->askDelete(tr("qiying.dialogue.remove_node"),()->{
                NpcEdits.deleteNode(c,n);node=-1;opt=-1;showOptions=false;change();relayout();
            }));
            if(!wide) button(l+half+3,controls+42,b-half-3,18,tr("qiying.dialogue.choices")+" "+n.options.size()+" ›",()->{showOptions=true;relayout();});
            else button(l+half+3,controls+42,b-half-3,18,n.id.equals(c.opening)?"◆ "+tr("qiying.dialogue.default_opening"):tr("qiying.dialogue.set_as_opening"),()->{c.opening=n.id;change();relayout();});
        }
        if(wide || showOptions) options(n,top,bottom,wide);
    }
    private NpcConfig.Quest delivery(NpcConfig.Option o) {
        for(var q:c.quests) if(q.recipient.equals(profile.toString()) && q.option.equals(o.id)) return q;
        return null;
    }
    private void options(NpcConfig.Node n,int top,int bottom,boolean wide) {
        int l=optionX+7, b=x+w-optionX-14, half=(b-3)/2;
        workspacePanel(optionX,top,b+14,bottom-top,opt<0?tr("qiying.dialogue.choices")+"  "+n.options.size()+"/8":tr("qiying.dialogue.choice_details"));
        if(opt<0 || opt>=n.options.size()) {
            button(l,top+24,wide?b:half,18,"＋ "+tr("qiying.dialogue.new_choice"),()->{
                var choice=new NpcConfig.Option();choice.label=tr("qiying.default.continue");
                n.options.add(choice);opt=n.options.size()-1;optionScroll=opt;change();relayout();
            }).active=n.options.size()<8;
            if(!wide) button(l+half+3,top+24,b-half-3,18,"‹ "+tr("qiying.dialogue.text"),()->{showOptions=false;relayout();});
            optionsVisible=Math.max(1,(bottom-top-51)/21);
            boolean scroll=n.options.size()>optionsVisible;
            if(scroll) optionsVisible=Math.max(1,(bottom-top-72)/21);
            optionScroll=Math.clamp(optionScroll,0,Math.max(0,n.options.size()-optionsVisible));
            for(int i=optionScroll;i<Math.min(n.options.size(),optionScroll+optionsVisible);i++) {
                int idx=i;var o=n.options.get(i);
                String tag=delivery(o)!=null?tr("qiying.dialogue.turn_in")+" · ":switch(o.action){case "ACCEPT"->tr("qiying.dialogue.accept")+" · ";case "COMPLETE"->tr("qiying.dialogue.turn_in")+" · ";default->o.trade?tr("qiying.dialogue.trade")+" · ":"";};
                String caption=(o.label.startsWith(tag)?o.label:tag+o.label);
                var entry=button(l,top+46+(i-optionScroll)*21,b,18,caption,()->{opt=idx;relayout();});
                if(o.conditionCount()>0) entry.setTooltip(Tooltip.create(Component.literal(caption+"  ·  "+conditionSummary(o))));
            }
            if(scroll) {
                button(l,bottom-24,half,18,"↑",()->{optionScroll-=optionsVisible;relayout();}).active=optionScroll>0;
                button(l+half+3,bottom-24,half,18,"↓",()->{optionScroll+=optionsVisible;relayout();}).active=optionScroll+optionsVisible<n.options.size();
            }
            return;
        }
        var o=n.options.get(opt);
        button(l,top+24,half,18,"‹ "+tr("qiying.dialogue.back_to_list"),()->{opt=-1;relayout();});
        button(l+half+3,top+24,half,18,tr("qiying.dialogue.delete_choice"),()->askDelete(tr("qiying.dialogue.delete_this_choice_and_its_rewards"),()->{
            n.options.remove(opt);opt=-1;change();relayout();
        }));
        workspaceField(l,top+46,b,tr("qiying.dialogue.choice_text"),()->o.label,v->o.label=v,72).setHint(Component.literal(tr("qiying.dialogue.choice_text_p_shows_the_player")));
        button(l,top+68,half,18,o.next.isBlank()?tr("qiying.dialogue.end_dialogue"):tr("qiying.dialogue.go_to")+" · "+(c.node(o.next)==null?o.next:c.node(o.next).text),()->pick("next"));
        button(l+half+3,top+68,half,18,tr("qiying.dialogue.action")+" · "+display(o.motion),()->pick("optionMotion"));
        var handIn=delivery(o);
        if(handIn!=null) {
            button(l,top+90,b,18,tr("qiying.dialogue.turn_in_link")+" · "+handIn.title+" ›",()->nav(()->{
                tab=4;chapterFilter=QuestCatalog.ALL;quest=c.quests.indexOf(handIn);questScroll=quest;taskPart=3;
            })).setTooltip(Tooltip.create(Component.literal(tr("qiying.dialogue.linked_to_a_global_quest_shown"))));
        } else {
            var ids=o.taskIds();
            button(l,top+90,half,18,tr("qiying.dialogue.quest")+" · "+switch(o.action){case "ACCEPT"->tr("qiying.dialogue.accept");case "COMPLETE"->tr("qiying.dialogue.turn_in");default->tr("qiying.motion.none");},()->{
                Runnable cycle=()->{
                    o.action=switch(o.action){case "NONE"->"ACCEPT";case "ACCEPT"->"COMPLETE";default->"NONE";};
                    o.bindTasks(o.action.equals("NONE")?List.of():ids);
                    change();relayout();
                };
                if(ids.size()>1) ask(tr("qiying.dialogue.confirm_single"),cycle);
                else cycle.run();
            });
            var bound=c.quest(o.quest);
            boolean offer=o.action.equals("ACCEPT");
            String caption=ids.size()>1?tr("qiying.dialogue.selected")+" "+ids.size()+" "+tr("qiying.ai.entries"):bound==null?tr("qiying.dialogue.select_quest"):bound.title;
            var binding=button(l+half+3,top+90,half,18,offer?caption+" · "+tr("qiying.dialogue.multiple"):caption,()->pick("bindQuest"));
            binding.active=!o.action.equals("NONE");
            if(offer) binding.setTooltip(Tooltip.create(Component.literal(tr("qiying.dialogue.multi_help")
                +String.join("",ids.stream().map(id->"\n• "+(c.quest(id)==null?id:c.quest(id).title)).toList()))));
        }
        button(l,top+112,half,18,(o.trade?"◆ ":"")+tr("qiying.dialogue.open_trades"),()->{o.trade=!o.trade;change();relayout();});
        button(l+half+3,top+112,half,18,tr("qiying.dialogue.rewards_effects")+" ›",()->nav(()->effects=o));
        button(l,top+133,half,18,o.sound.isBlank()?tr("qiying.dialogue.sound"):"◆ "+tr("qiying.dialogue.sound")+" · "+LocalPack.label(o.sound,o.sound),()->pick("optionSound"));
        button(l+half+3,top+133,half,18,gateLabel(o),()->editConditions(o));
    }
    private static final int[] COLORS={0xffc451,0xff8766,0xf97095,0xcf94ff,0x78d8ff,0x79e7d4,0x98df92,0xffffff};
    private void displayForm() {
        var q=c.quests.get(quest);
        int tint=q.marker>=0?q.marker:categories.getOrDefault(q.category,COLORS[0]);
        row("",(p,yy)->{
            addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,p[0]+8,yy+9,tint));
            button(p[0]+18,yy,p[1]-18,18,tr("qiying.quest.category")+" · "+(NpcLabels.category(q.category))+"    ▾",()->pick("category"));
        });
        row("",(p,yy)->{
            var name=RpgUi.input(p[0],yy,p[1]-91,18,tr("qiying.quest.new_category"));name.setMaxLength(32);name.setValue(categoryDraft);
            name.setHint(Component.literal(tr("qiying.quest.category_name")));name.setResponder(v->categoryDraft=v);addRenderableWidget(name);
            button(p[0]+p[1]-88,yy,88,18,"＋ "+tr("qiying.quest.create_use"),()->{
                String title=categoryDraft.strip();
                if(title.isEmpty() || title.equals(QuestCatalog.UNCATEGORIZED) || title.equals(tr("qiying.quest.uncategorized"))
                    || categories.containsKey(title) || categories.keySet().stream().anyMatch(id->NpcLabels.category(id).equals(title))) {
                    status=tr("qiying.quest.enter_a_unique_category_name");return;
                }
                if(categories.size()>=128) {status=tr("qiying.quest.category_limit_reached");return;}
                categories.put(title,tint);q.category=title;q.marker=-1;categoryDraft="";change();relayout();
            });
        });
        row(tr("qiying.quest.marker_color"),(p,yy)->{
            for(int i=0;i<COLORS.length;i++) {
                int col=COLORS[i],bw=p[1]/COLORS.length,xx=p[0]+i*bw;
                button(xx,yy,bw-2,18,tint==col?"◆ ":"",()->{q.marker=col;change();relayout();});
                addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,xx+bw/2-1,yy+9,col));
            }
        });
        row("",(p,yy)->{
            int l=p[0],bw=p[1]/3;
            button(l,yy,bw-2,18,tr("qiying.quest.use_category_color"),()->{q.marker=-1;change();relayout();});
            button(l+bw,yy,bw-2,18,tr("qiying.quest.set_category_color"),()->{
                categories.put(q.category,tint);q.marker=-1;change();relayout();
            }).active=!q.category.isEmpty();
            button(l+2*bw,yy,bw,18,tr("qiying.quest.delete_category"),()->askDelete(tr("qiying.quest.confirm_category", NpcLabels.category(q.category)),()->{
                String old=q.category;categories.remove(old);
                for(var task:c.quests) if(task.category.equals(old)) task.category="";
                change();relayout();
            })).active=!q.category.isEmpty();
        });
        flag(tr("qiying.quest.acceptance_banner"),()->q.startPlaque,v->q.startPlaque=v);
        flag(tr("qiying.chapter.completion_banner"),()->q.finishPlaque,v->q.finishPlaque=v);
        info(tr("qiying.quest.color_affects_only_the_tracking_diamond"));
    }
    private void questWorkspace() {
        int top=y+39,bottom=height-33;
        directory(true,top,bottom);
        int rx=x+directoryWidth+5, dw=x+w-rx, l=rx+7, b=dw-14, half=(b-3)/2;
        workspacePanel(rx,top,dw,bottom-top,tr("qiying.quest.quest_details"));
        if(quest<0) {
            workspaceLabel(l,top+35,tr("qiying.quest.click_new_quest_to_begin"));
            return;
        }
        var q=c.quests.get(quest);
        int chapterOffset=Math.min(b-66,font.width(tr("qiying.quest.quest_details"))+10);
        button(l+chapterOffset,top+2,b-chapterOffset,17,tr("qiying.chapter.chapter")+" · "+chapterName(q.chapter),()->pick("chapter"))
            .setTooltip(Tooltip.create(Component.literal(tr("qiying.quest.move_to_another_chapter_and_keep"))));
        String[] sections={tr("qiying.quest.details"),tr("qiying.quest.goals"),tr("qiying.quest.rewards"),tr("qiying.quest.links"),tr("qiying.quest.display")};
        for(int i=0;i<sections.length;i++) {
            int index=i;
            button(l+b*i/5,top+24,b*(i+1)/5-b*i/5-2,18,(taskPart==i?"◆ ":"")+sections[i],()->{
                if(index==4) {categoryDraft="";nav(()->questDisplay=true);} else {taskPart=index;relayout();}
            });
        }
        int row=top+46;
        if(taskPart==0) {
            workspaceLabel(l,row+5,tr("qiying.quest.title"));
            workspaceField(l+28,row,b-28,tr("qiying.quest.quest_title"),()->q.title,v->q.title=v,64);
            prose(l,row+22,b,bottom-row-64,tr("qiying.quest.quest_description"),q.description,320,v->q.description=v);
            button(l,bottom-24,half,18,tr("qiying.dialogue.id")+" · "+q.id,()->{renameDraft=q.id;relayout();});
            button(l+half+3,bottom-24,half,18,tr("qiying.quest.delete_quest"),()->askDelete(tr("qiying.quest.remove", q.title, q.id),()->{
                NpcEdits.deleteQuest(c,q);quest=Math.min(quest,c.quests.size()-1);change();relayout();
            }));
        } else if(taskPart==1) {
            int per=Math.max(1,(bottom-row-26)/21);
            goalScroll=Math.clamp(goalScroll,0,Math.max(0,q.goals.size()-per));
            button(l,row,b-55,18,"＋ "+tr("qiying.quest.add_goal")+"  "+q.goals.size()+"/12",()->{
                var g=new NpcConfig.Goal(); q.goals.add(g); goalScroll=q.goals.size()-1;
                change();nav(()->goalEdit=g);
            }).active=q.goals.size()<12;
            button(l+b-52,row,24,18,"↑",()->{goalScroll-=per;relayout();}).active=goalScroll>0;
            button(l+b-25,row,24,18,"↓",()->{goalScroll+=per;relayout();}).active=goalScroll+per<q.goals.size();
            for(int i=goalScroll;i<Math.min(q.goals.size(),goalScroll+per);i++) {
                var g=q.goals.get(i);
                button(l,row+22+(i-goalScroll)*21,b,18,NpcLabels.goal(g,npcNames)+(g.count>1?" ×"+g.count:""),()->nav(()->goalEdit=g));
            }
            if(q.goals.isEmpty()) workspaceLabel(l,row+30,tr("qiying.quest.no_goals_means_immediate_turn_in"));
        } else if(taskPart==3) {
            boolean directed=!q.recipient.isEmpty();
            button(l,row,half,18,directed?tr("qiying.quest.selected_npc_only"):q.npcOnly?tr("qiying.quest.dialogue_only"):tr("qiying.quest.journal_allowed"),()->{
                if(directed) {q.recipient="";q.option="";} else q.npcOnly=!q.npcOnly;
                change();relayout();
            }).setTooltip(Tooltip.create(Component.literal(directed?tr("qiying.quest.clear_designated_recipient"):tr("qiying.quest.toggle_quest_journal_turn_in"))));
            button(l+half+3,row,b-half-3,18,tr("qiying.quest.turn_in_to")+" · "+(directed?npcNames.getOrDefault(q.recipient,q.recipient):tr("qiying.quest.select_npc")),()->request("recipient","TALK"));
            button(l,row+22,b,18,q.option.isEmpty()?tr("qiying.quest.pick_a_choice_defaults_to_this"):tr("qiying.quest.turn_in_choice")+" · "+npcNames.getOrDefault(q.option,q.option),()->{
                if(q.recipient.equals(profile.toString())) {pick("handover");targets("options",QuestCatalog.options(c,q.id));}
                else request("handover","options:"+q.recipient+":"+q.progressKey);
            }).active=directed;
            var next=c.quest(q.followUp);
            int repeatWidth=Math.min(b/2,98);
            button(l,row+44,b-repeatWidth-3,18,tr("qiying.quest.next")+" · "+(next==null?tr("qiying.motion.none"):next.title)+"  ›",()->pick("followUp"))
                .setTooltip(Tooltip.create(Component.literal(tr("qiying.quest.follow_up_help"))));
            button(l+b-repeatWidth,row+44,repeatWidth,18,(q.repeatable?"◆ ":"")+tr("qiying.quest.repeatable"),()->{
                q.repeatable=!q.repeatable;change();relayout();
            }).setTooltip(Tooltip.create(Component.literal(tr("qiying.quest.repeat_help"))));
            button(l,row+66,b,18,directed?tr("qiying.quest.add_accept_choice_here")+" ›":tr("qiying.quest.add_accept_and_turn_in_choices")+" ›",()->link("linkQuest"));
            button(l,row+88,b,18,tr("qiying.quest.add_hunt_and_trade_example")+" ›",()->ask(
                tr("qiying.quest.hunt_help"),()->link("hunt"))).active=!directed;
            if(bottom>row+125) workspaceLabel(l,row+112,directed?tr("qiying.quest.this_choice_appears_only_when_ready"):tr("qiying.quest.all_goals_are_required"));
        } else {
            var reward=q.reward;
            var items=button(l+b-77,row-1,77,16,tr("qiying.reward.item_rewards")+" · "+reward.itemCount(),()->nav(()->rewardEdit=reward));
            items.setTooltip(Tooltip.create(Component.literal(tr("qiying.reward.manage_all_reward_items_only_the"))));
            itemField(l,row+17,b,tr("qiying.reward.reward_item"),()->reward.item,v->{
                reward.item=v;
                items.setMessage(Component.literal(tr("qiying.reward.item_rewards")+" · "+reward.itemCount()));
            },n->reward.count=n,true,true);
            number(l,row+38,half,tr("qiying.gear.count"),()->q.reward.count,v->q.reward.count=v,1,64);
            number(l+half+3,row+38,half,tr("qiying.reward.xp"),()->q.reward.xp,v->q.reward.xp=v,0,5000);
            number(l,row+59,half,tr("qiying.reward.npc_favor"),()->q.reward.npcFavor,v->q.reward.npcFavor=v,-1000,1000);
            number(l+half+3,row+59,half,tr("qiying.reward.faction_favor"),()->q.reward.factionFavor,v->q.reward.factionFavor=v,-1000,1000);
            int advance=fieldLabel(l,row+80,tr("qiying.reward.advancement"),b);
            workspaceField(l+advance,row+80,b-advance,tr("qiying.reward.advancement_id"),()->q.reward.advancement,v->q.reward.advancement=v,220);
            button(l,row+100,b,Math.clamp(bottom-row-101,13,18),tr("qiying.reward.on_completion")+" · "+commandLabel(q.console,q.commands),()->{commands=true;relayout();});
        }
    }
    private void link(String kind) {
        if(c.dialogue.isEmpty()) {status=tr("qiying.reward.create_a_dialogue_node_first");relayout();return;}
        pick(kind);
    }
    private int gateIndex;
    private boolean addingGate;
    private void editConditions(NpcConfig.Line line) {
        nav(()->{condition=line;gateIndex=0;});
    }
    private String gateLabel(NpcConfig.Line line) {
        int n=line.conditionCount();
        if(n==0) return tr("qiying.condition.conditions");
        if(n>1) return "◆ "+n+" "+tr("qiying.ai.entries")+" · "+(Boolean.TRUE.equals(line.anyQuest)?tr("qiying.condition.or"):tr("qiying.condition.and"));
        if(line.personalFavor!=null) return "◆ "+tr("qiying.reward.npc_favor")+favorLabel(line.personalFavor);
        if(line.factionFavor!=null) return "◆ "+tr("qiying.reward.faction_favor")+favorLabel(line.factionFavor);
        return "◆ "+tr(NpcConfig.Gate.LABELS[line.mask()]);
    }
    private String favorLabel(NpcConfig.FavorGate gate) {
        return gate.comparison.symbol+gate.value;
    }
    private String conditionSummary(NpcConfig.Line line) {
        var labels=new ArrayList<String>();
        if(line.personalFavor!=null) labels.add(tr("qiying.reward.npc_favor")+favorLabel(line.personalFavor));
        if(line.factionFavor!=null) labels.add(tr("qiying.reward.faction_favor")+favorLabel(line.factionFavor));
        for(int i=0;i<line.questCount();i++) {
            var g=line.condition(i);
            labels.add(g.gate+" · "+tr(NpcConfig.Gate.LABELS[g.mask()]));
        }
        return String.join(Boolean.TRUE.equals(line.anyQuest)?" "+tr("qiying.condition.or")+" ":" "+tr("qiying.condition.and")+" ",labels);
    }
    private void setMask(int mask) {
        condition.condition(gateIndex).when=NpcConfig.Gate.MASKS[mask];
        change();relayout();
    }
    private void toggleFavor(boolean personal) {
        var line=condition;
        if(personal) line.personalFavor=line.personalFavor==null?new NpcConfig.FavorGate():null;
        else line.factionFavor=line.factionFavor==null?new NpcConfig.FavorGate():null;
        line.syncConditions();
        change();page=0;relayout();
    }
    private void favorRow(String label,NpcConfig.FavorGate gate) {
        if(gate==null) return;
        row(label,(p,yy)->{
            int w=Math.min(106,p[1]/2);
            button(p[0],yy,w,19,gate.comparison.symbol+"  ›",()->{
                var modes=NpcConfig.Comparison.values();
                gate.comparison=modes[(gate.comparison.ordinal()+1)%modes.length];
                change();relayout();
            }).setTooltip(Tooltip.create(Component.literal(tr("qiying.condition.compare_help"))));
            var box=workspaceField(p[0]+w+4,yy,p[1]-w-4,label,()->Integer.toString(gate.value),v->{
                gate.value=v.isEmpty() || v.equals("-")?0:Integer.parseInt(v);
            },7);
            box.setFilter(v->v.isEmpty() || v.equals("-") || v.matches("-?[0-9]{1,6}") && Math.abs(Integer.parseInt(v))<=100000);
            box.setHint(Component.literal("0"));
            box.setTooltip(Tooltip.create(Component.literal(tr("qiying.condition.favor_threshold_100000_to_100000_default"))));
        });
    }
    private void conditionForm() {
        var line=condition;
        int count=line.questCount(), total=line.conditionCount();
        row("",(p,yy)->{
            int l=p[0], b=p[1]/3;
            button(l,yy,b-2,19,(line.personalFavor==null?"＋ ":"◆ ")+tr("qiying.reward.npc_favor"),()->toggleFavor(true));
            button(l+b,yy,b-2,19,(line.factionFavor==null?"＋ ":"◆ ")+tr("qiying.reward.faction_favor"),()->toggleFavor(false));
            var add=button(l+2*b,yy,b,19,"＋ "+tr("qiying.condition.add_condition"),()->{addingGate=true;pick("gate");});
            add.active=count<24 && count<c.quests.size();
            if(!add.active) add.setTooltip(Tooltip.create(Component.literal(count==0?tr("qiying.condition.favor_works_alone_create_a_quest"):tr("qiying.condition.all_quests_added"))));
        });
        if(total==0) {
            info(tr("qiying.condition.no_conditions_favor_can_be_used"));
            info(tr("qiying.condition.example_show_trade_at_npc_favor"));
            return;
        }
        row("",(p,yy)->{
            int l=p[0], b=p[1]/(line instanceof NpcConfig.Node?3:2);
            boolean any=Boolean.TRUE.equals(line.anyQuest);
            button(l,yy,b-2,19,any?tr("qiying.condition.or_any"):tr("qiying.condition.and_all"),()->{line.anyQuest=!any;change();relayout();}).active=total>1;
            if(line instanceof NpcConfig.Node n) {
                button(l+b,yy,b-2,19,(n.intro?"◆ ":"")+tr("qiying.condition.priority_opening"),()->{n.intro=!n.intro;change();relayout();});
            }
            button(l+p[1]-b,yy,b,19,tr("qiying.condition.clear_all"),()->{line.clearConditions();change();page=0;relayout();});
        });
        favorRow(tr("qiying.reward.npc_favor"),line.personalFavor);
        favorRow(tr("qiying.reward.faction_favor"),line.factionFavor);
        if(count==0) {
            info(tr("qiying.condition.favor_help"));
            info(tr("qiying.condition.remove_favor_help"));
            return;
        }
        gateIndex=Math.clamp(gateIndex,0,count-1);
        var g=line.condition(gateIndex);
        int mask=g.mask();
        var q=c.quest(g.gate);
        row("",(p,yy)->{
            int l=p[0],b=p[1]-73;
            button(l,yy,22,19,"‹",()->{gateIndex--;relayout();}).active=gateIndex>0;
            button(l+25,yy,b-50,19,(gateIndex+1)+" / "+count+"   "+(q==null?tr("qiying.dialogue.select_quest"):q.title+" · "+q.id),
                ()->{addingGate=false;pick("gate");});
            button(l+b-22,yy,22,19,"›",()->{gateIndex++;relayout();}).active=gateIndex+1<count;
            button(l+b+3,yy,70,19,tr("qiying.condition.remove_quest"),()->{line.removeGate(gateIndex);change();page=0;relayout();});
        });
        String[] labels={tr("qiying.dialogue.not_accepted"),tr("qiying.condition.active_goals_pending"),tr("qiying.condition.ready_to_turn_in"),tr("qiying.dialogue.completed")};
        for(int i=0;i<4;i+=2) {
            int start=i;
            row("",(p,yy)->{
                for(int j=0;j<2;j++) {
                    int k=start+j,bit=1<<k;
                    button(p[0]+p[1]*j/2,yy,p[1]/2-2,19,((mask & bit)!=0?"◆ ✓ ":"□ ")+labels[k],()->setMask(mask^bit));
                }
            });
        }
        row("",(p,yy)->{
            int b=p[1]/2;
            button(p[0],yy,b-2,19,(mask==7?"◆ ":"")+tr("qiying.condition.incomplete"),()->setMask(7));
            button(p[0]+b,yy,b,19,(mask==6?"◆ ":"")+tr("qiying.condition.accepted"),()->setMask(6));
        });
        info(mask==0?tr("qiying.condition.select_a_state_or_remove_this"):tr("qiying.condition.state_help"));
    }
    private void effectForm() {
        var o=effects;
        act("‹ "+tr("qiying.effects.back_to_choice"),this::onClose);
        act(tr("qiying.effects.items_xp_advancements_and_favor_once")+" ›",()->nav(()->{effects=null;rewardEdit=o.reward;}));
        act(tr("qiying.effects.edit_commands")+" · "+commandLabel(o.console,o.commands),()->{commands=true;relayout();});
        flag(tr("qiying.effects.repeat_commands_and_teleport"),()->o.repeat,v->o.repeat=v);
        flag(tr("qiying.effects.teleport_player"),()->o.teleport!=null,v->o.teleport=v?here():null);
        if(o.teleport!=null) point(o.teleport);
        info(tr("qiying.effects.commands_run_first_long_teleports_end"));
    }
    private String commandLabel(Boolean console,String text) {
        return (Boolean.TRUE.equals(console)?tr("qiying.effects.console"):tr("qiying.effects.player"))+" · "+text.lines().count()+" "+tr("qiying.effects.lines")+" ›";
    }
    private void commandEditor() {
        int top=y+39;
        var task=tab==4?c.quests.get(quest):null;
        boolean console=Boolean.TRUE.equals(task!=null?task.console:effects.console);
        String text=task!=null?task.commands:effects.commands;
        workspacePanel(x,top,w,height-top-33,(task!=null?tr("qiying.command.quest_completion_commands"):tr("qiying.command.choice_commands"))+"  ·  "+tr("qiying.command.up_to_12_lines_1024_characters"));
        int half=(w-20)/2;
        button(x+9,top+24,half,18,(!console?"◆ ":"")+tr("qiying.command.as_player_level_2"),()->{
            if(task!=null) task.console=null; else effects.console=null;
            change();relayout();
        }).active=!console || allowConsole;
        var server=button(x+12+half,top+24,half,18,(console?"◆ ":"")+tr("qiying.command.as_console"),()->{
            if(task!=null) task.console=true; else effects.console=true;
            change();relayout();
        });
        server.active=allowConsole;
        server.setTooltip(Tooltip.create(Component.literal(tr("qiying.command.permission"))));
        boolean readOnly=console && !allowConsole;
        workspaceLabel(x+9,top+47,readOnly?tr("qiying.command.read_only_level_4_required_to"):
            console?tr("qiying.command.player_placeholder"):tr("qiying.command.executor_help"));
        prose(x+9,top+61,w-18,height-top-138,console?"give {player} minecraft:apple 1":"give @s minecraft:apple 1",
            text,NpcActions.MAX_LENGTH,v->{if(task!=null) task.commands=v;else effects.commands=v;});
        longText.active=!readOnly;
        button(x+9,height-59,w-18,19,task!=null?"‹ "+tr("qiying.command.back_to_quest_rewards"):"‹ "+tr("qiying.command.back_to_rewards_effects"),this::onClose);
    }
    private NpcConfig.Point here() {
        var t=new NpcConfig.Point();
        if(minecraft.player!=null) {
            var p=minecraft.player;
            t.dimension=p.level().dimension().location().toString();
            t.x=p.getX();t.y=p.getY();t.z=p.getZ();
        }
        return t;
    }
    static boolean picking() {return pickingEditor!=null;}
    static void cancelPick() {pickingEditor=null;}
    private void pickBlock() {
        if(saving || minecraft.player==null || minecraft.level==null) return;
        pickingEditor=this;
        minecraft.setScreen(null);
        minecraft.player.displayClientMessage(Component.literal(tr("qiying.goal.right_click_a_block_to_select")),true);
    }
    static void picked(Minecraft mc,BlockRef.Hit hit) {
        var editor=pickingEditor;
        cancelPick();
        if(editor==null || mc.level==null || mc.player==null) return;
        var g=editor.goalEdit;
        if(hit==null || hit.state().isAir()) {
            editor.status=editor.dirty?tr("qiying.goal.selection_canceled_unsaved_changes"):tr("qiying.goal.selection_canceled");
        } else {
            var ref=hit.ref();
            var dim=mc.level.dimension().location().toString();
            // Re-selecting a moving goal must not change the key used for existing progress.
            if(!dim.equals(g.point.dimension) || !ref.equals(g.point.ref())) {
                var pos=ref.block();
                g.point.unbind();
                if(ref.moving()) {
                    g.point.bound=g.point.picked=ref;
                    var center=CreateTargetClient.center(ref,1);
                    pos=BlockPos.containing(center!=null?center:hit.location());
                }
                g.point.dimension=dim;
                g.point.x=pos.getX();g.point.y=pos.getY();g.point.z=pos.getZ();
            }
            g.target=hit.type();
            editor.change();
            editor.status=(ref.moving()?tr("qiying.goal.linked_moving_block")+" · ":tr("qiying.goal.selected")+" · ")+NpcLabels.block(g.target);
        }
        mc.setScreen(editor);
    }
    private void blockSelection(NpcConfig.Point t) {
        var ref=t.bound;
        if(ref==null) {
            act(tr("qiying.goal.pick_in_world"),this::pickBlock);
            point(t);
            return;
        }
        row("",(p,yy)->{
            int half=p[1]/2;
            button(p[0],yy,half-2,18,tr("qiying.goal.pick_in_world"),this::pickBlock);
            button(p[0]+half,yy,p[1]-half,18,tr("qiying.goal.enter_coordinates"),()->{
                if(!ref.moving()) {
                    var pos=ref.block();
                    t.x=pos.getX();t.y=pos.getY();t.z=pos.getZ();
                } else if(BlockRef.create() && minecraft.level!=null && t.dimension.equals(minecraft.level.dimension().location().toString())) {
                    var center=CreateTargetClient.center(ref,1);
                    if(center!=null) {t.x=Math.floor(center.x);t.y=Math.floor(center.y);t.z=Math.floor(center.z);}
                }
                t.unbind();change();relayout();
            });
        });
        info((ref.moving()?tr("qiying.goal.create_local_coordinates")+" ":tr("qiying.goal.placed_world_coordinates")+" ")+ref.block().toShortString()+" · "+t.dimension);
        if(ref.moving() && !goalEdit.type.equals("CLICK")) info(tr("qiying.goal.place_and_break_count_after_the"));
    }
    private void point(NpcConfig.Point t) {
        boolean block=goalEdit!=null && goalEdit.block();
        row("",(p,yy)->{
            for(int j=0;j<3;j++) {
                int k=j;
                int left=p[0]+j*p[1]/3;
                String axis="XYZ".substring(j,j+1);
                workspaceLabel(left,yy+5,axis);
                double d=k==0?t.x:k==1?t.y:t.z;
                var box=workspaceField(left+10,yy,p[1]/3-13,axis+" "+tr("qiying.goal.coordinates"),()->block?Integer.toString((int)Math.floor(d)):Double.toString(d),v->{
                    double value;
                    try {value=Double.parseDouble(v);}catch(NumberFormatException ignored){value=0;}
                    if(k==0)t.x=value;else if(k==1)t.y=value;else t.z=value;
                },24);
                box.setFilter(v->v.matches(block?"-?[0-9]{0,8}":"-?[0-9]*([.][0-9]*)?"));
                box.setTooltip(Tooltip.create(Component.literal(tr("qiying.goal.manual_input")+" "+axis+" "+tr("qiying.goal.coordinate_negative_values_allowed"))));
            }
        });
        row("",(p,yy)->{
            int dim=fieldLabel(p[0],yy,tr("qiying.goal.dimension"),p[1]-80);
            workspaceField(p[0]+dim,yy,p[1]-80-dim,tr("qiying.goal.dimension"),()->t.dimension,v->t.dimension=v,220);
            button(p[0]+p[1]-76,yy,76,18,tr("qiying.goal.my_position"),()->{
                var pos=here();t.dimension=pos.dimension;t.x=pos.x;t.y=pos.y;t.z=pos.z;
                if(block) {t.x=Math.floor(t.x);t.y=Math.floor(t.y);t.z=Math.floor(t.z);}
                change();relayout();
            });
        });
    }
    private void goalHint(NpcConfig.Goal g) {
        row("",(p,yy)->{
            int x=p[0],end=x+p[1];
            int span=fieldLabel(x,yy,tr("qiying.goal.goal_text"),p[1]-100);
            var box=workspaceField(x+span,yy,p[1]-100-span,tr("qiying.goal.goal_text"),()->g.hint,v->g.hint=v,180);
            box.moveCursorToStart(false);
            box.setTooltip(Tooltip.create(Component.literal(tr("qiying.goal.text_help"))));
            var edit=button(end-97,yy,56,18,tr("qiying.goal.edit_text"),()->{
                box.setValue(NpcLabels.generated(g,npcNames));box.moveCursorToStart(false);setFocused(box);
            });
            var reset=button(end-39,yy,39,18,tr("qiying.home.reset_skin"),()->box.setValue(""));
            addRenderableOnly((graphics,mx,my,dt)->{
                edit.active=g.hint.isBlank();reset.active=!edit.active;
                if(edit.active) box.setHint(Component.literal(font.plainSubstrByWidth(NpcLabels.generated(g,npcNames),box.getInnerWidth())));
            });
        });
    }
    private void timerFields(NpcConfig.Goal g) {
        row("",(p,yy)->{
            int w=p[1]/2;
            String name=g.deadline()?tr("qiying.goal.time_limit"):g.days()?tr("qiying.goal.wait_until_day"):g.waiting()?tr("qiying.goal.wait_time"):tr("qiying.goal.stay_duration");
            int label=fieldLabel(p[0],yy,name,w-3);
            var field=workspaceField(p[0]+label,yy,w-label-3,name,()->g.timeValue==0?"":Integer.toString(g.timeValue),
                v->g.timeValue=v.isBlank()?0:Integer.parseInt(v),6);
            field.setFilter(v->v.matches("[0-9]{0,6}"));
            field.setHint(Component.literal(g.waiting() || g.deadline()?tr("qiying.goal.at_least_1"):tr("qiying.goal.blank_for_arrival")));
            String[] units=g.deadline()?new String[]{"SECONDS","MINUTES","HOURS"}:
                g.waiting()?new String[]{"SECONDS","MINUTES","DAYS"}:new String[]{"SECONDS","MINUTES"};
            String[] labels={tr("qiying.goal.seconds"),tr("qiying.goal.minutes"),g.deadline()?tr("qiying.goal.hours"):tr("qiying.goal.day_number")};
            for(int i=0;i<units.length;i++) {
                String value=units[i];
                button(p[0]+w+w*i/units.length,yy,w/units.length-2,18,(g.timeUnit.equals(value)?"◆ ":"")+labels[i],()->{
                    g.timeUnit=value;change();relayout();
                });
            }
        });
        if(g.location()) info(tr("qiying.goal.stay_help"));
    }
    private void killAreaFields(NpcConfig.Goal g) {
        String[] areas={"ANY","POSITION","BIOME","STRUCTURE"};
        String[] labels={tr("qiying.goal.any"),tr("qiying.goal.coordinates"),tr("qiying.goal.biome"),tr("qiying.goal.structure")};
        row(tr("qiying.goal.kill_area"),(p,yy)->{
            for(int i=0;i<areas.length;i++) {
                String area=areas[i];
                button(p[0]+i*p[1]/4,yy,p[1]/4-2,18,(g.killArea.equals(area)?"◆ ":"")+labels[i],()->{
                    if(area.equals(g.killArea)) return;
                    g.killArea=area;
                    g.point=g.killPoint()?here():null;
                    g.areaId=switch(area) {
                        case "BIOME" -> "minecraft:plains";
                        case "STRUCTURE" -> "#minecraft:village";
                        default -> "";
                    };
                    change();relayout();
                });
            }
        });
        if(g.killPoint()) {
            if(g.point==null) g.point=here();
            point(g.point);
        } else if(!g.killArea.equals("ANY")) {
            boolean biome=g.killArea.equals("BIOME");
            String name=biome?tr("qiying.goal.biome"):tr("qiying.goal.structure");
            row("",(p,yy)->{
                int width=Math.min(94,p[1]/3);
                button(p[0],yy,width,18,tr("qiying.goal.select")+" "+name+" ›",()->{
                    if(biome) pick("killArea"); else request("killArea","STRUCTURE");
                });
                var box=workspaceField(p[0]+width+4,yy,p[1]-width-4,name+" "+tr("qiying.goal.id_or_tag"),()->g.areaId,v->g.areaId=v,220);
                box.setTooltip(Tooltip.create(Component.literal(tr("qiying.goal.enter_manually")+" · "+name+" "+tr("qiying.goal.id_or_tag_starting_with"))));
            });
        }
        if(!g.killArea.equals("ANY")) info(tr("qiying.goal.uses_the_mob_s_death_location"));
    }
    private void goalForm() {
        var g=goalEdit;
        var q=c.quests.get(quest);
        row("",(p,yy)->{
            button(p[0],yy,p[1]/2-2,19,"‹ "+tr("qiying.goal.back_to_goals"),this::onClose);
            button(p[0]+p[1]/2,yy,p[1]/2,19,tr("qiying.goal.delete_goal"),()->askDelete(tr("qiying.goal.remove"),()->{
                q.goals.remove(g); goalEdit=null;page=0;change();relayout();
            }));
        });
        String[] types={"KILL","ITEM","POSITION","STRUCTURE","BIOME","TALK","CLICK","PLACE","BREAK","CRAFT","ADVANCEMENT","QUEST","WAIT","LIMIT"};
        String[] labels={tr("qiying.goal.kill_mob"),tr("qiying.goal.deliver_items"),tr("qiying.goal.reach_position"),tr("qiying.goal.visit_structure"),tr("qiying.goal.reach_biome"),tr("qiying.goal.talk_to_npc"),tr("qiying.goal.click_block"),tr("qiying.goal.place_block"),tr("qiying.goal.break_block"),tr("qiying.goal.craft_item"),tr("qiying.goal.earn_advancement"),tr("qiying.goal.complete_quest"),tr("qiying.goal.wait"),tr("qiying.goal.deadline")};
        String[] defaults={"minecraft:zombie","minecraft:apple","","#minecraft:village","minecraft:plains","",
            "minecraft:stone","minecraft:stone","minecraft:stone","minecraft:crafting_table","","","",""};
        int typeIndex=Math.max(0,Arrays.asList(types).indexOf(g.type));
        act(choosingType?"‹ "+tr("qiying.goal.back_to_goal_settings"):tr("qiying.goal.goal_type")+" · "+labels[typeIndex]+"    ▾",()->{choosingType=!choosingType;page=0;relayout();});
        if(choosingType) {
            for(int i=0;i<types.length;i+=3) {
                int start=i;
                row("",(p,yy)->{
                    for(int j=start;j<Math.min(start+3,types.length);j++) {
                        int k=j;
                        button(p[0]+(j-start)*p[1]/3,yy,p[1]/3-2,19,(g.type.equals(types[j])?"◆ ":"")+labels[j],()->{
                            if(types[k].equals("LIMIT") && !g.deadline() && q.deadline()!=null) {
                                status=tr("qiying.goal.edit_the_existing_time_limit_instead");return;
                            }
                            choosingType=false;page=0;
                            if(g.type.equals(types[k])) {relayout();return;}
                            g.type=types[k];g.count=1;g.target=defaults[k];g.point=k==2 || g.block()?here():null;
                            g.seconds=0;g.button="RIGHT";g.held="";
                            g.killArea="ANY";g.areaId="";
                            g.timeUnit=g.deadline()?"MINUTES":"SECONDS";
                            g.timeValue=g.deadline()?5:g.waiting()?1:0;g.realTime=true;g.retryOnTimeout=true;
                            if(g.block()) {g.point.x=Math.floor(g.point.x);g.point.y=Math.floor(g.point.y);g.point.z=Math.floor(g.point.z);}
                            change();relayout();
                        });
                    }
                });
            }
            return;
        }
        goalHint(g);
        if(g.deadline()) {
            timerFields(g);
            flag(tr("qiying.goal.retry_on_timeout"),()->g.retryOnTimeout,v->g.retryOnTimeout=v);
            info(tr("qiying.goal.deadline_help"));
            info(g.retryOnTimeout?tr("qiying.goal.retry_from_scratch_after_timeout"):tr("qiying.goal.timeout_locks_the_quest_until_an"));
            info(tr("qiying.goal.after_success")+" · "+(q.repeatable?tr("qiying.goal.repeatable"):tr("qiying.goal.cannot_repeat"))+tr("qiying.goal.change_under_links"));
            return;
        }
        if(g.waiting()) {
            row(tr("qiying.goal.clock"),(p,yy)->{
                int half=p[1]/2;
                button(p[0],yy,half-2,18,(g.realTime?"◆ ":"")+tr("qiying.goal.real_time"),()->{g.realTime=true;change();relayout();});
                button(p[0]+half,yy,half,18,(!g.realTime?"◆ ":"")+tr("qiying.goal.game_time"),()->{g.realTime=false;change();relayout();});
            });
            timerFields(g);
            info(g.days()?tr("qiying.goal.day_help"):tr("qiying.goal.starts_at_acceptance_abandoning_and_accepting"));
            info(g.realTime?tr("qiying.goal.uses_server_local_time_and_counts"):g.days()?tr("qiying.goal.day_game_help"):tr("qiying.goal.uses_world_ticks_20_ticks_equal"));
            return;
        }
        if(g.block() || g.type.equals("POSITION")) {
            if(g.point==null) g.point=here();
            if(g.block()) blockSelection(g.point);
            else point(g.point);
        }
        if(g.type.equals("POSITION")) {
            num(tr("qiying.goal.radius_blocks"),()->g.radius,v->g.radius=Math.clamp(v,1,512));timerFields(g);return;
        }
        if(g.block()) {
            row("",(p,yy)->{
                int w=Math.min(86,p[1]/4);
                int span=fieldLabel(p[0],yy,tr("qiying.goal.block_id"),p[1]-2*w-7);
                workspaceField(p[0]+span,yy,p[1]-2*w-7-span,tr("qiying.goal.resource_id"),()->g.target,v->g.target=v,220);
                bagButton(p[0]+p[1]-2*w-3,yy,w,BackpackPicker.Mode.BLOCK,v->g.target=v,null);
                button(p[0]+p[1]-w,yy,w,18,tr("qiying.goal.pick_block")+" ›",()->pick("target"))
                    .setTooltip(Tooltip.create(Component.literal(tr("qiying.goal.position_help"))));
            });
            row("",(p,yy)->{
                boolean click=g.type.equals("CLICK");
                number(p[0],yy,click?p[1]/2-2:p[1],tr("qiying.goal.count_default_1"),()->g.count,v->g.count=v,1,9999);
                if(click) button(p[0]+p[1]/2+2,yy,p[1]/2-2,18,tr("qiying.goal.click_type")+" · "+(g.button.equals("RIGHT")?tr("qiying.goal.right_click"):tr("qiying.goal.left_click"))+"  ›",()->{
                    g.button=g.button.equals("RIGHT")?"LEFT":"RIGHT";change();relayout();
                });
            });
            if(g.type.equals("CLICK")) {
                goalItem(tr("qiying.gear.main_hand_item")+" · "+(g.held.isEmpty()?tr("qiying.goal.any"):NpcLabels.item(g.held)),"held",v->g.held=v);
                row("",(p,yy)->{
                    int span=fieldLabel(p[0],yy,tr("qiying.goal.hold_s"),p[1]/2-2);
                    var box=workspaceField(p[0]+span,yy,p[1]/2-2-span,tr("qiying.goal.hold_duration"),()->g.seconds==0?"":Double.toString(g.seconds),
                        v->g.seconds=v.isEmpty() || v.equals(".")?0:Math.min(3600,Double.parseDouble(v)),7);
                    box.setFilter(v->v.matches("[0-9]{0,4}([.][0-9]{0,2})?"));
                    box.setHint(Component.literal(tr("qiying.goal.blank_for_one_click")));
                    button(p[0]+p[1]/2+2,yy,p[1]/2-2,18,tr("qiying.goal.hold_progress_bar")+" · "+(g.progressBar?tr("qiying.ui.on"):tr("qiying.disguise.off")),()->{
                        g.progressBar=!g.progressBar;change();relayout();
                    });
                });
            }
            return;
        }
        if(g.type.equals("KILL")) {
            row("",(p,yy)->{
                int width=Math.min(94,p[1]/3);
                button(p[0],yy,width,18,tr("qiying.goal.pick_mob")+" ›",()->pick("target"));
                workspaceField(p[0]+width+4,yy,p[1]-width-4,tr("qiying.home.entity_id"),()->g.target,v->g.target=v,220);
            });
            row("",(p,yy)->{
                int w=g.killPoint()?p[1]/2-3:p[1];
                number(p[0],yy,w,tr("qiying.goal.required_count"),()->g.count,v->g.count=v,1,9999);
                if(g.killPoint()) number(p[0]+w+6,yy,w,tr("qiying.goal.radius_blocks"),()->g.radius,v->g.radius=v,1,512);
            });
            killAreaFields(g);
            return;
        }
        String target=tr("qiying.goal.pick_target")+" ›  "+NpcLabels.generated(g,npcNames);
        if(g.type.equals("ITEM") || g.type.equals("CRAFT")) goalItem(target,"target",v->g.target=v);
        else act(target,()->{
            if(Set.of("TALK","STRUCTURE","ADVANCEMENT").contains(g.type)) request("target",g.type);
            else pick("target");
        });
        field(g.type.equals("TALK")?tr("qiying.goal.npc_profile_id"):g.type.equals("QUEST")?tr("qiying.goal.quest_id"):tr("qiying.goal.resource_id"),()->g.target,v->g.target=v,220);
        if(g.type.equals("ITEM") || g.type.equals("CRAFT"))
            num(tr("qiying.goal.required_count"),()->g.count,v->g.count=Math.clamp(v,1,9999));
        if(g.location()) timerFields(g);
        if(g.type.equals("TALK")) info(tr("qiying.goal.range_help"));
        if(g.type.equals("STRUCTURE")) info(tr("qiying.goal.use_minecraft_village_for_any_village"));
        if(g.type.equals("ITEM")) act(tr("qiying.goal.set_turn_in_npc_and_dialogue")+" ›",()->nav(()->{goalEdit=null;taskPart=3;}));
    }
    private void number(int px,int py,int pw,String label,IntSupplier get,IntConsumer set,int min,int max) {
        int labelW=fieldLabel(px,py,label,pw);
        var box=workspaceField(px+labelW,py,pw-labelW,label,()->Integer.toString(get.getAsInt()),s->{
            try {set.accept(Math.clamp(Integer.parseInt(s),min,max));} catch(NumberFormatException ignored) {}
        },6);
        box.setFilter(s->s.matches(min<0?"-?[0-9]*":"[0-9]*"));
        box.setTooltip(Tooltip.create(Component.literal(label+"  "+min+" ~ "+max)));
    }
    private void dialogue() {
        if(trade>=0 && trade<c.trades.size()) {
            var t=c.trades.get(trade); act("‹ "+tr("qiying.trade.back_to_trades"),() -> nav(() -> trade=-1));
            inventoryField(tr("qiying.trade.payment_item"),()->t.cost,v->t.cost=v,n->t.costCount=n); num(tr("qiying.trade.price"),() -> t.costCount,v -> t.costCount=v);
            inventoryField(tr("qiying.trade.item_for_sale"),()->t.result,v->t.result=v,n->t.resultCount=n); num(tr("qiying.trade.sale_count"),() -> t.resultCount,v -> t.resultCount=v); num(tr("qiying.trade.max_uses"),() -> t.uses,v -> t.uses=v);
            act(tr("qiying.trade.delete_trade"),() -> askDelete(tr("qiying.trade.delete_this_trade"),()->nav(()->{c.trades.remove(trade);trade=-1;change();})));return;
        }
        act("‹ "+tr("qiying.trade.back_to_dialogue"),()->nav(()->dialogueSettings=false));
        flag(tr("qiying.ai.face_speaker"),()->c.facePlayer,v->c.facePlayer=v);
        if(!c.dialogue.isEmpty()) act(tr("qiying.trade.opening_node")+" · "+c.opening,()->pick("opening"));
        if(NpcConfig.sequence(c.finale).size()<8) act(tr("qiying.trade.add_ending_action")+" · "+NpcConfig.sequence(c.finale).size()+" / 8",()->pick("finale"));
        field(tr("qiying.trade.ending_sequence"),()->c.finale,s->c.finale=s,1290);
        if(!c.finale.isBlank()) act(tr("qiying.trade.undo_last_action"),()->{var group=new ArrayList<>(NpcConfig.sequence(c.finale));if(!group.isEmpty())group.removeLast();c.finale=String.join(",",group);change();relayout();});
        if(c.trades.size()<24) act("＋ "+tr("qiying.trade.add_trade"),()->nav(()->{c.trades.add(new NpcConfig.Trade());trade=c.trades.size()-1;change();}));
        for(int i=0;i<c.trades.size();i++) {
            int idx=i;var t=c.trades.get(i);
            act(tr("qiying.dialogue.trade")+" · "+itemLabel(t.cost)+" × "+t.costCount+" → "+itemLabel(t.result)+" × "+t.resultCount,()->nav(()->trade=idx));
        }
    }
    private void bagButton(int left,int top,int width,BackpackPicker.Mode mode,Consumer<String> set,IntConsumer amount) {
        String caption=tr("qiying.item.from_inventory");
        button(left,top,width,18,width>=font.width(caption)+8?caption:tr("qiying.item.bag"),()->{
            resetPicker(); picker="backpack";pickPage=0;pickerValues=List.of();
            backpack=new BackpackPicker(mode,set,amount,()->{change();resetPicker();relayout();});
            relayout();
        }).setTooltip(Tooltip.create(Component.literal(tr("qiying.item.pick_from_inventory_keeps_the_original"))));
    }
    private void goalItem(String label,String key,Consumer<String> set) {
        row("",(p,yy)->{
            int width=Math.min(86,p[1]/4);
            button(p[0],yy,p[1]-width-3,18,label,()->pick(key));
            bagButton(p[0]+p[1]-width,yy,width,BackpackPicker.Mode.ITEM,set,null);
        });
    }
    private void inventoryField(String label,Supplier<String> get,Consumer<String> set,IntConsumer amount) {
        row(label,(p,yy)->itemField(p[0],yy,p[1],label,get,set,amount,false,false));
    }
    private void itemField(int left,int top,int width,String label,Supplier<String> get,Consumer<String> set,
                           IntConsumer amount,boolean potion,boolean above) {
        int bw=width>=400?60:width>=265?49:30;
        int pickX=left+width-(bw+3)*(potion?3:2)+3;
        int indent=above?0:!potion?20:Math.clamp(width/5,32,108);
        // Render the resolved item and name, parsing only on edits.
        class Caption {
            net.minecraft.world.item.ItemStack stack;
            String name;
            int color;
            void update(String value) {
                stack=RewardItems.parse(minecraft.level.registryAccess(),value);
                boolean invalid=!value.isBlank() && stack.isEmpty();
                name=value.isBlank()?tr("qiying.gear.not_selected"):invalid?tr("qiying.item.check_id_or_components"):stack.getHoverName().getString();
                color=invalid?0xff91251d:value.isBlank()?RpgUi.MUTED:RpgUi.MINT;
            }
            void draw(GuiGraphics g,int mx,int my) {
                int space=above?width-80:indent-3, y=above?top-17:top;
                if(!stack.isEmpty()) g.renderItem(stack,left,y+1);
                int offset=stack.isEmpty()?0:19;
                if((above || potion) && space>offset+7) g.drawString(font,font.plainSubstrByWidth(name,space-offset),left+offset,y+5,color,false);
                if(mx>=left && mx<left+space && my>=y && my<y+18) {
                    if(stack.isEmpty()) setTooltipForNextRenderPass(Component.literal(name));
                    else setTooltipForNextRenderPass(Screen.getTooltipFromItem(minecraft,stack).stream().map(Component::getVisualOrderText).toList());
                }
            }
        }
        var caption=new Caption();caption.update(get.get());
        addRenderableOnly((g,mx,my,t)->caption.draw(g,mx,my));
        var box=workspaceField(left+indent,top,pickX-left-indent-3,label,get,v->{set.accept(v);caption.update(v);},RewardItems.LIMIT);
        box.setHint(Component.literal(tr("qiying.item.item_id_components")));
        box.moveCursorToStart(false);
        button(pickX,top,bw,18,bw>=49?tr("qiying.item.pick_item"):tr("qiying.item.list"),()->{
            pick("rewardItem");
            itemSelection=value->{
                String original=get.get();
                int bracket=original.indexOf('[');
                if(bracket<0 || !value.equals(NpcConfig.id(original.substring(0,bracket)))) set.accept(value);
            };
        }).setTooltip(Tooltip.create(Component.literal(tr("qiying.item.search_by_name_or_id_you"))));
        bagButton(pickX+bw+3,top,bw,BackpackPicker.Mode.STACK,set,amount);
        if(potion) button(left+width-bw,top,bw,18,bw>=49?tr("qiying.item.healing_potion"):tr("qiying.item.heal"),()->{
            box.setValue(RewardItems.HEALING);box.moveCursorToStart(false);setFocused(box);
        }).setTooltip(Tooltip.create(Component.literal(tr("qiying.item.fill_in_the_healing_potion_id"))));
    }
    private void reward(NpcConfig.Reward r) {
        row("",(p,yy)->{
            int half=p[1]/2;
            button(p[0],yy,half-2,19,tab==3?"‹ "+tr("qiying.command.back_to_rewards_effects"):"‹ "+tr("qiying.command.back_to_quest_rewards"),this::onClose);
            button(p[0]+half+1,yy,p[1]-half-1,19,"＋ "+tr("qiying.item.add_reward_item")+"  "+r.size()+"/"+NpcConfig.Reward.MAX_ITEMS,()->{
                r.addItem();page=(r.size()-1)/Math.max(1,(height-81)/22-1);change();relayout();
            }).active=r.size()<NpcConfig.Reward.MAX_ITEMS;
        });
        for(int i=0;i<r.size();i++) {
            int index=i;
            var entry=r.entry(i);
            row("",(p,yy)->{
                int right=p[0]+p[1],del=p[1]>=370?46:31,qty=p[1]>=370?55:40;
                var delete=button(right-del,yy,del,18,tr("qiying.ai.delete"),()->{
                    Runnable remove=()->{r.removeItem(index);change();relayout();};
                    if(entry.item.isBlank()) remove.run();
                    else askDelete(tr("qiying.item.remove_reward", (index+1)),remove);
                });
                delete.active=r.size()>1 || !entry.item.isBlank();
                itemField(p[0],yy,p[1]-qty-del-6,tr("qiying.reward.reward_item"),()->entry.item,v->{
                    entry.item=v;
                    delete.active=r.size()>1 || !v.isBlank();
                },n->entry.count=n,true,false);
                number(right-del-qty-3,yy,qty,"×",()->entry.count,v->entry.count=v,1,64);
            });
        }
        row("",(p,yy)->{
            int half=p[1]/2;
            number(p[0],yy,half-2,tr("qiying.item.xp_reward"),()->r.xp,v->r.xp=v,0,5000);
            int span=fieldLabel(p[0]+half+2,yy,tr("qiying.reward.advancement"),p[1]-half-2);
            workspaceField(p[0]+half+2+span,yy,p[1]-half-2-span,tr("qiying.item.advancement_id"),()->r.advancement,v->r.advancement=v,220);
        });
        row("",(p,yy)->{
            int half=p[1]/2;
            number(p[0],yy,half-2,tr("qiying.reward.faction_favor"),()->r.factionFavor,v->r.factionFavor=v,-1000,1000);
            number(p[0]+half+2,yy,p[1]-half-2,tr("qiying.reward.npc_favor"),()->r.npcFavor,v->r.npcFavor=v,-1000,1000);
        });
        info(tab==3?tr("qiying.item.once_per_player_blank_rows_skipped"):tr("qiying.item.each_successful_turn_in_blank_rows"));
    }
    private String customId = "", customEnemies = "";
    private boolean customPlayers;
    private void chooseFaction(String id) {
        if (!NpcConfig.preset(c.faction)) {
            customId = c.faction;
            customEnemies = c.enemies;
            customPlayers = c.hostilePlayers;
        }
        if (id.isEmpty()) {
            c.faction = customId;
            c.enemies = customEnemies;
            c.hostilePlayers = customPlayers;
        } else c.selectPreset(id);
        change();
        page = 0;
        relayout();
    }
    private void faction() {
        String[] ids = {NpcConfig.FRIENDLY, NpcConfig.NEUTRAL, NpcConfig.HOSTILE, ""};
        String[] labels = {tr("qiying.faction.friendly"), tr("qiying.faction.neutral"), tr("qiying.faction.hostile"), tr("qiying.faction.custom")};
        boolean preset = NpcConfig.preset(c.faction);
        row("", (p,y) -> {
            for (int i=0; i<ids.length; i++) {
                String id = ids[i];
                int left = p[0]+p[1]*i/4, right = p[0]+p[1]*(i+1)/4;
                boolean selected = id.equals(preset ? c.faction : "");
                button(left,y,right-left-2,19,(selected ? "◆ " : "")+labels[i],() -> chooseFaction(id));
            }
        });
        flag(tr("qiying.ai.attack_enemies"),() -> c.aggressive,v -> c.aggressive=v);
        switch (c.faction) {
            case NpcConfig.FRIENDLY -> {
                info(tr("qiying.faction.enemies_include_hostile_npcs_zombies_skeletons"));
                info(tr("qiying.faction.players_cannot_hurt_friendly_npcs_with"));
            }
            case NpcConfig.NEUTRAL -> info(tr("qiying.faction.no_default_enemies_does_not_initiate"));
            case NpcConfig.HOSTILE -> {
                info(tr("qiying.faction.enemies_include_survival_and_adventure_players"));
                info(tr("qiying.faction.no_dialogue_or_trade_with_survival"));
            }
            default -> {
                field(tr("qiying.faction.faction_id"),() -> c.faction,v -> c.faction=NpcConfig.key(v),48);
                field(tr("qiying.faction.enemy_factions"),() -> c.enemies,v -> c.enemies=v,512);
                flag(tr("qiying.faction.hostile_to_players"),() -> c.hostilePlayers,v -> c.hostilePlayers=v);
                info(tr("qiying.faction.use_a_z_0_9_dots"));
                info(tr("qiying.faction.enemy_help"));
                info(tr("qiying.faction.same_id_shares_settings_hostility_on"));
                return;
            }
        }
        info(c.aggressive ? tr("qiying.faction.on_targets_visible_enemies_within_24") : tr("qiying.faction.off_only_retaliates_when_attacked_by"));
        info(tr("qiying.faction.friendly_villagers_wandering_traders_iron_and"));
        info(tr("qiying.faction.neutral_animals_endermen_zombified_piglins_etc"));
        info(tr("qiying.faction.hostile_zombies_skeletons_creepers_etc"));
    }
    private void spawn() {
        flag(tr("qiying.spawn.natural_spawning"),() -> c.natural,v -> c.natural=v); field(tr("qiying.spawn.biome_or_tag"),() -> c.biomes,v -> c.biomes=v,1024);
        num(tr("qiying.spawn.spawn_weight"),() -> c.weight,v -> c.weight=v); flag(tr("qiying.spawn.limit_light"),() -> c.light,v -> c.light=v); num(tr("qiying.spawn.min_light"),() -> c.minLight,v -> c.minLight=v); num(tr("qiying.spawn.max_light"),() -> c.maxLight,v -> c.maxLight=v);
        flag(tr("qiying.spawn.one_across_worlds"),() -> c.unique,v -> c.unique=v); info(tr("qiying.spawn.biome_help"));
    }
    private String uniqueKey(String base,Predicate<String> used) { int i=1; while (used.test(base+i)) i++; return base+i; }
    private String filter = "";
    private void request(String kind,String query) {
        pick(kind);
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("targets",entity,uuid,rev,query));
    }
    private String targetType() {return picker.equals("killArea")?goalEdit.killArea:goalEdit.type;}
    private boolean peoplePicker() {
        return picker.equals("recipient") || picker.equals("target") && goalEdit!=null && goalEdit.type.equals("TALK");
    }
    void people(List<NpcTargets.Row> rows) {
        if(!peoplePicker()) return;
        pickerLocations.clear();
        var ids=new ArrayList<String>();
        for(var row:rows) {
            String id=row.id().toString();
            ids.add(id);
            npcNames.put(id,row.name());
            pickerLocations.put(id,NpcLabels.distance(row.location()));
        }
        pickerValues=ids;
    }
    void targets(String kind,List<String> values) {
        if(kind.equals("options") && picker.equals("handover")) {
            var current=c.quests.get(quest);
            var list=new ArrayList<String>();list.add("");
            for(String value:values) {
                var id=value.split(" · ",2)[0];
                if(c.quests.stream().noneMatch(q->q!=current && q.recipient.equals(current.recipient) && q.option.equals(id)))
                    list.add(value);
            }
            pickerValues=list;
            if(list.size()==1) status=tr("qiying.picker.no_free_choices_create_one_on");
        } else if((picker.equals("target") || picker.equals("killArea")) && goalEdit!=null) {
            if(kind.equals("structures") && targetType().equals("STRUCTURE")) {
                var list=new ArrayList<>(values);
                list.addFirst("#minecraft:village");pickerValues=list;
            } else if(kind.equals("advancements") && targetType().equals("ADVANCEMENT")) {
                pickerValues=values.stream().map(value->{
                    var parts=value.split(" · ",2);
                    return parts[0]+" · "+NpcLabels.advancement(parts[0],parts.length>1?parts[1]:parts[0]);
                }).toList();
            }
        }
    }
    private boolean audioPicker() {return picker.equals("nodeSound") || picker.equals("optionSound");}
    private NpcConfig.Option multiOffer() {
        if(!picker.equals("bindQuest")) return null;
        var o=c.dialogue.get(node).options.get(opt);
        return o.action.equals("ACCEPT")?o:null;
    }
    private boolean modelPicker() {return picker.equals("geo") || picker.equals("vanilla");}
    private int listRight() {return x+w-5-(modelPicker()?Math.min(185,w/3):0);}
    private String pickName(String value) {
        var offer=multiOffer();
        if(offer!=null) {
            int index=offer.taskIds().indexOf(value.split(" · ",2)[0]);
            return (index<0?"□  ":"◆ "+(index+1)+"  ")+value;
        }
        if(picker.equals("followUp") && value.isEmpty()) return tr("qiying.picker.no_automatic_follow_up");
        if(picker.equals("category")) return NpcLabels.category(value);
        if(picker.equals("prerequisite") && value.isEmpty()) return tr("qiying.picker.no_prerequisite_open");
        if(picker.equals("chapter") || picker.equals("chapterFilter") || picker.equals("prerequisite")) return chapterName(value);
        if(picker.startsWith("intro") && value.isEmpty()) return tr("qiying.dialogue.use_existing_opening");
        if(value.equals("@steve")) return tr("qiying.ui.steve");
        if(value.isBlank()) return picker.equals("held")?tr("qiying.picker.any_main_hand_item"):picker.equals("handover")?tr("qiying.picker.any_turn_in_action_on_this"):picker.equals("idle")?tr("qiying.picker.clear_idle_selection"):picker.equals("next")?tr("qiying.dialogue.end_dialogue"):audioPicker()?tr("qiying.picker.no_sound"):tr("qiying.motion.none");
        if(peoplePicker()) return pickerLocations.get(value)+"  "+npcNames.get(value)
            +(profile.toString().equals(value)?tr("qiying.picker.current"):"")+"  ·  "+NpcConfig.text(value,8);
        if(picker.equals("handover")) return value.split(" · ",2)[1]+"  ·  "+NpcConfig.text(value,8);
        if(picker.equals("target") && goalEdit.type.equals("ADVANCEMENT") && value.contains(" · ")) {
            var parts=value.split(" · ",2);
            return parts[1]+"  ·  "+parts[0];
        }
        if(picker.equals("idle")) return (NpcConfig.sequence(c.idle).contains(value)?"◆ ":"□ ")+display(value);
        String label=switch(picker) {
            case "held","rewardItem" -> NpcLabels.item(value);
            case "vanilla" -> NpcLabels.entity(value);
            case "geo" -> NpcLabels.model(value);
            case "target","killArea" -> switch(targetType()) {
                case "KILL" -> NpcLabels.entity(value);
                case "ITEM","CRAFT" -> NpcLabels.item(value);
                case "CLICK","PLACE","BREAK" -> NpcLabels.block(value);
                case "QUEST","ADVANCEMENT" -> value;
                default -> NpcLabels.place(value,targetType().equals("BIOME"));
            };
            default -> LocalPack.label(value,display(value));
        };

        return (value.startsWith(LocalPack.NS+":")?tr("qiying.picker.local")+" ":"")+label+(label.equals(value)?"":"  ·  "+value);
    }
    private void picker() {
        boolean sound=audioPicker();
        int right=listRight();
        button(x+4,y+40,48,19,picker.equals("idle") || multiOffer()!=null?tr("qiying.picker.done"):tr("qiying.ui.back"),this::onClose);
        var box=RpgUi.input(x+57,y+41,right-x-57-(sound?108:0),17,tr("qiying.picker.search_assets"));
        box.setMaxLength(220);box.setValue(filter);box.setHint(Component.literal(sound?tr("qiying.picker.search_sounds_click_to_preview"):tr("qiying.picker.search_by_name_or_id")));
        box.setResponder(s -> { filter=s; pickPage=0; }); addRenderableWidget(box);
        if(sound) {
            button(right-105,y+40,49,19,tr("qiying.picker.stop"),this::stopAudio);
            button(right-53,y+40,53,19,tr("qiying.picker.use"),()->{
                if(candidate.isBlank()) {status=tr("qiying.picker.click_to_preview_select_no_sound");return;}
                setSound(candidate);
            });
        }
        var localFirst=Comparator.comparing((String v)->!v.startsWith(LocalPack.NS+":")).thenComparing(v->v);
        pickerValues = switch (picker) {
            case "category" -> {var values=new ArrayList<>(categories.keySet());values.addFirst("");yield values;}
            case "chapter","chapterFilter","prerequisite" -> {
                var list=new ArrayList<String>();
                if(picker.equals("chapterFilter")) list.add(QuestCatalog.ALL);
                for(var ch:chapters) if(!picker.equals("prerequisite") || ch!=chapters.get(chapterIndex)) list.add(ch.id);
                if(picker.equals("prerequisite")) list.addFirst(""); else list.add("");
                yield list;
            }
            case "geo" -> GeckoLibCache.getBakedModels().keySet().stream()
                .filter(id->!id.equals(NpcClient.PLAYER_WIDE) && !id.equals(NpcClient.PLAYER_SLIM))
                .map(Object::toString).sorted(localFirst).toList();
            case "vanilla" -> {var list=new ArrayList<>(VisualAssets.entities());list.addFirst("@steve");yield list;}
            case "target","killArea" -> switch(targetType()) {
                case "KILL" -> VisualAssets.entities();
                case "CLICK","PLACE","BREAK" -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString).filter(v->!v.equals("minecraft:air")).sorted().toList();
                case "QUEST" -> c.quests.stream().filter(q->q!=c.quests.get(quest)).map(q->q.id+" · "+q.title).toList();
                case "ITEM","CRAFT" -> net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream().map(Object::toString).filter(v->!v.equals("minecraft:air")).sorted().toList();
                case "BIOME" -> minecraft.level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME).keySet().stream().map(Object::toString).sorted().toList();
                case "STRUCTURE" -> List.of("#minecraft:village");
                default -> List.of();
            };
            case "recipient","handover" -> List.of();
            case "held","rewardItem" -> {
                var items=new ArrayList<>(net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream()
                    .map(Object::toString).filter(v->!v.equals("minecraft:air")).sorted().toList());
                if(picker.equals("held")) items.addFirst("");yield items;
            }
            case "nodeSound","optionSound" -> {
                var list=new ArrayList<>(minecraft.getSoundManager().getAvailableSounds().stream().map(Object::toString).sorted(localFirst).toList());
                list.addFirst(""); yield list;
            }
            case "animation","texture" -> VisualAssets.candidates(c.geometry,picker.equals("texture"),false);
            case "nodeMotion","optionMotion","finale" -> actionValues();
            case "introNew","introActive","introDone","opening","next","linkQuest","hunt" -> {
                var list=new ArrayList<>(c.dialogue.stream().map(n->n.id+" · "+n.text.replace((char)10,' ')).toList());
                if(picker.equals("next") || picker.startsWith("intro")) list.addFirst(""); yield list;
            }
            case "gate" -> c.quests.stream().filter(q->java.util.stream.IntStream.range(0,condition.questCount())
                .noneMatch(i->(addingGate || i!=gateIndex) && q.id.equals(condition.condition(i).gate))).map(q->q.id+" · "+q.title).toList();
            case "followUp" -> {
                var values=new ArrayList<String>();values.add("");
                for(var q:c.quests) if(q!=c.quests.get(quest)) values.add(q.id+" · "+q.title);
                yield values;
            }
            case "bindQuest","openingTask" -> c.quests.stream().map(q->q.id+" · "+q.title).toList();
            default -> { var list=new ArrayList<>(NpcClient.motions(c.visual())); list.addFirst(""); yield list; }
        };
        if(modelPicker()) preview(right+4,x+w-2);
        addRenderableOnly((g,mx,my,t) -> {
            var list=matches(pickerValues); int per=pickPer(); int start=Math.min(pickPage,Math.max(0,(list.size()-1)/per))*per;
            for(int i=start;i<Math.min(start+per,list.size());i++) {
                int yy=y+62+(i-start)*16; boolean hover=mx>=x+5 && mx<right && my>=yy && my<yy+15;
                var value=list.get(i);
                var offer=multiOffer();
                boolean selected=offer!=null?offer.taskIds().contains(value.split(" · ",2)[0]):!candidate.isEmpty() && candidate.equals(value);
                g.fill(x+5,yy,right,yy+15,selected?0xff285647:hover?0xfff9e8bc:i%2==0?RpgUi.PANEL:RpgUi.PANEL_DARK);
                String label=pickName(value);
                int textX=x+9;
                if(picker.equals("rewardItem")) {
                    g.renderItem(NpcConfig.stack(value,1),textX,yy);
                    textX+=19;
                }
                g.drawString(font,font.plainSubstrByWidth(label,right-textX-5),textX,yy+4,selected?RpgUi.IVORY:hover?GOLD:RpgUi.TEXT,false);
                if(hover && font.width(label)>right-textX-5) setTooltipForNextRenderPass(Component.literal(label));
            }
            if(list.isEmpty()) RpgUi.center(g,picker.equals("bindQuest") && c.quests.isEmpty()?tr("qiying.picker.create_a_quest_on_the_quests"):tr("qiying.picker.no_matches"),(x+right)/2,y+68,GOLD);
        });
        button(x+1,height-26,22,20,"‹",() -> pickPage=Math.max(0,pickPage-1));
        button(x+26,height-26,22,20,"›",() -> pickPage=Math.min(Math.max(0,(matches(pickerValues).size()-1)/pickPer()),pickPage+1));
    }
    private void setSound(String value) {
        var n=c.dialogue.get(node);
        NpcConfig.Line line=picker.equals("nodeSound")?n:n.options.get(opt);
        line.sound=value;resetPicker();change();relayout();
    }
    private List<String> pickerValues=List.of();
    private List<String> lastValues,filtered;
    private String lastFilter;
    private List<String> matches(List<String> values) {
        if(filter.isBlank()) return values;
        if(values!=lastValues || !filter.equals(lastFilter)) {
            lastValues=values; lastFilter=filter;
            String query=filter.toLowerCase(Locale.ROOT);
            filtered=values.stream().filter(s->pickName(s).toLowerCase(Locale.ROOT).contains(query) || s.toLowerCase(Locale.ROOT).contains(query)).toList();
        }
        return filtered;
    }
    private int pickPer() { return Math.max(1,(height-y-94)/16); }
    @Override public boolean mouseClicked(double mx,double my,int b) {
        if(saving) return true;
        if(b==0 && overHandPreview(mx,my)) {draggingHands=true;setFocused(null);return true;}
        if (backpack==null && confirm==null && !picker.isEmpty() && !picker.equals("preset") && b==0 && mx>=x+5 && mx<listRight() && my>=y+62 && my<y+62+pickPer()*16) {
            var list=matches(pickerValues); int i=Math.min(pickPage,Math.max(0,(list.size()-1)/pickPer()))*pickPer()+(int)(my-y-62)/16;
            if(i<list.size()) {
                var value=list.get(i);
                switch(picker) {
                    case "category" -> {var q=c.quests.get(quest);q.category=value;q.marker=-1;}
                    case "chapterFilter" -> {showChapter(value);return true;}
                    case "prerequisite" -> chapters.get(chapterIndex).prerequisite=value;
                    case "chapter" -> {
                        c.quests.get(quest).chapter=value;
                        if(!chapterFilter.equals(QuestCatalog.ALL)) chapterFilter=value;
                    }
                    case "geo","vanilla" -> {tryModel(value);return true;}
                    case "nodeSound","optionSound" -> {
                        if(value.isBlank()) {setSound("");return true;}
                        stopAudio();candidate=value;audition=NpcClient.sound(value);
                        status=audition==null?tr("qiying.picker.sound_unavailable"):tr("qiying.picker.preview_sound")+" · "+pickName(value);
                        return true;
                    }
                    case "target" -> {
                        var parts=value.split(" · ",2);
                        goalEdit.target=parts[0];
                        if(parts.length>1 && goalEdit.type.equals("ADVANCEMENT")) npcNames.put("adv:"+parts[0],parts[1]);
                        if(parts.length>1 && goalEdit.type.equals("QUEST")) npcNames.put("quest:"+parts[0],parts[1]);
                    }
                    case "killArea" -> goalEdit.areaId=value;
                    case "held" -> goalEdit.held=value;
                    case "rewardItem" -> itemSelection.accept(value);
                    case "recipient" -> {
                        var q=c.quests.get(quest); q.npcOnly=true;
                        String id=value.split(" · ",2)[0];
                        if(!q.recipient.equals(id)) q.option="";
                        q.recipient=id;
                    }
                    case "handover" -> {
                        var q=c.quests.get(quest);
                        var parts=value.split(" · ",2);q.option=parts[0];
                        if(parts.length>1) npcNames.put(q.option,parts[1]);
                    }
                    case "gate" -> {
                        String id=value.split(" · ",2)[0];
                        if(addingGate) {gateIndex=condition.questCount();condition.addGate(id);}
                        else condition.condition(gateIndex).gate=id;
                        page=0;
                    }
                    case "texture" -> c.texture=value;
                    case "animation" -> { c.animation=value; NpcClient.syncMotions(c); dummy=null; previewMotion=""; }
                    case "linkQuest","hunt" -> {
                        var target=c.node(value.split(" · ",2)[0]);
                        String error=picker.equals("hunt")?NpcEdits.hunt(c,target,c.quests.get(quest)):NpcEdits.link(target,c.quests.get(quest));
                        if(!error.isEmpty()) {status=error;return true;}
                        tab=3;node=c.dialogue.indexOf(target);nodeScroll=node;
                        opt=-1;showOptions=true;optionScroll=target.options.size();page=0;
                    }
                    case "followUp" -> c.quests.get(quest).followUp=value.split(" · ",2)[0];
                    case "openingTask" -> c.openingQuest=value.split(" · ",2)[0];
                    case "introNew" -> c.openingNew=value.split(" · ",2)[0];
                    case "introActive" -> c.openingActive=value.split(" · ",2)[0];
                    case "introDone" -> c.openingDone=value.split(" · ",2)[0];
                    case "opening" -> c.opening=value.split(" · ",2)[0];
                    case "next" -> c.dialogue.get(node).options.get(opt).next=value.split(" · ",2)[0];
                    case "bindQuest" -> {
                        String id=value.split(" · ",2)[0];
                        var offer=multiOffer();
                        if(offer==null) c.dialogue.get(node).options.get(opt).bindTasks(List.of(id));
                        else {
                            var ids=new ArrayList<>(offer.taskIds());
                            if(!ids.remove(id)) ids.add(id);
                            offer.bindTasks(ids);
                            change();
                            status=ids.isEmpty()?tr("qiying.picker.select_at_least_one_quest"):offer.conditionCount()>0?tr("qiying.picker.check_the_existing_display_conditions_they"):tr("qiying.picker.click_again_to_deselect_tracks_last");
                            return true;
                        }
                    }
                    case "nodeMotion" -> c.dialogue.get(node).motion=value;
                    case "optionMotion" -> c.dialogue.get(node).options.get(opt).motion=value;
                    case "finale" -> { if(!value.isEmpty() && NpcConfig.sequence(c.finale).size()<8) c.finale=c.finale.isBlank()?value:c.finale+","+value; }
                    case "idle" -> {
                        var selectedClips=new ArrayList<>(NpcConfig.sequence(c.idle));
                        if(value.isEmpty()) selectedClips.clear();
                        else if(!selectedClips.remove(value)) {
                            if(selectedClips.size()>=8) {status=tr("qiying.picker.select_up_to_8_idle_animations");return true;}
                            selectedClips.add(value);
                        }
                        c.idle=String.join(",",selectedClips);previewMotion="";change();
                        status=tr("qiying.dialogue.selected")+" "+selectedClips.size()+" "+tr("qiying.picker.8_click_done_to_return");return true;
                    }
                    case "walk" -> c.walk=value;
                    case "ride" -> c.ride=value;
                    case "attack" -> c.attack=value;
                }
                if (picker.equals("preview") || picker.equals("idle") || picker.equals("walk") || picker.equals("ride") || picker.equals("attack")) previewMotion=value;
                if (!picker.equals("preview")) change(); resetPicker(); relayout(); return true;
            }
        }
        return super.mouseClicked(mx,my,b);
    }
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        if(draggingHands && button==0) {
            handYaw=(handYaw-(float)dx*1.5f)%360;
            handPitch=Math.clamp(handPitch+(float)dy*.7f,-55,55);
            return true;
        }
        return super.mouseDragged(mx,my,button,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int button) {
        if(button==0 && draggingHands) {draggingHands=false;return true;}
        return super.mouseReleased(mx,my,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(backpack!=null || confirm!=null || renameDraft!=null || picker.equals("preset")) return false;
        if(editingHands && picker.isEmpty()) {
            if(overHandPreview(mx,my)) handZoom=Math.clamp(handZoom+(float)dy*.15f,.3f,3);
            return true;
        }
        if(longText!=null && longText.isMouseOver(mx,my)) return longText.mouseScrolled(mx,my,dx,dy);
        if(dy!=0 && mx>=x && mx<=x+w && my>y+35 && my<height-28) {
            int dir=dy>0?-1:1;
            if(!picker.isEmpty()) pickPage=Math.clamp(pickPage+dir,0,Math.max(0,(matches(pickerValues).size()-1)/pickPer()));
            else if(managingChapters) {chapterScroll+=dir;relayout();}
            else if((tab==4 || tab==3) && !subpage()) {
                if(mx<x+directoryWidth) scrollDirectory(dir);
                else if(tab==4 && taskPart==1) {goalScroll+=dir;relayout();}
                else if(tab==3 && !c.dialogue.isEmpty() && (w>=542 || showOptions) && mx>=optionX && opt<0) {
                    optionScroll+=dir; relayout();
                }
            } else if(!commands) {page+=dir;relayout();}
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    private boolean validIds(NpcConfig.Reward reward,String source) {
        for(int i=0;i<reward.size();i++) {
            if(!RewardItems.valid(minecraft.level.registryAccess(),reward.entry(i).item)) {
                status=tr("qiying.validation.reward", (i+1), source);return false;
            }
        }
        if(!reward.advancement.isBlank() && NpcConfig.id(reward.advancement).isEmpty()) {
            status=tr("qiying.validation.invalid_advancement_reward_id")+" · "+source;return false;
        }
        return true;
    }
    private String draftJson() {
        if(!submittedCatalogue.equals(originalCatalogue)) return NpcConfig.JSON.toJson(new NpcNetwork.Draft(catalog,c,chapters,categories));
        // Omit global data entirely when editing only this character.
        var tasks=c.quests;
        c.quests=List.of();
        try {return NpcConfig.JSON.toJson(new NpcNetwork.Draft(catalog,c,null,null));}
        finally {c.quests=tasks;}
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if(saving) return true;
        if(skinInput!=null && skinInput.isFocused() && (key==org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key==org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)) {
            fetchSkin();return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean charTyped(char ch,int mods) {return saving || super.charTyped(ch,mods);}
    private void save() {
        if(saving) return;
        if(skinRequest!=null) {status=tr("qiying.validation.wait_for_the_skin_or_press");return;}
        if(!RewardItems.validInventory(minecraft.level.registryAccess(),c)) {rejected("qiying.bad_inventory");return;}
        for(var stat:c.attributes) {
            var attr=net.minecraft.resources.ResourceLocation.tryParse(stat.id.trim());
            if(attr==null || !net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.containsKey(attr)) {status=tr("qiying.validation.invalid_attribute_id")+" · "+stat.id;return;}
        }
        Set<String> ids=new HashSet<>();
        c.quests.forEach(q->ids.add(q.id));
        for(var n:c.dialogue) if(!n.validGates(ids) || n.options.stream().anyMatch(o->!o.validGates(ids))) {
            status=n.id+" · "+tr("qiying.validation.select_a_state_for_every_condition");return;
        }
        for(var n:c.dialogue) for(var o:n.options) {
            if(!o.validTasks(ids)) {
                status=n.id+" · "+o.label+" "+tr("qiying.validation.no_quest_linked");return;
            }
        }
        for(var q:c.quests) {
            if(q.recipient.equals(profile.toString()) && !q.option.isEmpty() && QuestCatalog.option(c,q.option)==null) {
                status=q.title+" · "+tr("qiying.validation.turn_in_choice_removed_select_another");return;
            }
            Set<String> keys=new HashSet<>();
            for(var g:q.goals) {
                if(!keys.add(g.key())) {status=q.title+" · "+tr("qiying.validation.duplicate_goal_combine_counts");return;}
                if(g.deadline()) {
                    if(g.timeValue<1) {status=q.title+" · "+tr("qiying.validation.time_limit_must_be_at_least");return;}
                    continue;
                }
                if(g.type.equals("KILL") && !g.killArea.equals("ANY") && !g.killPoint() && g.areaId.isBlank()) {
                    status=q.title+" · "+tr("qiying.validation.enter_a_biome_or_structure_for");return;
                }
                if(g.waiting() && g.timeValue<1) {status=q.title+" · "+tr("qiying.validation.wait_duration_or_day_must_be");return;}
                if(!g.waiting() && !g.type.equals("POSITION") && g.target.isBlank()) {status=q.title+" · "+tr("qiying.validation.select_a_goal_first");return;}
            }
        }
        for(var n:c.dialogue) for(var o:n.options) {
            if(!NpcActions.valid(o.commands)) {rejected("qiying.bad_command");return;}
            if(!validIds(o.reward,n.id+" · "+o.label)) return;
        }
        var titles=new HashSet<>(QuestCatalog.RESERVED_CHAPTERS);
        for(var ch:chapters) {
            ch.clean();
            if(ch.title.isBlank() || !titles.add(ch.title)) {status=tr("qiying.validation.enter_a_unique_chapter_name");return;}
        }
        if(!QuestCatalog.validDependencies(c.quests,chapters)) {status=tr("qiying.validation.check_for_missing_or_circular_chapters");return;}
        submittedCatalogue=catalogueJson();
        if(!submittedCatalogue.equals(originalCatalogue)) for(var q:c.quests) {
            if(!NpcActions.valid(q.commands)) {rejected("qiying.bad_command");return;}
            if(!validIds(q.reward,q.title)) return;
            if(NpcNetwork.modifiedUtfLength(NpcConfig.JSON.toJson(q))>64000) {status=tr("qiying.validation.quest_data_too_large")+" · "+q.title;return;}
        }
        String json=draftJson();
        if(json.length()>NpcNetwork.MAX_EDITOR) {status=tr("qiying.validation.quest_list_too_large");return;}
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("beginSave",entity,uuid,rev,""));
        NpcNetwork.chunks(json,19000,part->PacketDistributor.sendToServer(new NpcNetwork.ToServer("moreSave",entity,uuid,rev,part)));
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("save",entity,uuid,rev,"")); submitted=json; saving=true; status=tr("qiying.validation.waiting_for_server");
    }

    @Override public void tick() { if (dummy!=null) dummy.tickCount++; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        RpgUi.desk(g,width,height);
        RpgUi.frame(g,x-2,y-3,w+4,height-y-1);
        RpgUi.art(g,"seal",x+3,y,14,14,16,16);
        g.drawString(font,title,x+20,y+3,GOLD,false);
        String heading=picker.equals("hunt")?tr("qiying.picker.hunt"):picker.equals("linkQuest")?tr("qiying.picker.pick_node_for_acceptance_and_turn"):picker.equals("preset")?tr("qiying.preset.character_gallery"):picker.isEmpty()?"◆  "+TABS[tab]:tr("qiying.picker.assets")+"  ·  "+(pickPage+1)+" / "+Math.max(1,(matches(pickerValues).size()+pickPer()-1)/pickPer());
        heading=switch(picker) {
            case "backpack" -> tr("qiying.item.from_inventory");
            case "bindQuest" -> multiOffer()==null?tr("qiying.picker.pick_turn_in_quest"):tr("qiying.picker.accept_multiple_selected")+" "+multiOffer().taskIds().size()+" "+tr("qiying.ai.entries")+"  "+(pickPage+1)+"/"+Math.max(1,(matches(pickerValues).size()+pickPer()-1)/pickPer());
            case "attack" -> tr("qiying.ai.attack_animation");
            case "category" -> tr("qiying.picker.pick_category");
            case "openingTask" -> tr("qiying.picker.pick_opening_quest");
            case "followUp" -> tr("qiying.picker.auto_accept_on_completion");
            case "introNew","introActive","introDone" -> tr("qiying.picker.pick_opening_node");
            case "chapter" -> tr("qiying.picker.assign_chapter");
            case "chapterFilter" -> tr("qiying.picker.filter_by_chapter");
            case "prerequisite" -> tr("qiying.picker.pick_prerequisite");
            default -> heading;
        };
        int space=Math.max(1,w-font.width(title)-31);
        RpgUi.fit(g,heading,x+w-Math.min(space,font.width(heading))-7,y+3,space,RpgUi.MINT);
        g.fill(x+3,height-30,x+w-3,height-29,RpgUi.EDGE);
        int from=x+(picker.isEmpty()?88:52), until=x+w-161;
        if(renameDraft!=null || confirm!=null || tab==3 || tab==4) from=x+(picker.isEmpty()?5:52);
        if(subpage() && picker.isEmpty()) from=x+(editingHands?6:88);
        if(renameDraft!=null || confirm!=null) until=x+w-8;
        if(until>from) {
            RpgUi.fit(g,status,from,height-20,until-from,saving?GOLD:dirty?0xff91251d:RpgUi.MINT);
            if(font.width(status)>until-from && mx>=from && mx<until && my>=height-27) setTooltipForNextRenderPass(Component.literal(status));
        }
    }
}
