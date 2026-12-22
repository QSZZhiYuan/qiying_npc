package cn.qszzhiyuan.qiying_npc;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.cache.GeckoLibCache;

import java.util.*;
import java.util.function.*;

final class NpcEditorScreen extends Screen {
    private static final int GOLD = RpgUi.GOLD;
    private static final String[] TABS = {"主页", "AI", "物品栏", "对话", "全局任务", "阵营", "生成"};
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
    private boolean editingHands,offhand,draggingHands;
    private float handYaw,handPitch,handZoom=1;
    private NpcConfig fitting;
    private String candidate="";
    private long clickAt;
    private NpcConfig.Line condition;
    private NpcConfig.Goal goalEdit;
    private NpcConfig.Option effects;
    private boolean commands;
    private final boolean allowConsole;
    private int goalScroll;
    private net.minecraft.client.resources.sounds.SimpleSoundInstance audition;
    private final Map<String,String> npcNames=new HashMap<>();
    private final Map<String,String> pickerLocations=new HashMap<>();
    private boolean subpage() { return editingHands || commands || questDisplay || editingStats || openingRules || condition!=null || goalEdit!=null || effects!=null || dialogueSettings || rewardEdit!=null; }
    private void resetPicker() {
        stopAudio(); itemSelection=null; backpack=null; fitting=null; candidate=""; picker=""; clickAt=0; filter=""; dummy=null;
    }
    private void stopAudio() { if(audition!=null) {minecraft.getSoundManager().stop(audition); audition=null;} }
    @Override public void removed() { stopAudio(); }
    private String submitted,originalCatalogue,submittedCatalogue;
    private String catalogueJson() {return NpcConfig.JSON.toJson(List.of(c.quests,chapters,categories));}
    void refreshed(int id,NpcNetwork.Editor fresh) {
        if(!saving) return;
        var screen=new NpcEditorScreen(id,fresh);
        screen.tab=tab;screen.status="已保存 NPC，并同步最新任务目录";
        minecraft.setScreen(screen);
    }

    NpcEditorScreen(int entity, NpcNetwork.Editor data) {
        super(Component.literal("祈樱 · NPC 编辑器")); this.entity = entity; uuid = data.uuid(); rev = data.revision(); c = data.config();
        profile=data.profile(); catalog=data.catalog(); chapters=data.chapters();categories=data.categories(); npcNames.putAll(data.names());
        if(c.legacyGreeting()) c.dialogue.getFirst().text="";
        allowConsole=data.allowConsole();
        originalCatalogue=catalogueJson();
    }
    void resetDone() { status="已复位，路线设置保持不变"; }
    void saved(NpcNetwork.Saved result) {
        boolean unchanged=saving && submittedCatalogue.equals(catalogueJson()) && draftJson().equals(submitted);
        originalCatalogue=submittedCatalogue;
        rev=result.npc();catalog=result.catalog();
        entity=result.entity();uuid=result.uuid();
        if(unchanged) {status="已保存到世界";dirty=false;}
        else if(dirty) status="仍有未保存的改动";
        saving=false;
    }
    void rejected(String key) { saving = false; status = Component.translatable(key).getString(); }
    private void relayout() { rebuilding = true; clearWidgets(); setFocused(null); init(); rebuilding = false; }
    private void change() { dirty=true; status = "有未保存的改动"; }
    private void nav(Runnable operation) { operation.run(); page = 0; relayout(); }
    @Override protected void init() {
        w = Math.min(760, width - 12); x = (width - w) / 2; y = 7;
        longText=null;
        if(confirm!=null) {confirmation();return;}
        if(renameDraft!=null) {renameScreen();return;}
        var names = TABS.length;
        for (int i = 0; i < names; i++) {
            int idx = i, l = x + i*w/names, r = x + (i+1)*w/names;
            button(l+1,y+16,r-l-2,19,(tab==i ? "◆ " : "") + TABS[i], () -> nav(() -> { tab=idx; editingHands=questDisplay=managingChapters=editingStats=openingRules=choosingType=false; resetPicker(); dialogueSettings=false;rewardEdit=null;trade=-1;condition=null;effects=null;commands=false;goalEdit=null; }));
        }
        boolean preview = (tab == 0 || tab == 1 && !editingStats) && w >= 300 && picker.isEmpty();
        formW = preview ? w - Math.min(145,w/3) : w;
        button(x+w-158,height-26,51,20,"复位",()->{
            if(saving) return;
            PacketDistributor.sendToServer(new NpcNetwork.ToServer("reset",entity,uuid,rev,""));
        }).setTooltip(Tooltip.create(Component.literal("立即回到原位。个人路线回 A 点，保留任务进度和路线。")));
        button(x+w-105,height-26,51,20,"保存",this::save);
        button(x+w-52,height-26,51,20,(!picker.isEmpty() || subpage() || managingChapters)?"返回":"关闭",this::onClose);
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
            if (lw != 0) addRenderableOnly((g,mx,my,t) -> g.drawString(font,font.plainSubstrByWidth(row.label,lw-8),x+8,yy+6,RpgUi.TEXT,false));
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
                default -> "史蒂夫";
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
            String hint=picker.isEmpty()?(previewMotion.isBlank()?"移动鼠标旋转":display(previewMotion)):"单击预览  双击选用";
            RpgUi.center(g,font.plainSubstrByWidth(hint,rr-xx-6),(xx+rr)/2,bottom-14,RpgUi.MINT);
        });
    }
    private Button button(int x,int y,int w,int h,String caption,Runnable run) {
        return addRenderableWidget(RpgUi.button(x,y,w,h,caption,run));
    }
    private void row(String label,ObjIntConsumer<int[]> draw) { rows.add(new Row(label,draw)); }
    private void act(String text,Runnable r) { row("",(p,y) -> button(p[0],y,p[1],19,text,r)); }
    private void info(String text) { row("",(p,y) -> addRenderableOnly((g,mx,my,t) -> g.drawString(font,font.plainSubstrByWidth(text,p[1]),p[0],y+6,GOLD,false))); }
    private void field(String label, Supplier<String> get, Consumer<String> set, int max) {
        row(label,(p,y) -> {
            var box = RpgUi.input(p[0],y+1,p[1],17,label);
            box.setMaxLength(max); box.setValue(get.get()); box.setResponder(s -> { if (!rebuilding) { set.accept(s); change(); } }); addRenderableWidget(box);
        });
    }
    private void num(String label,IntSupplier get,IntConsumer set) { field(label,() -> Integer.toString(get.getAsInt()),s -> { try { set.accept(Integer.parseInt(s)); } catch (NumberFormatException ignored) {} },10); }
    private void decimal(String label,DoubleSupplier get,DoubleConsumer set) { field(label,() -> Double.toString(get.getAsDouble()),s -> { try { double value = Double.parseDouble(s); if (Double.isFinite(value)) set.accept(value); } catch (NumberFormatException ignored) {} },12); }
    private void flag(String label,BooleanSupplier get,Consumer<Boolean> set) { row(label,(p,y) -> button(p[0],y,p[1],19,get.getAsBoolean()?"开启":"关闭",() -> { set.accept(!get.getAsBoolean()); change(); relayout(); })); }
    private void cycle(String label,Supplier<String> get,Consumer<String> set,String[] values,String[] captions) {
        row(label,(p,y) -> {
            int i=Math.max(0,Arrays.asList(values).indexOf(get.get()));
            button(p[0],y,p[1],19,captions[i]+"  ›",() -> { set.accept(values[(i+1)%values.length]); change(); relayout(); });
        });
    }
    private void pick(String key) { resetPicker(); picker=key; pickPage=0; relayout(); }
    static String display(String value) {
        return switch(value) {
            case "@bow" -> "鞠躬"; case "@hop" -> "轻跳"; case "@walk" -> "原地行走";
            case "attack","animation.steve.attack" -> "攻击";
            case "animation.steve.sit" -> "坐下"; case "idle" -> "待机"; case "walk" -> "行走"; case "run" -> "奔跑";
            case "talk" -> "交谈"; case "interact" -> "互动"; case "lean_wall" -> "倚墙";
            case "salute" -> "敬礼"; case "repair" -> "修理"; case "present" -> "展示"; case "sit" -> "坐下";
            case "" -> "无"; default -> value;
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
        workspacePanel(x,top,gw,bottom-top,"角色图鉴");
        button(x+gw-56,top+3,48,16,"返回",this::onClose);
        for(int i=0;i<presets.length;i++) {
            var preset=presets[i];
            int px=x+pad+(i%columns)*cellW, py=top+24+(i/columns)*cellH;
            String caption=cellW<112?preset.name.replace("长耳精灵 · ","精灵").replace("机械师 · 奥托","机械师Ⅰ").replace("机械师 · 马可","机械师Ⅱ"):preset.name;
            var tile=addRenderableWidget(RpgUi.portrait(px,py,cellW-gap,cellH-3,
                (preset.geometry.equals(candidate)?"◆ ":"")+caption,()->tryModel(preset.geometry),
                QiyingNpc.id(preset.portrait)));
            tile.setTooltip(Tooltip.create(Component.literal(preset.name)));
        }
        preview(x+gw+4,x+w-2);
    }
    private void identity(boolean name) {
        row("",(p,yy)->{
            workspaceLabel(p[0],yy+5,name?"名字":"称号");
            workspaceField(p[0]+27,yy,p[1]-84,name?"名字":"称号",()->name?c.name:c.title,
                v->{if(name)c.name=v;else c.title=v;},name?64:60)
                .setTooltip(Tooltip.create(Component.literal("颜色码 &0–&9、&a–&f，&r 恢复默认色。示例：&6旅人")));
            boolean hidden=name?c.hideName:c.hideTitle;
            button(p[0]+p[1]-54,yy,54,18,hidden?"◆ 已隐藏":"隐藏",()->{
                if(name)c.hideName=!hidden;else c.hideTitle=!hidden; change(); relayout();
            });
        });
    }
    private void home() {
        identity(true);identity(false);
        row("",(p,yy)->{
            String[] keys={"preset","vanilla","geo"}, caps={"预设模型","注册生物","自定义模型"};
            for(int i=0;i<3;i++) {
                int idx=i;
                button(p[0]+i*p[1]/3,yy,p[1]/3-2,19,caps[i],()->pick(keys[idx]));
            }
        });
        row("",(p,yy)->{
            button(p[0],yy,p[1]/2-2,19,"刷新本地资源",()->{
                status="正在重新加载资源";
                minecraft.reloadResourcePacks().thenRunAsync(()->{status="已刷新本地资源";dummy=null;relayout();},minecraft);
            });
            button(p[0]+p[1]/2,yy,p[1]/2,19,"删除此 NPC",()->{
                if(saving) return;
                askDelete("永久移除当前 NPC「"+NpcText.plain(c.name)+"」并放弃未保存的编辑？原件或唯一实例将停止自然生成。其他实例保留。",()->{
                    PacketDistributor.sendToServer(new NpcNetwork.ToServer("delete",entity,uuid,rev,""));
                    status="正在移除 NPC";relayout();
                });
            });
        });
        decimal("模型缩放 0.1–20",()->c.modelScale,v->c.modelScale=Math.clamp(v,.1,20));
        if (c.appearance.equals("vanilla")) { field("生物编号",() -> c.vanilla,s -> c.vanilla=s,220); info("可选原版及其他模组注册的生物外观"); }
        if (c.appearance.equals("geo")) {
            field("模型资源",() -> c.geometry,s -> c.geometry=s,220);
            field("动画资源可留空",() -> c.animation,s -> c.animation=s,220); field("贴图资源可留空",() -> c.texture,s -> c.texture=s,220);
            act("按模型名重新匹配",()->{NpcClient.associate(c,c.geometry); dummy=null; previewMotion=""; change(); relayout();});
            act("候选贴图 · "+(c.texture.isBlank()?"未匹配":c.texture),()->pick("texture"));
            act("候选动作文件 · "+(c.animation.isBlank()?"未匹配":c.animation),()->pick("animation"));
        }


        decimal("名牌偏移（格）",()->c.nameOffset,v->c.nameOffset=v);
        info("自动贴合模型高度，正数上移，负数下移");
        flag("显示 Boss 血条",() -> c.boss,v -> c.boss=v);
        cycle("血条颜色",() -> c.color,v -> c.color=v,new String[]{"PURPLE","PINK","BLUE","RED","GREEN","YELLOW","WHITE"},new String[]{"紫","粉","蓝","红","绿","黄","白"});
    }
    private void statForm() {
        act("＋ 添加属性   "+c.attributes.size()+" / 32",()->{
            if(c.attributes.size()>=32) return;
            c.attributes.add(new NpcConfig.Stat());change();page=Integer.MAX_VALUE;relayout();
        });
        info("属性 ID  /  加成值  /  类型。数值 +3 增加 3 点，百分比 20 增加 20%。");
        for(var stat:c.attributes) row("",(p,yy)->{
            int l=p[0], end=l+p[1], dw=Math.clamp(p[1]/5,53,110), idWidth=p[1]-dw-105;
            var id=workspaceField(l,yy,idWidth,"属性 ID",()->stat.id,v->stat.id=v,220);
            id.setTooltip(Tooltip.create(Component.literal("例如 minecraft:generic.attack_damage。负数为减益。")));
            var value=workspaceField(l+idWidth+3,yy,dw,"加成值",()->Double.toString(stat.value),v->{
                try {stat.value=Double.parseDouble(v);}catch(NumberFormatException ignored){stat.value=0;}
            },14);
            value.setFilter(v->v.matches("-?[0-9]*([.][0-9]*)?"));
            button(end-98,yy,54,18,stat.percent?"百分比 %":"数值 +",()->{stat.percent=!stat.percent;change();relayout();});
            button(end-41,yy,41,18,"删除",()->askDelete("移除属性「"+stat.id+"」？",()->{c.attributes.remove(stat);change();relayout();}));
        });
    }
    private void ai() {
        cycle("伤害保护",()->c.protection,v->c.protection=v,new String[]{"NORMAL","INVINCIBLE","PLAYERS"},
            new String[]{"正常","无敌","无法被玩家攻击"});
        cycle("碰撞推动",()->c.pushing,v->c.pushing=v,new String[]{"ALL","EXCEPT_PLAYERS","NONE"},
            new String[]{"允许推动","禁止玩家推动","禁止所有推动"});
        act("自定义属性 · "+c.attributes.size()+" 项  ›",()->nav(()->editingStats=true));
        flag("允许自由旋转",()->c.rotate,v->c.rotate=v);
        if(!c.rotate) {
            decimal("固定朝向（度）",()->c.yaw,v->c.yaw=v);
            row("",(p,yy)->{
                String[] names={"南 0°","西 90°","北 180°","东 -90°"};
                for(int i=0;i<4;i++) {
                    int index=i;
                    button(p[0]+p[1]*i/4,yy,p[1]/4-2,19,names[i],()->{c.yaw=index==3?-90:index*90;change();relayout();});
                }
            });
        }
        flag("回归原位",()->c.returnHome,v->c.returnHome=v);
        flag("免疫拴绳",()->c.leashImmune,v->c.leashImmune=v);
        flag("对话面对玩家",()->c.facePlayer,v->c.facePlayer=v);
        cycle("生物类型",() -> c.creature,s -> c.creature=s,new String[]{"NORMAL","UNDEAD","ARTHROPOD","AQUATIC","ILLAGER"},new String[]{"普通","亡灵","节肢","水生","灾厄"});
        flag("免疫药水效果",() -> c.noEffects,v -> c.noEffects=v); flag("免疫方块窒息",() -> c.noSuffocate,v -> c.noSuffocate=v); flag("日照燃烧",() -> c.sunburn,v -> c.sunburn=v);
        decimal("最大生命值",() -> c.health,v -> c.health=v); decimal("攻击伤害",() -> c.damage,v -> c.damage=v); decimal("每秒攻击次数",() -> c.attacks,v -> c.attacks=v);
        decimal("攻击距离",() -> c.range,v -> c.range=v); decimal("移动速度",() -> c.speed,v -> c.speed=v);
        cycle("移动方式",() -> c.movement,v -> c.movement=v,new String[]{"GROUND","FLY","BOTH"},new String[]{"步行","飞行","步行与飞行"});
        flag("主动攻击敌对目标",() -> c.aggressive,v -> c.aggressive=v); flag("允许重生",() -> c.respawn,v -> c.respawn=v); num("重生冷却 秒",() -> c.cooldown,v -> c.cooldown=v);
        if (c.appearance.equals("vanilla")) {
            act("预览实体行走动作",() -> { previewMotion=previewMotion.equals("walk")?"":"walk"; });
            info("实体原生动作由对应渲染器控制");
        } else {
            act("多选待机 · "+NpcConfig.sequence(c.idle).size()+" / 8  "+c.idle,() -> pick("idle"));
            num("播放间隔（秒）",()->c.idleSeconds,v->c.idleSeconds=Math.clamp(v,0,3600));
            info("0 为循环，多选时每 5 秒切换。正数按间隔依次播放。");
            act("选择移动动画 · "+c.walk,() -> pick("walk"));
            act("选择攻击动画 · "+display(c.attackClip()),()->pick("attack"));
            act("骑乘 / 坐下 · "+(c.ridingClip().isEmpty()?"沿用待机":c.ridingClip()),()->pick("ride"));
            act("仅预览动画",() -> pick("preview"));
        }
    }
    private void inventory() {
        if (loot >= 0 && loot < c.loot.size()) {
            var l = c.loot.get(loot); act("‹ 返回物品栏",() -> nav(() -> loot=-1));
            inventoryField("物品编号",()->l.item,v->l.item=v,n->l.count=n); num("数量",() -> l.count,v -> l.count=v); num("掉落概率 %",() -> l.chance,v -> l.chance=v);
            num("抽选权重",() -> l.weight,v -> l.weight=v); info("权重为零时，此条目独立判定概率"); act("删除掉落项",()->askDelete("确认删除掉落项「"+itemLabel(l.item)+"」？",()->nav(()->{c.loot.remove(loot);loot=-1;change();}))); return;
        }
        inventoryField("头部装备",()->c.head,v->c.head=v,null);
        inventoryField("胸部装备",()->c.chest,v->c.chest=v,null);
        inventoryField("腿部装备",()->c.legs,v->c.legs=v,null);
        inventoryField("脚部装备",()->c.feet,v->c.feet=v,null);
        handItem(false);
        handItem(true);
        flag("掉落表开关",() -> c.drops,v -> c.drops=v); num("掉落经验",() -> c.deathXp,v -> c.deathXp=v); num("加权抽取次数",() -> c.lootRolls,v -> c.lootRolls=v);
        if (c.loot.size()<24) act("＋ 添加掉落项",() -> nav(() -> { c.loot.add(new NpcConfig.Loot()); loot=c.loot.size()-1; change(); }));
        for (int i=0;i<c.loot.size();i++) {
            int idx=i; var item=c.loot.get(i);
            act("编辑掉落 · "+itemLabel(item.item)+" × "+item.count,() -> nav(() -> loot=idx));
        }
    }
    private void handItem(boolean left) {
        row("",(p,yy)->{
            int label=Math.min(101,p[1]/3);
            button(p[0],yy,label,18,left?"副手姿势":"主手姿势",()->showHand(left))
                .setTooltip(Tooltip.create(Component.literal("调整手持物品的 XYZ 偏移和旋转角度")));
            itemField(p[0]+label+3,yy,p[1]-label-3,left?"副手物品":"主手物品",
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
            button(left+i*(half+4),row,half,18,(offhand==secondary?"◆ ":"")+(secondary?"副手":"主手"),
                ()->showHand(secondary));
        }
        row+=step;
        itemField(left,row,inner,offhand?"副手物品":"主手物品",()->offhand?c.off:c.main,
            value->{if(offhand)c.off=value;else c.main=value;},null,false,false);
        row+=step;
        int header=row+(step-9)/2;
        addRenderableOnly((g,mx,my,t)->{
            RpgUi.center(g,"偏移（像素）",left+half/2,header,GOLD);
            RpgUi.center(g,"旋转（度）",left+half+4+half/2,header,GOLD);
        });
        var grip=c.handPose(offhand);
        float[] values={grip.x(),grip.y(),grip.z(),grip.rx(),grip.ry(),grip.rz()};
        for(int i=0;i<6;i++) handAxis(left+(i/3)*(half+4),row+(i%3+1)*step,half,values,i);
        row+=4*step;
        button(left,row,half,18,"还原本手",()->{
            c.handPose(offhand,null);change();relayout();
        }).setTooltip(Tooltip.create(Component.literal("只将当前手的偏移和角度归零，保留物品")));
        button(left+half+4,row,half,18,"正面视角",()->{handYaw=handPitch=0;handZoom=1;});
        if(bottom-row>=38) workspaceLabel(left,row+24,inner>=235?"正方向  X 向右   Y 向上   Z 向前  ·  16 像素/格":"正方向  X 向右   Y 向上   Z 向前");
        if(bottom-row>=54) workspaceLabel(left,row+40,"按住 Shift 点击加减可微调");
        handPreview(x+formW+5,x+w-2,top,bottom);
    }
    private void handAxis(int left,int top,int width,float[] values,int i) {
        boolean angle=i>=3;
        String axis="XYZ".substring(i%3,i%3+1);
        int limit=angle?NpcConfig.HandPose.ANGLE_LIMIT:NpcConfig.HandPose.OFFSET_LIMIT;
        int bw=width<110?14:18;
        int boxWidth=width-17-2*bw;
        workspaceLabel(left+1,top+5,axis);
        var box=workspaceField(left+14+bw,top,boxWidth,(angle?"旋转":"偏移")+axis,()->handNumber(values[i]),s->{
            values[i]=s.isEmpty() || s.equals("-") || s.equals(".") || s.equals("-.") ? 0 : Float.parseFloat(s);
            c.handPose(offhand,new NpcConfig.HandPose(values[0],values[1],values[2],values[3],values[4],values[5]));
        },10);
        box.setFilter(s->s.matches("-?\\d{0,3}(\\.\\d{0,5})?") && (s.length()<=1 || s.equals("-.") || Math.abs(Float.parseFloat(s))<=limit));
        String hint=angle?"旋转角度（度）":"偏移（像素） · 正值向"+("右上前".charAt(i));
        box.setTooltip(Tooltip.create(Component.literal(axis+" 轴"+hint+"，范围 ±"+limit)));
        box.setTooltipDelay(java.time.Duration.ofMillis(850));
        for(int sign:new int[]{-1,1}) {
            int pos=sign<0?left+12:left+width-bw-1;
            button(pos,top,bw,18,sign<0?"-":"+",()->{
                float delta=angle?(hasShiftDown()?1:5):(hasShiftDown()?.1f:1);
                float value=Math.clamp(values[i]+sign*delta,-limit,limit);
                box.setValue(handNumber(value));
            }).setTooltip(Tooltip.create(Component.literal(angle?"每次 5°，按住 Shift 调 1°":"每次 1 像素，按住 Shift 调 0.1 像素")));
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
                RpgUi.center(g,r-l<116?"拖动 · 缩放":"拖动旋转 · 滚轮缩放",(l+r)/2,bottom-13,RpgUi.MINT);
            }
        });
    }
    private boolean overHandPreview(double mx,double my) {
        return editingHands && picker.isEmpty() && confirm==null && mx>=x+formW+5 && mx<x+w-2 && my>=y+37 && my<height-32;
    }
    private String itemLabel(String value) {
        if(value.isBlank()) return "未选择";
        var stack=RewardItems.parse(minecraft.level.registryAccess(),value);
        if(stack.isEmpty()) return "无效物品";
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
        addRenderableOnly((g,mx,my,t) -> g.drawString(font,text,px,py,RpgUi.MUTED,false));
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
        confirmLabel="确认";
        confirmMessage=message;confirm=operation;relayout();
    }
    private void askDelete(String message,Runnable operation) {
        confirmLabel="确认删除";
        confirmMessage=message;confirm=operation;relayout();
    }
    private void confirmation() {
        int pw=Math.min(w-16,430),px=(width-pw)/2;
        var lines=font.split(Component.literal(confirmMessage),pw-18);
        int ph=Math.max(94,64+lines.size()*11),py=(height-ph)/2;
        workspacePanel(px,py,pw,ph,"请确认");
        addRenderableOnly((g,mx,my,t)->{
            for(int i=0;i<lines.size();i++) g.drawString(font,lines.get(i),px+9,py+27+i*11,RpgUi.TEXT,false);
        });
        button(px+9,py+ph-28,pw/2-12,19,"取消",()->{confirm=null;relayout();});
        button(px+pw/2+3,py+ph-28,pw/2-12,19,confirmLabel,()->{var run=confirm;confirm=null;run.run();});
    }
    @Override public void onClose() {
        if(confirm!=null) {confirm=null;relayout();return;}
        if(renameDraft!=null) {renameDraft=null;relayout();return;}
        if(!picker.isEmpty()) {if(audioPicker() || multiOffer()!=null)status=dirty?"有未保存的改动":"";resetPicker();relayout();return;}
        if(editingHands) {editingHands=draggingHands=false;dummy=null;relayout();return;}
        if(questDisplay || choosingType || editingStats || openingRules) {questDisplay=choosingType=editingStats=openingRules=false;page=0;relayout();return;}
        if(managingChapters) {managingChapters=false;relayout();return;}
        if(commands) { commands=false; relayout(); return; }
        if(condition!=null || goalEdit!=null || effects!=null) { condition=null;goalEdit=null;effects=null;page=0;relayout();return; }
        if(rewardEdit!=null) {rewardEdit=null;if(tab==3) effects=c.dialogue.get(node).options.get(opt);page=0;relayout();return;}
        if(dialogueSettings) {dialogueSettings=false;trade=-1;page=0;relayout();return;}
        if(dirty) ask("还有未保存的改动，确认放弃并关闭编辑器？",super::onClose);
        else super.onClose();
    }
    private void renameScreen() {
        boolean task=tab==4;
        String old=task?c.quests.get(quest).id:c.dialogue.get(node).id;
        int px=x+8,py=height/2-58,pw=w-16;
        workspacePanel(px,py,pw,126,task?"修改任务编号":"修改段落编号");
        workspaceField(px+10,py+28,pw-20,"新编号",()->renameDraft,v->renameDraft=v,48);
        workspaceLabel(px+10,py+54,"使用小写字母、数字、点、横线或下划线");
        workspaceLabel(px+10,py+69,task?"同步更新全局引用，保留玩家进度。":"开场和选项跳转将同步更新。");
        button(px+10,py+96,pw/2-13,19,"取消",()->{renameDraft=null;relayout();});
        button(px+pw/2+3,py+96,pw/2-13,19,"应用编号",()->{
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
        if(id.equals(QuestCatalog.ALL)) return "全部章节";
        for(var ch:chapters) if(ch.id.equals(id)) return ch.title;
        return "未分章";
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
        workspacePanel(x,top,directoryWidth,bottom-top,"章节  "+chapters.size());
        button(left,top+24,bw,18,"＋ 新建章节",()->{
            var ch=new QuestCatalog.Chapter();
            int next=chapters.size()+1;
            var used=new HashSet<String>();
            chapters.forEach(group->used.add(group.title));
            while(used.contains("第 "+next+" 章")) next++;
            ch.title="第 "+next+" 章";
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
        workspacePanel(right,top,pw,bottom-top,bottom-top>=156?"章节管理":"");
        int l=right+7,b=pw-14,half=(b-3)/2;
        button(l+b-68,top+2,68,16,"返回任务",this::onClose);
        if(chapters.isEmpty()) {
            workspaceLabel(l,top+34,"点击「新建章节」开始编排。");
            workspaceLabel(l,top+51,"不设前置时可自由接取。");
            return;
        }
        var ch=chapters.get(chapterIndex);
        workspaceLabel(l,top+30,"名称");
        workspaceField(l+27,top+24,b-27,"章节名称",()->ch.title,v->ch.title=v,48);
        button(l,top+46,b,18,ch.prerequisite.isEmpty()?"前置章节 · 无（自由接取）":"前置章节 · "+chapterName(ch.prerequisite),()->pick("prerequisite"))
            .setTooltip(Tooltip.create(Component.literal("每位玩家需自行交付前置章节的全部任务。空的前置章节暂不解锁后续章节。")));
        button(l,top+68,half,18,"上移",()->moveChapter(-1)).active=chapterIndex>0;
        button(l+half+3,top+68,half,18,"下移",()->moveChapter(1)).active=chapterIndex+1<chapters.size();
        long count=c.quests.stream().filter(q->q.chapter.equals(ch.id)).count();
        button(l,top+90,b,18,"查看本章任务 · "+count+"  ›",()->showChapter(ch.id));
        if(bottom-top>=156) button(l,top+111,b,18,"章节完成牌匾 · "+(ch.plaque?"开启":"关闭"),()->{ch.plaque=!ch.plaque;change();relayout();});
        else button(l,top+2,b-71,16,"完成牌匾 · "+(ch.plaque?"开启":"关闭"),()->{ch.plaque=!ch.plaque;change();relayout();});
        button(l,bottom-24,half,18,"全部任务",()->showChapter(QuestCatalog.ALL));
        button(l+half+3,bottom-24,half,18,"删除章节",()->{
            if(chapters.stream().anyMatch(it->it.prerequisite.equals(ch.id))) {status="请先解除其他章节的前置引用";return;}
            askDelete("删除章节「"+ch.title+"」？本章的 "+count+" 个任务将移至「未分章」，任务内容和玩家进度都会保留。",()->{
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
        workspacePanel(x,top,dw,bottom-top,task?"":"段落  "+size+"/24");
        if(task) button(left,top+2,bw,17,chapterName(chapterFilter)+" ▾",()->pick("chapterFilter"));
        button(left,top+24,bw,18,task?"＋ 新建任务":"＋ 新建段落",()->{
            if(task) {
                var q=new NpcConfig.Quest();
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
        if(task) button(left,bottom-24,bw,18,"章节管理",()->{
            String id=quest<0?chapterFilter:c.quests.get(quest).chapter;
            for(int i=0;i<chapters.size();i++) if(chapters.get(i).id.equals(id)) chapterScroll=chapterIndex=i;
            managingChapters=true;relayout();
        });
        else button(left,bottom-24,bw,18,"收尾与交易",()->nav(()->dialogueSettings=true));
    }
    private void scrollDirectory(int amount) {
        if(tab==4) questScroll+=amount; else nodeScroll+=amount;
        relayout();
    }
    private String openingName(String id) {
        var n=c.node(id);
        return n==null?"沿用原开场规则":n.id+" · "+n.text.replace('\n',' ');
    }
    private void openingForm() {
        act("默认开场 · "+openingName(c.opening),()->pick("opening"));
        var q=c.quest(c.openingQuest);
        act("按任务状态开场 · "+(q==null?"选择任务":q.title),()->pick("openingTask"));
        if(q==null) {info("选择一个任务，为不同进度的玩家分别指定开场。 ");return;}
        act("未接取 · "+openingName(c.openingNew),()->pick("introNew"));
        act("已接取（含待交付） · "+openingName(c.openingActive),()->pick("introActive"));
        act("已完成 · "+openingName(c.openingDone),()->pick("introDone"));
        info("段落的显示条件仍然生效。未指定或条件不符时沿用优先开场和默认开场。");
        act("清除任务开场设置",()->askDelete("移除三个状态的开场设置？对话段落会保留。",()->{c.clearOpeningQuest();change();relayout();}));
    }
    private void dialogueWorkspace() {
        int top=y+39,bottom=height-33;
        directory(false,top,bottom);
        if(c.dialogue.isEmpty()) {
            workspaceLabel(x+directoryWidth+12,top+32,"点击左侧「新建段落」开始编写。");
            workspaceLabel(x+directoryWidth+12,top+48,"没有对话时，空手右键无反应。");
            return;
        }
        if(node<0 || node>=c.dialogue.size()) node=Math.max(0,c.dialogue.indexOf(c.node(c.opening)));
        var n=c.dialogue.get(node);
        boolean wide=w>=542;
        int cx=x+directoryWidth+5, remaining=x+w-cx;
        int cw=wide?remaining-Math.min(230,remaining/2)-5:remaining;
        optionX=wide?cx+cw+5:cx;
        if(wide || !showOptions) {
            workspacePanel(cx,top,cw,bottom-top,cw>=225?"段落正文  ·  @p 玩家名":"段落正文");
            button(cx+cw-94,top+3,88,16,c.facePlayer?"◆ 面对玩家":"保持朝向",()->{c.facePlayer=!c.facePlayer;change();relayout();})
                .setTooltip(Tooltip.create(Component.literal("对话期间面对玩家，适用于此 NPC 的全部段落")));
            int l=cx+7,b=cw-14,half=(b-3)/2;
            button(l,top+24,half,18,"编号 · "+n.id,()->{renameDraft=n.id;relayout();});
            button(l+half+3,top+24,b-half-3,18,c.openingQuest.isEmpty()?"开场设置 ›":"◆ 开场设置 ›",()->nav(()->openingRules=true))
                .setTooltip(Tooltip.create(Component.literal("选择默认开场或按未接取、已接取、已完成分别选择段落")));
            int controls=bottom-67;
            prose(l,top+46,b,controls-top-61,"输入台词或添加选项，留空时右键无反应",n.text,420,n::editText);
            button(l,controls,half,18,"动作 · "+display(n.motion),()->pick("nodeMotion"));
            button(l+half+3,controls,b-half-3,18,(n.leave?"◆ ":"")+"允许离开",()->{n.leave=!n.leave;change();relayout();});
            button(l,controls+21,half,18,n.sound.isBlank()?"音频":"◆ 音频 · "+LocalPack.label(n.sound,n.sound),()->pick("nodeSound"));
            button(l+half+3,controls+21,b-half-3,18,gateLabel(n),()->editConditions(n));
            button(l,controls+42,half,18,"删除段落",()->askDelete("删除此段落？指向它的跳转将改为结束对话，删除开场时会自动改用第一段。",()->{
                NpcEdits.deleteNode(c,n);node=-1;opt=-1;showOptions=false;change();relayout();
            }));
            if(!wide) button(l+half+3,controls+42,b-half-3,18,"选项 "+n.options.size()+" ›",()->{showOptions=true;relayout();});
            else button(l+half+3,controls+42,b-half-3,18,n.id.equals(c.opening)?"◆ 默认开场":"设为默认开场",()->{c.opening=n.id;change();relayout();});
        }
        if(wide || showOptions) options(n,top,bottom,wide);
    }
    private NpcConfig.Quest delivery(NpcConfig.Option o) {
        for(var q:c.quests) if(q.recipient.equals(profile.toString()) && q.option.equals(o.id)) return q;
        return null;
    }
    private void options(NpcConfig.Node n,int top,int bottom,boolean wide) {
        int l=optionX+7, b=x+w-optionX-14, half=(b-3)/2;
        workspacePanel(optionX,top,b+14,bottom-top,opt<0?"选项  "+n.options.size()+"/8":"选项详情");
        if(opt<0 || opt>=n.options.size()) {
            button(l,top+24,wide?b:half,18,"＋ 新建选项",()->{
                n.options.add(new NpcConfig.Option());opt=n.options.size()-1;optionScroll=opt;change();relayout();
            }).active=n.options.size()<8;
            if(!wide) button(l+half+3,top+24,b-half-3,18,"‹ 正文",()->{showOptions=false;relayout();});
            optionsVisible=Math.max(1,(bottom-top-51)/21);
            boolean scroll=n.options.size()>optionsVisible;
            if(scroll) optionsVisible=Math.max(1,(bottom-top-72)/21);
            optionScroll=Math.clamp(optionScroll,0,Math.max(0,n.options.size()-optionsVisible));
            for(int i=optionScroll;i<Math.min(n.options.size(),optionScroll+optionsVisible);i++) {
                int idx=i;var o=n.options.get(i);
                String tag=delivery(o)!=null?"提交 · ":switch(o.action){case "ACCEPT"->"接取 · ";case "COMPLETE"->"提交 · ";default->o.trade?"交易 · ":"";};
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
        button(l,top+24,half,18,"‹ 返回列表",()->{opt=-1;relayout();});
        button(l+half+3,top+24,half,18,"删除选项",()->askDelete("确认删除当前选项和它的奖励？",()->{
            n.options.remove(opt);opt=-1;change();relayout();
        }));
        workspaceField(l,top+46,b,"选项文字",()->o.label,v->o.label=v,72).setHint(Component.literal("选项文字，@p 显示玩家名"));
        button(l,top+68,half,18,o.next.isBlank()?"结束对话":"跳转 · "+(c.node(o.next)==null?o.next:c.node(o.next).text),()->pick("next"));
        button(l+half+3,top+68,half,18,"动作 · "+display(o.motion),()->pick("optionMotion"));
        var handIn=delivery(o);
        if(handIn!=null) {
            button(l,top+90,b,18,"指定交付 · "+handIn.title+" ›",()->nav(()->{
                tab=4;chapterFilter=QuestCatalog.ALL;quest=c.quests.indexOf(handIn);questScroll=quest;taskPart=3;
            })).setTooltip(Tooltip.create(Component.literal("已关联全局任务，仅在达标待交付时出现。点击修改交付设置。")));
        } else {
            var ids=o.taskIds();
            button(l,top+90,half,18,"任务 · "+switch(o.action){case "ACCEPT"->"接取";case "COMPLETE"->"提交";default->"无";},()->{
                Runnable cycle=()->{
                    o.action=switch(o.action){case "NONE"->"ACCEPT";case "ACCEPT"->"COMPLETE";default->"NONE";};
                    o.bindTasks(o.action.equals("NONE")?List.of():ids);
                    change();relayout();
                };
                if(ids.size()>1) ask("改为单项提交？仅保留勾选的第一项任务，其他接取绑定会解除。",cycle);
                else cycle.run();
            });
            var bound=c.quest(o.quest);
            boolean offer=o.action.equals("ACCEPT");
            String caption=ids.size()>1?"已选 "+ids.size()+" 项":bound==null?"选择任务":bound.title;
            var binding=button(l+half+3,top+90,half,18,offer?caption+" · 多选":caption,()->pick("bindQuest"));
            binding.active=!o.action.equals("NONE");
            if(offer) binding.setTooltip(Tooltip.create(Component.literal("一次接取所有可接任务，自动追踪最后一项新任务。"
                +String.join("",ids.stream().map(id->"\n• "+(c.quest(id)==null?id:c.quest(id).title)).toList()))));
        }
        button(l,top+112,half,18,(o.trade?"◆ ":"")+"打开交易",()->{o.trade=!o.trade;change();relayout();});
        button(l+half+3,top+112,half,18,"奖励与效果 ›",()->nav(()->effects=o));
        button(l,top+133,half,18,o.sound.isBlank()?"音频":"◆ 音频 · "+LocalPack.label(o.sound,o.sound),()->pick("optionSound"));
        button(l+half+3,top+133,half,18,gateLabel(o),()->editConditions(o));
    }
    private static final int[] COLORS={0xffc451,0xff8766,0xf97095,0xcf94ff,0x78d8ff,0x79e7d4,0x98df92,0xffffff};
    private void displayForm() {
        var q=c.quests.get(quest);
        int tint=q.marker>=0?q.marker:categories.getOrDefault(q.category,COLORS[0]);
        row("",(p,yy)->{
            addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,p[0]+8,yy+9,tint));
            button(p[0]+18,yy,p[1]-18,18,"类别 · "+(q.category.isEmpty()?"未分类":q.category)+"    ▾",()->pick("category"));
        });
        row("",(p,yy)->{
            var name=RpgUi.input(p[0],yy,p[1]-91,18,"新类别");name.setMaxLength(32);name.setValue(categoryDraft);
            name.setHint(Component.literal("新类别名称"));name.setResponder(v->categoryDraft=v);addRenderableWidget(name);
            button(p[0]+p[1]-88,yy,88,18,"＋ 创建并选用",()->{
                String title=categoryDraft.strip();
                if(title.isEmpty() || title.equals("未分类") || categories.containsKey(title)) {status="类别名不能为空或重复";return;}
                if(categories.size()>=128) {status="类别已满";return;}
                categories.put(title,tint);q.category=title;q.marker=-1;categoryDraft="";change();relayout();
            });
        });
        row("菱形颜色",(p,yy)->{
            for(int i=0;i<COLORS.length;i++) {
                int col=COLORS[i],bw=p[1]/COLORS.length,xx=p[0]+i*bw;
                button(xx,yy,bw-2,18,tint==col?"◆ ":"",()->{q.marker=col;change();relayout();});
                addRenderableOnly((g,mx,my,t)->RpgUi.diamond(g,xx+bw/2-1,yy+9,col));
            }
        });
        row("",(p,yy)->{
            int l=p[0],bw=p[1]/3;
            button(l,yy,bw-2,18,"沿用类别颜色",()->{q.marker=-1;change();relayout();});
            button(l+bw,yy,bw-2,18,"设为类别颜色",()->{
                categories.put(q.category,tint);q.marker=-1;change();relayout();
            }).active=!q.category.isEmpty();
            button(l+2*bw,yy,bw,18,"删除类别",()->askDelete("删除「"+q.category+"」类别？关联任务转为未分类，进度保留。",()->{
                String old=q.category;categories.remove(old);
                for(var task:c.quests) if(task.category.equals(old)) task.category="";
                change();relayout();
            })).active=!q.category.isEmpty();
        });
        flag("接取牌匾",()->q.startPlaque,v->q.startPlaque=v);
        flag("完成牌匾",()->q.finishPlaque,v->q.finishPlaque=v);
        info("颜色只改变追踪任务的菱形标记。章节完成牌匾在章节管理中设置。");
    }
    private void questWorkspace() {
        int top=y+39,bottom=height-33;
        directory(true,top,bottom);
        int rx=x+directoryWidth+5, dw=x+w-rx, l=rx+7, b=dw-14, half=(b-3)/2;
        workspacePanel(rx,top,dw,bottom-top,"委托详情");
        if(quest<0) {
            workspaceLabel(l,top+35,"点击左侧「新建任务」开始编写。");
            return;
        }
        var q=c.quests.get(quest);
        button(l+56,top+2,b-56,17,"章节 · "+chapterName(q.chapter),()->pick("chapter"))
            .setTooltip(Tooltip.create(Component.literal("移动到其他章节，保留任务编号和已有进度。")));
        String[] sections={"内容","目标","奖励","衔接","显示"};
        for(int i=0;i<sections.length;i++) {
            int index=i;
            button(l+b*i/5,top+24,b*(i+1)/5-b*i/5-2,18,(taskPart==i?"◆ ":"")+sections[i],()->{
                if(index==4) {categoryDraft="";nav(()->questDisplay=true);} else {taskPart=index;relayout();}
            });
        }
        int row=top+46;
        if(taskPart==0) {
            workspaceLabel(l,row+5,"标题");
            workspaceField(l+28,row,b-28,"任务标题",()->q.title,v->q.title=v,64);
            prose(l,row+22,b,bottom-row-64,"任务描述",q.description,320,v->q.description=v);
            button(l,bottom-24,half,18,"编号 · "+q.id,()->{renameDraft=q.id;relayout();});
            button(l+half+3,bottom-24,half,18,"删除任务",()->askDelete("删除全局任务「"+q.title+"」（"+q.id+"）？保存后将永久清除所有玩家的接取、进度和完成记录，解除所有 NPC 和其他任务的引用。保留对话选项及独立奖励。",()->{
                NpcEdits.deleteQuest(c,q);quest=Math.min(quest,c.quests.size()-1);change();relayout();
            }));
        } else if(taskPart==1) {
            int per=Math.max(1,(bottom-row-26)/21);
            goalScroll=Math.clamp(goalScroll,0,Math.max(0,q.goals.size()-per));
            button(l,row,b-55,18,"＋ 添加目标  "+q.goals.size()+"/12",()->{
                var g=new NpcConfig.Goal(); q.goals.add(g); goalScroll=q.goals.size()-1;
                change();nav(()->goalEdit=g);
            }).active=q.goals.size()<12;
            button(l+b-52,row,24,18,"↑",()->{goalScroll-=per;relayout();}).active=goalScroll>0;
            button(l+b-25,row,24,18,"↓",()->{goalScroll+=per;relayout();}).active=goalScroll+per<q.goals.size();
            for(int i=goalScroll;i<Math.min(q.goals.size(),goalScroll+per);i++) {
                var g=q.goals.get(i);
                button(l,row+22+(i-goalScroll)*21,b,18,NpcLabels.goal(g,npcNames)+(g.count>1?" ×"+g.count:""),()->nav(()->goalEdit=g));
            }
            if(q.goals.isEmpty()) workspaceLabel(l,row+30,"无目标时，接取后即可提交。");
        } else if(taskPart==3) {
            boolean directed=!q.recipient.isEmpty();
            button(l,row,half,18,directed?"仅指定 NPC":q.npcOnly?"仅对话提交":"允许日志提交",()->{
                if(directed) {q.recipient="";q.option="";} else q.npcOnly=!q.npcOnly;
                change();relayout();
            }).setTooltip(Tooltip.create(Component.literal(directed?"解除指定交付对象":"切换是否允许在任务日志交付")));
            button(l+half+3,row,b-half-3,18,"交付给 · "+(directed?npcNames.getOrDefault(q.recipient,q.recipient):"选择 NPC"),()->request("recipient","TALK"));
            button(l,row+22,b,18,q.option.isEmpty()?"选择交付选项 · 默认用该 NPC 的提交动作":"交付选项 · "+npcNames.getOrDefault(q.option,q.option),()->{
                if(q.recipient.equals(profile.toString())) {pick("handover");targets("options",QuestCatalog.options(c,q.id));}
                else request("handover","options:"+q.recipient+":"+q.progressKey);
            }).active=directed;
            var next=c.quest(q.followUp);
            int repeatWidth=Math.min(b/2,98);
            button(l,row+44,b-repeatWidth-3,18,"后续 · "+(next==null?"无":next.title)+"  ›",()->pick("followUp"))
                .setTooltip(Tooltip.create(Component.literal("交付后自动接取并追踪后续任务。前置章节未完成时会等到解锁。")));
            button(l+b-repeatWidth,row+44,repeatWidth,18,(q.repeatable?"◆ ":"")+"允许重复接取",()->{
                q.repeatable=!q.repeatable;change();relayout();
            }).setTooltip(Tooltip.create(Component.literal("完成后可以再次接取，每轮重新计时、累计目标并发放任务奖励。已解锁章节保留。")));
            button(l,row+66,b,18,directed?"在当前 NPC 生成接取选项 ›":"生成接取与提交选项 ›",()->link("linkQuest"));
            button(l,row+88,b,18,"生成狩猎示例与交易分支 ›",()->ask(
                "生成接取、询问、按进度回答和完成后交易的分支。空任务会加入僵尸、骷髅和村庄目标。仅向 NPC 提交，商品需另配。",()->link("hunt"))).active=!directed;
            if(bottom>row+125) workspaceLabel(l,row+112,directed?"指定选项仅在达标待交付时出现。":"多个目标需全部完成。");
        } else {
            var reward=q.reward;
            var items=button(l+b-77,row-1,77,16,"多件奖励 · "+reward.itemCount(),()->nav(()->rewardEdit=reward));
            items.setTooltip(Tooltip.create(Component.literal("管理所有奖励物品，这里显示第一项")));
            itemField(l,row+17,b,"奖励物品",()->reward.item,v->{
                reward.item=v;
                items.setMessage(Component.literal("多件奖励 · "+reward.itemCount()));
            },n->reward.count=n,true,true);
            number(l,row+38,half,"数量",()->q.reward.count,v->q.reward.count=v,1,64);
            number(l+half+3,row+38,half,"经验",()->q.reward.xp,v->q.reward.xp=v,0,5000);
            number(l,row+59,half,"个人好感",()->q.reward.npcFavor,v->q.reward.npcFavor=v,-1000,1000);
            number(l+half+3,row+59,half,"阵营好感",()->q.reward.factionFavor,v->q.reward.factionFavor=v,-1000,1000);
            workspaceLabel(l,row+85,"进度");
            workspaceField(l+28,row+80,b-28,"进度编号",()->q.reward.advancement,v->q.reward.advancement=v,220);
            button(l,row+100,b,Math.clamp(bottom-row-101,13,18),"完成指令 · "+commandLabel(q.console,q.commands),()->{commands=true;relayout();});
        }
    }
    private void link(String kind) {
        if(c.dialogue.isEmpty()) {status="请先新建对话段落";relayout();return;}
        pick(kind);
    }
    private int gateIndex;
    private boolean addingGate;
    private void editConditions(NpcConfig.Line line) {
        nav(()->{condition=line;gateIndex=0;});
    }
    private String gateLabel(NpcConfig.Line line) {
        int n=line.conditionCount();
        if(n==0) return "显示条件";
        if(n>1) return "◆ "+n+" 项 · "+(Boolean.TRUE.equals(line.anyQuest)?"或":"且");
        if(line.personalFavor!=null) return "◆ 个人好感"+favorLabel(line.personalFavor);
        if(line.factionFavor!=null) return "◆ 阵营好感"+favorLabel(line.factionFavor);
        return "◆ "+NpcConfig.Gate.LABELS[line.mask()];
    }
    private String favorLabel(NpcConfig.FavorGate gate) {
        return gate.comparison.symbol+gate.value;
    }
    private String conditionSummary(NpcConfig.Line line) {
        var labels=new ArrayList<String>();
        if(line.personalFavor!=null) labels.add("个人好感"+favorLabel(line.personalFavor));
        if(line.factionFavor!=null) labels.add("阵营好感"+favorLabel(line.factionFavor));
        for(int i=0;i<line.questCount();i++) {
            var g=line.condition(i);
            labels.add(g.gate+" · "+NpcConfig.Gate.LABELS[g.mask()]);
        }
        return String.join(Boolean.TRUE.equals(line.anyQuest)?" 或 ":" 且 ",labels);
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
            }).setTooltip(Tooltip.create(Component.literal("点击切换比较方式：≥、≤、=、>、<、≠")));
            var box=workspaceField(p[0]+w+4,yy,p[1]-w-4,label,()->Integer.toString(gate.value),v->{
                gate.value=v.isEmpty() || v.equals("-")?0:Integer.parseInt(v);
            },7);
            box.setFilter(v->v.isEmpty() || v.equals("-") || v.matches("-?[0-9]{1,6}") && Math.abs(Integer.parseInt(v))<=100000);
            box.setHint(Component.literal("0"));
            box.setTooltip(Tooltip.create(Component.literal("好感度门槛（-100000 至 100000），默认好感为 0")));
        });
    }
    private void conditionForm() {
        var line=condition;
        int count=line.questCount(), total=line.conditionCount();
        row("",(p,yy)->{
            int l=p[0], b=p[1]/3;
            button(l,yy,b-2,19,(line.personalFavor==null?"＋ ":"◆ ")+"个人好感",()->toggleFavor(true));
            button(l+b,yy,b-2,19,(line.factionFavor==null?"＋ ":"◆ ")+"阵营好感",()->toggleFavor(false));
            var add=button(l+2*b,yy,b,19,"＋ 添加任务",()->{addingGate=true;pick("gate");});
            add.active=count<24 && count<c.quests.size();
            if(!add.active) add.setTooltip(Tooltip.create(Component.literal(count==0?"可直接用好感度。要添加任务条件，请先创建任务。":"已添加全部任务")));
        });
        if(total==0) {
            info("当前不限条件。可单独设置好感度，无需任务。");
            info("例如个人好感 ≥ 20 时显示「交易」。");
            return;
        }
        row("",(p,yy)->{
            int l=p[0], b=p[1]/(line instanceof NpcConfig.Node?3:2);
            boolean any=Boolean.TRUE.equals(line.anyQuest);
            button(l,yy,b-2,19,any?"或 · 任一条件":"且 · 全部条件",()->{line.anyQuest=!any;change();relayout();}).active=total>1;
            if(line instanceof NpcConfig.Node n) {
                button(l+b,yy,b-2,19,(n.intro?"◆ ":"")+"优先作为开场",()->{n.intro=!n.intro;change();relayout();});
            }
            button(l+p[1]-b,yy,b,19,"不限 · 清空",()->{line.clearConditions();change();page=0;relayout();});
        });
        favorRow("个人好感",line.personalFavor);
        favorRow("阵营好感",line.factionFavor);
        if(count==0) {
            info("点击比较符号切换条件，再输入好感度。");
            info("再次点击上方已选中的好感类型可移除条件。");
            return;
        }
        gateIndex=Math.clamp(gateIndex,0,count-1);
        var g=line.condition(gateIndex);
        int mask=g.mask();
        var q=c.quest(g.gate);
        row("",(p,yy)->{
            int l=p[0],b=p[1]-73;
            button(l,yy,22,19,"‹",()->{gateIndex--;relayout();}).active=gateIndex>0;
            button(l+25,yy,b-50,19,(gateIndex+1)+" / "+count+"   "+(q==null?"选择任务":q.title+" · "+q.id),
                ()->{addingGate=false;pick("gate");});
            button(l+b-22,yy,22,19,"›",()->{gateIndex++;relayout();}).active=gateIndex+1<count;
            button(l+b+3,yy,70,19,"移除此任务",()->{line.removeGate(gateIndex);change();page=0;relayout();});
        });
        String[] labels={"未接取","已接取 · 尚未达标","达标待交付","已完成"};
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
            button(p[0],yy,b-2,19,(mask==7?"◆ ":"")+"未完成",()->setMask(7));
            button(p[0]+b,yy,b,19,(mask==6?"◆ ":"")+"已接取",()->setMask(6));
        });
        info(mask==0?"请勾选至少一种状态，或移除此任务。":"同一任务满足任一勾选状态即可。绿色为选中。");
    }
    private void effectForm() {
        var o=effects;
        act("‹ 返回选项",this::onClose);
        act("物品、经验、进度与好感 · 每人一次 ›",()->nav(()->{effects=null;rewardEdit=o.reward;}));
        act("编辑指令 · "+commandLabel(o.console,o.commands),()->{commands=true;relayout();});
        flag("重复指令及传送",()->o.repeat,v->o.repeat=v);
        flag("传送玩家",()->o.teleport!=null,v->o.teleport=v?here():null);
        if(o.teleport!=null) point(o.teleport);
        info("指令先执行，远距离传送后结束对话。");
    }
    private String commandLabel(Boolean console,String text) {
        return (Boolean.TRUE.equals(console)?"控制台":"玩家")+" · "+text.lines().count()+" 行 ›";
    }
    private void commandEditor() {
        int top=y+39;
        var task=tab==4?c.quests.get(quest):null;
        boolean console=Boolean.TRUE.equals(task!=null?task.console:effects.console);
        String text=task!=null?task.commands:effects.commands;
        workspacePanel(x,top,w,height-top-33,(task!=null?"任务完成指令":"选项指令")+"  ·  最多 12 行，共 1024 字符");
        int half=(w-20)/2;
        button(x+9,top+24,half,18,(!console?"◆ ":"")+"玩家执行 · 2 级权限",()->{
            if(task!=null) task.console=null; else effects.console=null;
            change();relayout();
        }).active=!console || allowConsole;
        var server=button(x+12+half,top+24,half,18,(console?"◆ ":"")+"控制台执行",()->{
            if(task!=null) task.console=true; else effects.console=true;
            change();relayout();
        });
        server.active=allowConsole;
        server.setTooltip(Tooltip.create(Component.literal("仅 4 级 OP 可配置。使用服务器控制台身份，拥有完整权限。")));
        boolean readOnly=console && !allowConsole;
        workspaceLabel(x+9,top+47,readOnly?"只读 · 修改控制台指令需要 4 级 OP 权限。":
            console?"用 {player} 指定玩家，例：give {player} minecraft:apple 1":"@s 指触发玩家。每行一条，开头可省略 /。");
        prose(x+9,top+61,w-18,height-top-138,console?"give {player} minecraft:apple 1":"give @s minecraft:apple 1",
            text,NpcActions.MAX_LENGTH,v->{if(task!=null) task.commands=v;else effects.commands=v;});
        longText.active=!readOnly;
        button(x+9,height-59,w-18,19,task!=null?"‹ 返回任务奖励":"‹ 返回奖励与效果",this::onClose);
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
    private void point(NpcConfig.Point t) {
        boolean block=goalEdit!=null && goalEdit.block();
        row("",(p,yy)->{
            for(int j=0;j<3;j++) {
                int k=j;
                int left=p[0]+j*p[1]/3;
                String axis="XYZ".substring(j,j+1);
                workspaceLabel(left,yy+5,axis);
                double d=k==0?t.x:k==1?t.y:t.z;
                var box=workspaceField(left+10,yy,p[1]/3-13,axis+" 坐标",()->block?Integer.toString((int)Math.floor(d)):Double.toString(d),v->{
                    double value;
                    try {value=Double.parseDouble(v);}catch(NumberFormatException ignored){value=0;}
                    if(k==0)t.x=value;else if(k==1)t.y=value;else t.z=value;
                },24);
                box.setFilter(v->v.matches(block?"-?[0-9]{0,8}":"-?[0-9]*([.][0-9]*)?"));
                box.setTooltip(Tooltip.create(Component.literal("手动填写 "+axis+" 坐标，可输入负数")));
            }
        });
        row("",(p,yy)->{
            workspaceLabel(p[0],yy+5,"维度");
            workspaceField(p[0]+27,yy,p[1]-107,"维度",()->t.dimension,v->t.dimension=v,220);
            button(p[0]+p[1]-76,yy,76,18,"用脚下坐标",()->{
                var pos=here();t.dimension=pos.dimension;t.x=pos.x;t.y=pos.y;t.z=pos.z;
                if(block) {t.x=Math.floor(t.x);t.y=Math.floor(t.y);t.z=Math.floor(t.z);}
                change();relayout();
            });
        });
    }
    private void goalHint(NpcConfig.Goal g) {
        row("",(p,yy)->{
            int x=p[0],end=x+p[1];
            workspaceLabel(x,yy+5,"目标提示");
            var box=workspaceField(x+45,yy,p[1]-145,"目标提示",()->g.hint,v->g.hint=v,180);
            box.moveCursorToStart(false);
            box.setTooltip(Tooltip.create(Component.literal("留空自动生成。自定义文字显示在日志和左侧追踪，进度由系统另算。")));
            var edit=button(end-97,yy,56,18,"编辑原文",()->{
                box.setValue(NpcLabels.generated(g,npcNames));box.moveCursorToStart(false);setFocused(box);
            });
            var reset=button(end-39,yy,39,18,"还原",()->box.setValue(""));
            addRenderableOnly((graphics,mx,my,dt)->{
                edit.active=g.hint.isBlank();reset.active=!edit.active;
                if(edit.active) box.setHint(Component.literal(font.plainSubstrByWidth(NpcLabels.generated(g,npcNames),box.getInnerWidth())));
            });
        });
    }
    private void timerFields(NpcConfig.Goal g) {
        row("",(p,yy)->{
            int w=p[1]/2;
            String name=g.deadline()?"限时时长":g.days()?"等到第几天":g.waiting()?"等待时长":"连续停留";
            int label=font.width(name)+6;
            workspaceLabel(p[0],yy+5,name);
            var field=workspaceField(p[0]+label,yy,w-label-3,name,()->g.timeValue==0?"":Integer.toString(g.timeValue),
                v->g.timeValue=v.isBlank()?0:Integer.parseInt(v),6);
            field.setFilter(v->v.matches("[0-9]{0,6}"));
            field.setHint(Component.literal(g.waiting() || g.deadline()?"至少填 1":"留空即到达"));
            String[] units=g.deadline()?new String[]{"SECONDS","MINUTES","HOURS"}:
                g.waiting()?new String[]{"SECONDS","MINUTES","DAYS"}:new String[]{"SECONDS","MINUTES"};
            String[] labels={"秒","分钟",g.deadline()?"小时":"第几天"};
            for(int i=0;i<units.length;i++) {
                String value=units[i];
                button(p[0]+w+w*i/units.length,yy,w/units.length-2,18,(g.timeUnit.equals(value)?"◆ ":"")+labels[i],()->{
                    g.timeUnit=value;change();relayout();
                });
            }
        });
        if(g.location()) info("留空或 0 表示到达即可。离开或下线会重置未完成的停留时间。");
    }
    private void killAreaFields(NpcConfig.Goal g) {
        String[] areas={"ANY","POSITION","BIOME","STRUCTURE"};
        String[] labels={"不限","坐标","群系","结构"};
        row("击杀范围",(p,yy)->{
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
            String name=biome?"群系":"结构";
            row("",(p,yy)->{
                int width=Math.min(94,p[1]/3);
                button(p[0],yy,width,18,"选择"+name+" ›",()->{
                    if(biome) pick("killArea"); else request("killArea","STRUCTURE");
                });
                var box=workspaceField(p[0]+width+4,yy,p[1]-width-4,name+"编号或标签",()->g.areaId,v->g.areaId=v,220);
                box.setTooltip(Tooltip.create(Component.literal("可手填"+name+"编号或以 # 开头的标签")));
            });
        }
        if(!g.killArea.equals("ANY")) info("按生物死亡地点判定，远程击杀也有效。");
    }
    private void goalForm() {
        var g=goalEdit;
        var q=c.quests.get(quest);
        row("",(p,yy)->{
            button(p[0],yy,p[1]/2-2,19,"‹ 返回目标",this::onClose);
            button(p[0]+p[1]/2,yy,p[1]/2,19,"删除目标",()->askDelete("移除此目标？已接任务也会采用新要求。",()->{
                q.goals.remove(g); goalEdit=null;page=0;change();relayout();
            }));
        });
        String[] types={"KILL","ITEM","POSITION","STRUCTURE","BIOME","TALK","CLICK","PLACE","BREAK","CRAFT","ADVANCEMENT","QUEST","WAIT","LIMIT"};
        String[] labels={"击杀生物","交付物品","到达坐标","访问结构","到达群系","与 NPC 对话","点击方块","放置方块","破坏方块","合成物品","达成进度","完成任务","等待","限时"};
        String[] defaults={"minecraft:zombie","minecraft:apple","","#minecraft:village","minecraft:plains","",
            "minecraft:stone","minecraft:stone","minecraft:stone","minecraft:crafting_table","","","",""};
        int typeIndex=Math.max(0,Arrays.asList(types).indexOf(g.type));
        act(choosingType?"‹ 返回目标设置":"目标类型 · "+labels[typeIndex]+"    ▾",()->{choosingType=!choosingType;page=0;relayout();});
        if(choosingType) {
            for(int i=0;i<types.length;i+=3) {
                int start=i;
                row("",(p,yy)->{
                    for(int j=start;j<Math.min(start+3,types.length);j++) {
                        int k=j;
                        button(p[0]+(j-start)*p[1]/3,yy,p[1]/3-2,19,(g.type.equals(types[j])?"◆ ":"")+labels[j],()->{
                            if(types[k].equals("LIMIT") && !g.deadline() && q.deadline()!=null) {
                                status="该任务已有限时，请编辑原限时目标";return;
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
            flag("超时后可重接",()->g.retryOnTimeout,v->g.retryOnTimeout=v);
            info("接取起按现实时间倒计时，离线也计时。请在到期前交付。");
            info(g.retryOnTimeout?"超时后可从头再试。":"超时后该玩家无法重接，管理员可重置。");
            info("成功后"+(q.repeatable?"可再次接取":"不可再接")+"，可在「衔接」修改。");
            return;
        }
        if(g.waiting()) {
            row("计时依据",(p,yy)->{
                int half=p[1]/2;
                button(p[0],yy,half-2,18,(g.realTime?"◆ ":"")+"现实时间",()->{g.realTime=true;change();relayout();});
                button(p[0]+half,yy,half,18,(!g.realTime?"◆ ":"")+"游戏时间",()->{g.realTime=false;change();relayout();});
            });
            timerFields(g);
            info(g.days()?"接取当天算第 1 天。第 3 天即跨过两次日期分界。":"从接取时开始计时，放弃后再接会重新计时。");
            info(g.realTime?"按服务器当地时间计算，离线期间也计时。":g.days()?"按主世界清晨换日，睡过夜晚也会跨天。":"按世界运行时间计算，每 20 游戏刻为 1 秒。");
            return;
        }
        if(g.block() || g.type.equals("POSITION")) {
            if(g.point==null) g.point=here();
            point(g.point);
        }
        if(g.type.equals("POSITION")) {
            num("半径（格）",()->g.radius,v->g.radius=Math.clamp(v,1,512));timerFields(g);return;
        }
        if(g.block()) {
            row("",(p,yy)->{
                int w=Math.min(86,p[1]/4);
                workspaceLabel(p[0],yy+5,"方块 ID");
                workspaceField(p[0]+42,yy,p[1]-2*w-49,"资源编号",()->g.target,v->g.target=v,220);
                bagButton(p[0]+p[1]-2*w-3,yy,w,BackpackPicker.Mode.BLOCK,v->g.target=v,null);
                button(p[0]+p[1]-w,yy,w,18,"选择方块 ›",()->pick("target"))
                    .setTooltip(Tooltip.create(Component.literal("方块坐标按格向下取整，目标附近会显示金色粒子框。")));
            });
            row("",(p,yy)->{
                boolean click=g.type.equals("CLICK");
                number(p[0],yy,click?p[1]/2-2:p[1],"次数（默认 1）",()->g.count,v->g.count=v,1,9999);
                if(click) button(p[0]+p[1]/2+2,yy,p[1]/2-2,18,"点击方式 · "+(g.button.equals("RIGHT")?"右击":"左击")+"  ›",()->{
                    g.button=g.button.equals("RIGHT")?"LEFT":"RIGHT";change();relayout();
                });
            });
            if(g.type.equals("CLICK")) {
                goalItem("主手物品 · "+(g.held.isEmpty()?"不限":NpcLabels.item(g.held)),"held",v->g.held=v);
                row("",(p,yy)->{
                    workspaceLabel(p[0],yy+5,"长按（秒）");
                    var box=workspaceField(p[0]+54,yy,p[1]/2-56,"长按时间",()->g.seconds==0?"":Double.toString(g.seconds),
                        v->g.seconds=v.isEmpty() || v.equals(".")?0:Math.min(3600,Double.parseDouble(v)),7);
                    box.setFilter(v->v.matches("[0-9]{0,4}([.][0-9]{0,2})?"));
                    box.setHint(Component.literal("留空为单击"));
                    button(p[0]+p[1]/2+2,yy,p[1]/2-2,18,"长按进度条 · "+(g.progressBar?"开启":"关闭"),()->{
                        g.progressBar=!g.progressBar;change();relayout();
                    });
                });
            }
            return;
        }
        if(g.type.equals("KILL")) {
            row("",(p,yy)->{
                int width=Math.min(94,p[1]/3);
                button(p[0],yy,width,18,"选择生物 ›",()->pick("target"));
                workspaceField(p[0]+width+4,yy,p[1]-width-4,"生物编号",()->g.target,v->g.target=v,220);
            });
            row("",(p,yy)->{
                int w=g.killPoint()?p[1]/2-3:p[1];
                number(p[0],yy,w,"需要数量",()->g.count,v->g.count=v,1,9999);
                if(g.killPoint()) number(p[0]+w+6,yy,w,"半径（格）",()->g.radius,v->g.radius=v,1,512);
            });
            killAreaFields(g);
            return;
        }
        String target="选择目标 ›  "+NpcLabels.generated(g,npcNames);
        if(g.type.equals("ITEM") || g.type.equals("CRAFT")) goalItem(target,"target",v->g.target=v);
        else act(target,()->{
            if(Set.of("TALK","STRUCTURE","ADVANCEMENT").contains(g.type)) request("target",g.type);
            else pick("target");
        });
        field(g.type.equals("TALK")?"NPC 档案编号":g.type.equals("QUEST")?"任务编号":"资源编号",()->g.target,v->g.target=v,220);
        if(g.type.equals("ITEM") || g.type.equals("CRAFT"))
            num("需要数量",()->g.count,v->g.count=Math.clamp(v,1,9999));
        if(g.location()) timerFields(g);
        if(g.type.equals("TALK")) info("按距离排序。追踪时显示玩家距离，约数为上次记录的位置。");
        if(g.type.equals("STRUCTURE")) info("任意村庄可用 #minecraft:village");
        if(g.type.equals("ITEM")) act("配置交付 NPC 和对话选项 ›",()->nav(()->{goalEdit=null;taskPart=3;}));
    }
    private void number(int px,int py,int pw,String label,IntSupplier get,IntConsumer set,int min,int max) {
        int labelW=font.width(label)+5;
        workspaceLabel(px,py+5,label);
        var box=workspaceField(px+labelW,py,pw-labelW,label,()->Integer.toString(get.getAsInt()),s->{
            try {set.accept(Math.clamp(Integer.parseInt(s),min,max));} catch(NumberFormatException ignored) {}
        },6);
        box.setFilter(s->s.matches(min<0?"-?[0-9]*":"[0-9]*"));
        box.setTooltip(Tooltip.create(Component.literal(label+"  "+min+" ~ "+max)));
    }
    private void dialogue() {
        if(trade>=0 && trade<c.trades.size()) {
            var t=c.trades.get(trade); act("‹ 返回交易列表",() -> nav(() -> trade=-1));
            inventoryField("支付物品",()->t.cost,v->t.cost=v,n->t.costCount=n); num("支付数量",() -> t.costCount,v -> t.costCount=v);
            inventoryField("出售物品",()->t.result,v->t.result=v,n->t.resultCount=n); num("出售数量",() -> t.resultCount,v -> t.resultCount=v); num("可交易次数",() -> t.uses,v -> t.uses=v);
            act("删除交易条目",() -> askDelete("确定删除这条交易？",()->nav(()->{c.trades.remove(trade);trade=-1;change();})));return;
        }
        act("‹ 返回对话",()->nav(()->dialogueSettings=false));
        flag("对话面对玩家",()->c.facePlayer,v->c.facePlayer=v);
        if(!c.dialogue.isEmpty()) act("开场段落 · "+c.opening,()->pick("opening"));
        if(NpcConfig.sequence(c.finale).size()<8) act("追加结束动作 · "+NpcConfig.sequence(c.finale).size()+" / 8",()->pick("finale"));
        field("结束动作顺序",()->c.finale,s->c.finale=s,1290);
        if(!c.finale.isBlank()) act("撤销末尾动作",()->{var group=new ArrayList<>(NpcConfig.sequence(c.finale));if(!group.isEmpty())group.removeLast();c.finale=String.join(",",group);change();relayout();});
        if(c.trades.size()<24) act("＋ 添加交易条目",()->nav(()->{c.trades.add(new NpcConfig.Trade());trade=c.trades.size()-1;change();}));
        for(int i=0;i<c.trades.size();i++) {
            int idx=i;var t=c.trades.get(i);
            act("交易 · "+itemLabel(t.cost)+" × "+t.costCount+" → "+itemLabel(t.result)+" × "+t.resultCount,()->nav(()->trade=idx));
        }
    }
    private void bagButton(int left,int top,int width,BackpackPicker.Mode mode,Consumer<String> set,IntConsumer amount) {
        button(left,top,width,18,width>=60?"从背包选择":"背包",()->{
            resetPicker(); picker="backpack";pickPage=0;pickerValues=List.of();
            backpack=new BackpackPicker(mode,set,amount,()->{change();resetPicker();relayout();});
            relayout();
        }).setTooltip(Tooltip.create(Component.literal("从背包选择 · 保留原物品")));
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
                name=value.isBlank()?"未选择":invalid?"检查 ID 或组件":stack.getHoverName().getString();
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
        box.setHint(Component.literal("物品 ID[组件]"));
        box.moveCursorToStart(false);
        button(pickX,top,bw,18,bw>=49?"选择物品":"列表",()->{
            pick("rewardItem");
            itemSelection=value->{
                String original=get.get();
                int bracket=original.indexOf('[');
                if(bracket<0 || !value.equals(NpcConfig.id(original.substring(0,bracket)))) set.accept(value);
            };
        }).setTooltip(Tooltip.create(Component.literal("按名称或 ID 搜索物品，选中后可继续填写组件")));
        bagButton(pickX+bw+3,top,bw,BackpackPicker.Mode.STACK,set,amount);
        if(potion) button(left+width-bw,top,bw,18,bw>=49?"治疗药水":"治疗",()->{
            box.setValue(RewardItems.HEALING);box.moveCursorToStart(false);setFocused(box);
        }).setTooltip(Tooltip.create(Component.literal("填入治疗药水的物品 ID 和组件")));
    }
    private void reward(NpcConfig.Reward r) {
        row("",(p,yy)->{
            int half=p[1]/2;
            button(p[0],yy,half-2,19,tab==3?"‹ 返回奖励与效果":"‹ 返回任务奖励",this::onClose);
            button(p[0]+half+1,yy,p[1]-half-1,19,"＋ 添加奖励物品  "+r.size()+"/"+NpcConfig.Reward.MAX_ITEMS,()->{
                r.addItem();page=(r.size()-1)/Math.max(1,(height-81)/22-1);change();relayout();
            }).active=r.size()<NpcConfig.Reward.MAX_ITEMS;
        });
        for(int i=0;i<r.size();i++) {
            int index=i;
            var entry=r.entry(i);
            row("",(p,yy)->{
                int right=p[0]+p[1],del=p[1]>=370?46:31,qty=p[1]>=370?55:40;
                var delete=button(right-del,yy,del,18,"删除",()->{
                    Runnable remove=()->{r.removeItem(index);change();relayout();};
                    if(entry.item.isBlank()) remove.run();
                    else askDelete("删除第 "+(index+1)+" 项物品奖励？其他奖励将保留。",remove);
                });
                delete.active=r.size()>1 || !entry.item.isBlank();
                itemField(p[0],yy,p[1]-qty-del-6,"奖励物品",()->entry.item,v->{
                    entry.item=v;
                    delete.active=r.size()>1 || !v.isBlank();
                },n->entry.count=n,true,false);
                number(right-del-qty-3,yy,qty,"×",()->entry.count,v->entry.count=v,1,64);
            });
        }
        row("",(p,yy)->{
            int half=p[1]/2;
            number(p[0],yy,half-2,"奖励经验",()->r.xp,v->r.xp=v,0,5000);
            workspaceLabel(p[0]+half+2,yy+5,"进度");
            workspaceField(p[0]+half+29,yy,p[1]-half-29,"奖励进度编号",()->r.advancement,v->r.advancement=v,220);
        });
        row("",(p,yy)->{
            int half=p[1]/2;
            number(p[0],yy,half-2,"阵营好感",()->r.factionFavor,v->r.factionFavor=v,-1000,1000);
            number(p[0]+half+2,yy,p[1]-half-2,"个人好感",()->r.npcFavor,v->r.npcFavor=v,-1000,1000);
        });
        info(tab==3?"每位玩家限领一次。空白行不发放，物品数量为 1 至 64。":"每次成功交付时发放。空白行不发放，物品数量为 1 至 64。");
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
        String[] labels = {"友好", "中立", "敌对", "自定义"};
        boolean preset = NpcConfig.preset(c.faction);
        row("", (p,y) -> {
            for (int i=0; i<ids.length; i++) {
                String id = ids[i];
                int left = p[0]+p[1]*i/4, right = p[0]+p[1]*(i+1)/4;
                boolean selected = id.equals(preset ? c.faction : "");
                button(left,y,right-left-2,19,(selected ? "◆ " : "")+labels[i],() -> chooseFaction(id));
            }
        });
        flag("主动攻击敌对目标",() -> c.aggressive,v -> c.aggressive=v);
        switch (c.faction) {
            case NpcConfig.FRIENDLY -> {
                info("敌人：敌对阵营的 NPC 和僵尸、骷髅、苦力怕等怪物");
                info("玩家无法伤害友好 NPC，包含近战和投射物");
            }
            case NpcConfig.NEUTRAL -> info("默认无敌人，不主动攻击玩家或原版生物");
            case NpcConfig.HOSTILE -> {
                info("敌人：生存与冒险玩家、友好 NPC、村民和傀儡");
                info("无法与生存及冒险玩家对话或交易");
            }
            default -> {
                field("阵营编号",() -> c.faction,v -> c.faction=NpcConfig.key(v),48);
                field("敌对阵营",() -> c.enemies,v -> c.enemies=v,512);
                flag("敌对生存玩家",() -> c.hostilePlayers,v -> c.hostilePlayers=v);
                info("编号用小写英文、数字、点、横线或下划线，留空无阵营");
                info("敌人可填友好、中立、敌对或自定义编号，逗号分隔");
                info("同编号共用设置，任一方列为敌人即互相敌对");
                return;
            }
        }
        info(c.aggressive ? "已开启：主动寻找 24 格内视线可及的敌人" : "已关闭：只在受到敌人攻击时反击");
        info("友好：村民、流浪商人、铁傀儡和雪傀儡");
        info("中立：普通动物、末影人、僵尸猪灵等");
        info("敌对：僵尸、骷髅、苦力怕等怪物");
    }
    private void spawn() {
        flag("自然生成",() -> c.natural,v -> c.natural=v); field("群系或标签",() -> c.biomes,v -> c.biomes=v,1024);
        num("生成权重",() -> c.weight,v -> c.weight=v); flag("限制光照",() -> c.light,v -> c.light=v); num("最低光照",() -> c.minLight,v -> c.minLight=v); num("最高光照",() -> c.maxLight,v -> c.maxLight=v);
        flag("同档案跨维度唯一",() -> c.unique,v -> c.unique=v); info("多项用逗号分隔；群系标签以 # 开头");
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
            pickerLocations.put(id,row.location());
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
            if(list.size()==1) status="没有空闲选项，请先在交付 NPC 新建对话选项";
        } else if((picker.equals("target") || picker.equals("killArea")) && goalEdit!=null) {
            if(kind.equals("structures") && targetType().equals("STRUCTURE")) {
                var list=new ArrayList<>(values);
                list.addFirst("#minecraft:village");pickerValues=list;
            } else if(kind.equals("advancements") && targetType().equals("ADVANCEMENT")) pickerValues=values;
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
        if(picker.equals("followUp") && value.isEmpty()) return "不自动接取后续任务";
        if(picker.equals("category")) return value.isEmpty()?"未分类":value;
        if(picker.equals("prerequisite") && value.isEmpty()) return "无前置章节 · 自由接取";
        if(picker.equals("chapter") || picker.equals("chapterFilter") || picker.equals("prerequisite")) return chapterName(value);
        if(picker.startsWith("intro") && value.isEmpty()) return "沿用原开场规则";
        if(value.equals("@steve")) return "史蒂夫";
        if(value.isBlank()) return picker.equals("held")?"不限主手物品":picker.equals("handover")?"不指定选项，使用该 NPC 的提交动作":picker.equals("idle")?"清空待机选择":picker.equals("next")?"结束对话":audioPicker()?"无音频":"无";
        if(peoplePicker()) return pickerLocations.get(value)+"  "+npcNames.get(value)
            +(profile.toString().equals(value)?"（当前）":"")+"  ·  "+NpcConfig.text(value,8);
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

        return (value.startsWith(LocalPack.NS+":")?"[本地] ":"")+label+(label.equals(value)?"":"  ·  "+value);
    }
    private void picker() {
        boolean sound=audioPicker();
        int right=listRight();
        button(x+4,y+40,48,19,picker.equals("idle") || multiOffer()!=null?"完成":"返回",this::onClose);
        var box=RpgUi.input(x+57,y+41,right-x-57-(sound?108:0),17,"搜索资源");
        box.setMaxLength(220);box.setValue(filter);box.setHint(Component.literal(sound?"搜索音频，单击试听":"搜索名称或资源编号"));
        box.setResponder(s -> { filter=s; pickPage=0; }); addRenderableWidget(box);
        if(sound) {
            button(right-105,y+40,49,19,"停止",this::stopAudio);
            button(right-53,y+40,53,19,"选用",()->{
                if(candidate.isBlank()) {status="先单击音频试听，选择无音频可清除";return;}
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
            case "geo" -> GeckoLibCache.getBakedModels().keySet().stream().map(Object::toString).sorted(localFirst).toList();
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
            if(list.isEmpty()) RpgUi.center(g,picker.equals("bindQuest") && c.quests.isEmpty()?"请先在任务页新建任务":"没有匹配的条目",(x+right)/2,y+68,GOLD);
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
                        status=audition==null?"该音频不可用":"试听 · "+pickName(value);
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
                            status=ids.isEmpty()?"请至少选择一个任务":offer.conditionCount()>0?"原显示条件仍生效，请检查条件":"再点取消 · 追踪最后新接的一项";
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
                            if(selectedClips.size()>=8) {status="最多选择 8 个待机动作";return true;}
                            selectedClips.add(value);
                        }
                        c.idle=String.join(",",selectedClips);previewMotion="";change();
                        status="已选 "+selectedClips.size()+" / 8 · 点击完成返回";return true;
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
                status="第 "+(i+1)+" 项奖励的 ID 或组件无效 · "+source;return false;
            }
        }
        if(!reward.advancement.isBlank() && NpcConfig.id(reward.advancement).isEmpty()) {
            status="奖励进度编号无效 · "+source;return false;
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
    @Override public boolean keyPressed(int key,int scan,int mods) {return saving || super.keyPressed(key,scan,mods);}
    @Override public boolean charTyped(char ch,int mods) {return saving || super.charTyped(ch,mods);}
    private void save() {
        if(saving) return;
        if(!RewardItems.validInventory(minecraft.level.registryAccess(),c)) {rejected("qiying.bad_inventory");return;}
        for(var stat:c.attributes) {
            var attr=net.minecraft.resources.ResourceLocation.tryParse(stat.id.trim());
            if(attr==null || !net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.containsKey(attr)) {status="属性 ID 无效 · "+stat.id;return;}
        }
        Set<String> ids=new HashSet<>();
        c.quests.forEach(q->ids.add(q.id));
        for(var n:c.dialogue) if(!n.validGates(ids) || n.options.stream().anyMatch(o->!o.validGates(ids))) {
            status=n.id+" · 请为每个条件选择状态";return;
        }
        for(var n:c.dialogue) for(var o:n.options) {
            if(!o.validTasks(ids)) {
                status=n.id+" · "+o.label+" 尚未绑定任务";return;
            }
        }
        for(var q:c.quests) {
            if(q.recipient.equals(profile.toString()) && !q.option.isEmpty() && QuestCatalog.option(c,q.option)==null) {
                status=q.title+" · 指定交付选项已删除，请在衔接页重新选择";return;
            }
            Set<String> keys=new HashSet<>();
            for(var g:q.goals) {
                if(!keys.add(g.key())) {status=q.title+" · 目标重复，请合并数量";return;}
                if(g.deadline()) {
                    if(g.timeValue<1) {status=q.title+" · 限时时长至少为 1";return;}
                    continue;
                }
                if(g.type.equals("KILL") && !g.killArea.equals("ANY") && !g.killPoint() && g.areaId.isBlank()) {
                    status=q.title+" · 请填写击杀范围的群系或结构";return;
                }
                if(g.waiting() && g.timeValue<1) {status=q.title+" · 等待时间或天数至少为 1";return;}
                if(!g.waiting() && !g.type.equals("POSITION") && g.target.isBlank()) {status=q.title+" · 请先选择任务目标";return;}
            }
        }
        for(var n:c.dialogue) for(var o:n.options) {
            if(!NpcActions.valid(o.commands)) {rejected("qiying.bad_command");return;}
            if(!validIds(o.reward,n.id+" · "+o.label)) return;
        }
        var titles=new HashSet<String>(List.of("未分章","全部章节"));
        for(var ch:chapters) {
            ch.clean();
            if(ch.title.isBlank() || !titles.add(ch.title)) {status="章节名称不能为空或重复";return;}
        }
        if(!QuestCatalog.validDependencies(c.quests,chapters)) {status="请检查章节、任务目标与自动衔接是否缺失或成环";return;}
        submittedCatalogue=catalogueJson();
        if(!submittedCatalogue.equals(originalCatalogue)) for(var q:c.quests) {
            if(!NpcActions.valid(q.commands)) {rejected("qiying.bad_command");return;}
            if(!validIds(q.reward,q.title)) return;
            if(NpcNetwork.modifiedUtfLength(NpcConfig.JSON.toJson(q))>64000) {status="任务数据过大 · "+q.title;return;}
        }
        String json=draftJson();
        if(json.length()>NpcNetwork.MAX_EDITOR) {status="全局任务目录过大";return;}
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("beginSave",entity,uuid,rev,""));
        NpcNetwork.chunks(json,19000,part->PacketDistributor.sendToServer(new NpcNetwork.ToServer("moreSave",entity,uuid,rev,part)));
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("save",entity,uuid,rev,"")); submitted=json; saving=true; status="等待服务器确认";
    }

    @Override public void tick() { if (dummy!=null) dummy.tickCount++; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        RpgUi.desk(g,width,height);
        RpgUi.frame(g,x-2,y-3,w+4,height-y-1);
        RpgUi.art(g,"seal",x+3,y,14,14,16,16);
        g.drawString(font,title,x+20,y+3,GOLD,false);
        String heading=picker.equals("hunt")?"选择狩猎对话入口":picker.equals("linkQuest")?"选择接取与提交所在段落":picker.equals("preset")?"角色图鉴":picker.isEmpty()?"◆  "+TABS[tab]:"资源选择  ·  "+(pickPage+1)+" / "+Math.max(1,(matches(pickerValues).size()+pickPer()-1)/pickPer());
        heading=switch(picker) {
            case "backpack" -> "从背包选择";
            case "bindQuest" -> multiOffer()==null?"选择提交任务":"接取多选 · 已选 "+multiOffer().taskIds().size()+" 项  "+(pickPage+1)+"/"+Math.max(1,(matches(pickerValues).size()+pickPer()-1)/pickPer());
            case "attack" -> "选择攻击动画";
            case "category" -> "选择任务类别";
            case "openingTask" -> "选择开场任务";
            case "followUp" -> "完成后自动接取";
            case "introNew","introActive","introDone" -> "选择开场段落";
            case "chapter" -> "选择所属章节";
            case "chapterFilter" -> "按章节筛选";
            case "prerequisite" -> "选择前置章节";
            default -> heading;
        };
        g.drawString(font,heading,x+w-font.width(heading)-7,y+3,RpgUi.MINT,false);
        g.fill(x+3,height-30,x+w-3,height-29,RpgUi.EDGE);
        int from=x+(picker.isEmpty()?88:52), until=x+w-161;
        if(renameDraft!=null || confirm!=null || tab==3 || tab==4) from=x+(picker.isEmpty()?5:52);
        if(subpage() && picker.isEmpty()) from=x+(editingHands?6:88);
        if(renameDraft!=null || confirm!=null) until=x+w-8;
        if(until>from) {
            g.drawString(font,font.plainSubstrByWidth(status,until-from),from,height-20,saving?GOLD:dirty?0xff91251d:RpgUi.MINT,false);
            if(font.width(status)>until-from && mx>=from && mx<until && my>=height-27) setTooltipForNextRenderPass(Component.literal(status));
        }
    }
}
