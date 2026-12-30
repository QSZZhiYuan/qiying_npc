package cn.qszzhiyuan.qiying_npc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.*;

final class NpcWorld extends SavedData {
    private static final SavedData.Factory<NpcWorld> FACTORY = new SavedData.Factory<>(NpcWorld::new, NpcWorld::load);
    final CopyTool.Library copies=new CopyTool.Library();
    final GuideTool.Book guides=new GuideTool.Book();
    final PonderTriggers ponders=new PonderTriggers();
    final QuestCatalog tasks=new QuestCatalog();
    final RouteActors actors=new RouteActors();
    private final NpcTargets targets=new NpcTargets();
    private final Map<UUID, Entry> profiles = new LinkedHashMap<>();
    private final Map<String, Faction> factions = new HashMap<>();
    private final Map<UUID, Life> waiting = new LinkedHashMap<>();
    private record Life(UUID profile, String dimension, long position, long when, boolean natural) {}
    private record Faction(String enemies, boolean players) {}
    private static final class Entry {
        final NpcConfig config; final int revision; UUID uniqueId;
        Entry(NpcConfig config, int revision, UUID uniqueId) { this.config = config; this.revision = revision; this.uniqueId = uniqueId; }
    }
    static NpcWorld of(MinecraftServer server) { return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "qiying_npcs"); }
    static NpcWorld load(CompoundTag root, HolderLookup.Provider access) {
        var world = new NpcWorld();
        world.tasks.load(root);world.guides.load(root);world.copies.load(root);world.ponders.load(root);
        var profiles = root.getCompound("Profiles");
        for (String id : new TreeSet<>(profiles.getAllKeys())) {
            var t = profiles.getCompound(id); var c = NpcConfig.parse(t.getString("Config"));
            if(c!=null && c.route.personal() && t.contains("RouteOrigin")) world.actors.origins.put(UUID.fromString(id),BlockPos.of(t.getLong("RouteOrigin")));
            if(c!=null) {
                var profile=UUID.fromString(id);
                world.targets.load(profile,t);
                boolean migrated=world.tasks.migrate(profile,c);
                world.profiles.put(profile,new Entry(c,t.getInt("Rev")+(migrated?1:0),t.hasUUID("Unique")?t.getUUID("Unique"):null));
                if(migrated) world.setDirty();
            }
        }
        var factions = root.getCompound("Factions");
        for (String id : factions.getAllKeys()) { var t = factions.getCompound(id); world.factions.put(id, new Faction(t.getString("Enemies"), t.getBoolean("Players"))); }
        var lives = root.getCompound("Respawns");
        for (String id : lives.getAllKeys()) {
            var t = lives.getCompound(id);
            world.waiting.put(UUID.fromString(id), new Life(t.getUUID("Profile"), t.getString("Dim"), t.getLong("Pos"), t.getLong("When"), t.getBoolean("Natural")));
        }
        return world;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider access) {
        tasks.save(root);guides.save(root);copies.save(root);ponders.save(root);
        var profileTag = new CompoundTag();
        profiles.forEach((id, e) -> {
            var t = new CompoundTag(); t.putString("Config", NpcConfig.JSON.toJson(e.config)); t.putInt("Rev", e.revision);
            targets.save(id,t);
            if(actors.origins.containsKey(id)) t.putLong("RouteOrigin",actors.origins.get(id).asLong());
            if (e.uniqueId != null) t.putUUID("Unique", e.uniqueId); profileTag.put(id.toString(), t);
        });
        var factionTag = new CompoundTag();
        factions.forEach((id, f) -> { var t = new CompoundTag(); t.putString("Enemies", f.enemies); t.putBoolean("Players", f.players); factionTag.put(id,t); });
        var lives = new CompoundTag();
        waiting.forEach((id,l) -> {
            var t = new CompoundTag(); t.putUUID("Profile", l.profile); t.putString("Dim", l.dimension); t.putLong("Pos", l.position);
            t.putLong("When", l.when); t.putBoolean("Natural", l.natural); lives.put(id.toString(), t);
        });
        root.put("Profiles", profileTag); root.put("Factions", factionTag); root.put("Respawns", lives); return root;
    }
    NpcConfig lookup(UUID id) { var e=profiles.get(id); return e==null ? null : e.config; }
    int version(UUID id) { var e=profiles.get(id); return e==null ? -1 : e.revision; }
    int revision(CustomNpc npc) { var e = profiles.get(npc.profile()); return e == null ? npc.revision : e.revision; }
    NpcConfig editorCopy(CustomNpc npc) {
        var e = profiles.get(npc.profile());
        var c = NpcConfig.parse(NpcConfig.JSON.toJson(e == null ? npc.config : e.config));
        if (c == null) c = NpcConfig.fresh();
        var f = factions.get(c.faction);
        if (f != null) { c.enemies = f.enemies; c.hostilePlayers = f.players; }
        return c;
    }
    // Spawners carry a profile ID. Keep privileged scripts in server-owned data.
    void registerSpawner(UUID id,NpcConfig config) {
        profiles.put(id,new Entry(config,1,null));
        setDirty();
    }
    boolean selectable(UUID id) {
        var c=lookup(id);
        return c!=null && (targets.known(id) || actors.origins.containsKey(id) || c.natural
            || c.respawn && waiting.values().stream().anyMatch(l->l.profile.equals(id)));
    }
    NpcTargets.Range range(ServerPlayer p,UUID id) {
        var c=lookup(id);
        if(c==null || !selectable(id)) return NpcTargets.Range.unavailable("qiying.distance.target_unavailable");
        var range=targets.range(p,id,actors,c);
        if(range!=null) return range;
        return NpcTargets.Range.unavailable(c.natural?"qiying.distance.awaiting_spawn":"qiying.distance.awaiting_respawn");
    }
    List<NpcTargets.Row> targets(ServerPlayer p) {
        record Candidate(UUID id,String name,NpcTargets.Range range) {}
        return profiles.keySet().stream().filter(this::selectable)
            .map(id->new Candidate(id,NpcText.plain(lookup(id).name),range(p,id)))
            .sorted(Comparator.comparingDouble((Candidate row)->row.range.distance())
                .thenComparing(Candidate::name).thenComparing(Candidate::id))
            .map(row->new NpcTargets.Row(row.id,row.name,row.range.location())).toList();
    }
    private void remember(CustomNpc npc) {
        if(targets.remember(npc.profile(),npc.getUUID(),npc.level().dimension().location().toString(),npc.position())) setDirty();
    }
    private void forget(CustomNpc npc) {
        if(targets.forget(npc.profile(),npc.getUUID())) setDirty();
    }
    // Prepare every affected profile first. Never publish a partial change to the catalogue.
    String install(CustomNpc source,NpcConfig edited,List<NpcConfig.Quest> incoming,List<QuestCatalog.Chapter> chapters,Map<String,Integer> categories) {
        var renames=new HashMap<String,String>();
        var removed=new HashSet<String>();
        for(var q:tasks.list()) removed.add(q.id);
        for(var q:incoming) {
            var before=tasks.byKey(q.progressKey);
            if(before==null) continue;
            removed.remove(before.id);
            if(!q.id.equals(before.id)) renames.put(before.id,q.id);
        }
        var changed=new HashMap<UUID,Entry>();
        if(!renames.isEmpty() || !removed.isEmpty()) for(var pair:profiles.entrySet()) {
            if(pair.getKey().equals(source.profile())) continue;
            var e=pair.getValue();
            var copy=NpcConfig.parse(NpcConfig.JSON.toJson(e.config));
            if(copy==null) return "qiying.too_large";
            boolean detached=NpcEdits.detach(copy,removed);
            if(NpcEdits.remap(copy,renames) || detached) {
                if(!NpcNetwork.fits(copy)) return "qiying.too_large";
                changed.put(pair.getKey(),new Entry(copy,e.revision+1,e.uniqueId));
            }
        }
        if(!NpcConfig.JSON.toJson(tasks.list()).equals(NpcConfig.JSON.toJson(incoming))
            || !NpcConfig.JSON.toJson(tasks.chapters()).equals(NpcConfig.JSON.toJson(chapters))
            || !tasks.categories().equals(categories)) tasks.replace(incoming,chapters,categories);
        guides.prune(tasks);copies.remap(removed,renames);
        var server=source.level().getServer();
        boolean refresh=false;
        for(var row:changed.entrySet()) {
            if(lookup(row.getKey()).route.personal() && !row.getValue().config.route.personal()) {
                actors.disable(row.getKey());
                refresh=true;
            }
        }
        profiles.putAll(changed);
        if(!changed.isEmpty()) for(var level:server.getAllLevels()) {
            for(var ent:level.getAllEntities()) {
                if(ent instanceof CustomNpc n && changed.containsKey(n.profile())) apply(n,changed.get(n.profile()));
            }
            if(refresh) for(var player:level.players()) level.getChunkSource().move(player);
        }
        if(lookup(source.profile())==null || !NpcConfig.JSON.toJson(editorCopy(source)).equals(NpcConfig.JSON.toJson(edited))) update(source,edited);
        else setDirty();
        if(!removed.isEmpty()) for(var player:server.getPlayerList().getPlayers()) {
            tasks.purge(NpcNetwork.playerData(player));
            QuestTracker.sync(player);
            QuestBlocks.sync(player);
        }
        return null;
    }
    void delete(CustomNpc npc) {
        waiting.remove(npc.getUUID());
        var entry=profiles.get(npc.profile());
        if(entry!=null && npc.getUUID().equals(entry.uniqueId)) entry.uniqueId=null;
        if(entry!=null && entry.config.natural && (entry.config.unique || npc.profile().equals(npc.getUUID()))) {
            var copy=editorCopy(npc); copy.natural=false; update(npc,copy);
        }
        if(npc.getTradingPlayer() instanceof ServerPlayer p) p.closeContainer();
        npc.setTradingPlayer(null);
        actors.change(npc,false);
        forget(npc);
        npc.discard();
        setDirty();
    }
    void update(CustomNpc npc, NpcConfig newConfig) {
        boolean changed=npc.config.route.personal()!=newConfig.route.personal();
        var old = profiles.get(npc.profile());
        int rev = revision(npc) + 1;
        boolean newUnique = newConfig.unique && (old == null || !old.config.unique);
        UUID keeper = newConfig.unique ? (newUnique || old.uniqueId == null ? npc.getUUID() : old.uniqueId) : null;
        var e = new Entry(newConfig, rev, keeper);
        profiles.put(npc.profile(), e);
        if (!newConfig.faction.isBlank()) factions.put(newConfig.faction, new Faction(newConfig.enemies, newConfig.hostilePlayers));
        npc.profile = npc.profile();
        if(newConfig.route.personal()) actors.change(npc,true);
        else actors.disable(npc.profile());
        if (newConfig.unique) waiting.entrySet().removeIf(x -> x.getValue().profile.equals(npc.profile()) && !x.getKey().equals(keeper));
        for (ServerLevel level : npc.level().getServer().getAllLevels()) {
            var related = new ArrayList<CustomNpc>();
            for (var ent : level.getAllEntities()) if (ent instanceof CustomNpc n && n.profile().equals(npc.profile()) && n.isAlive()) related.add(n);
            for (var n : related) if (n.owner()==null && keeper != null && !keeper.equals(n.getUUID())) n.discard(); else apply(n,e);
            if(changed) for(var player:level.players()) level.getChunkSource().move(player);
        }
        setDirty();
    }
    private static void apply(CustomNpc n, Entry e) {
        if (n.revision != e.revision) {
            if (!NpcConfig.JSON.toJson(n.config.trades).equals(NpcConfig.JSON.toJson(e.config.trades))) {
                if (n.getTradingPlayer() instanceof ServerPlayer p && p.containerMenu instanceof net.minecraft.world.inventory.MerchantMenu) p.closeContainer();
                n.resetOffers();
            }
            boolean samePath=n.config.route.mode.equals(e.config.route.mode) && n.config.route.points.equals(e.config.route.points);
            var travel=new CompoundTag();
            if(samePath) n.writeTravel(travel);
            n.configure(e.config, false, true); n.revision = e.revision;
            if(samePath) n.readTravel(travel);
            if(n.owner()!=null && n.config.route.personal() && !n.config.route.points.isEmpty()) n.anchor=n.config.route.points.getFirst().pos();
        }
    }
    boolean hostileToPlayers(NpcConfig c) {
        if (NpcConfig.preset(c.faction)) return NpcConfig.HOSTILE.equals(c.faction);
        var f = factions.get(c.faction);
        return f != null ? f.players : c.hostilePlayers;
    }
    boolean hostile(NpcConfig a, NpcConfig b) {
        return !a.faction.isBlank() && !b.faction.isBlank() && !a.faction.equals(b.faction) && (lists(a,b.faction) || lists(b,a.faction));
    }
    boolean hostileToMob(NpcConfig c, net.minecraft.world.entity.Mob mob) {
        if (c.faction.isBlank() || NpcConfig.NEUTRAL.equals(c.faction)) return false;
        return lists(c, NpcFactions.of(mob));
    }
    private boolean lists(NpcConfig c, String other) {
        if (c.faction.equals(other)) return false;
        switch (c.faction) {
            case NpcConfig.FRIENDLY: return NpcConfig.HOSTILE.equals(other);
            case NpcConfig.HOSTILE: return NpcConfig.FRIENDLY.equals(other);
            case NpcConfig.NEUTRAL: return false;
        }
        var f = factions.get(c.faction);
        return Arrays.stream((f == null ? c.enemies : f.enemies).split("[,，;；\\s]+"))
            .map(NpcConfig::factionKey).anyMatch(other::equals);
    }
    static void join(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof CustomNpc npc && npc.owner()==null && event.getLevel() instanceof ServerLevel level) {
            var world = of(level.getServer()); var e = world.profiles.get(npc.profile());
            if(e==null) {
                var safe=NpcActions.fromEntity(npc.config);
                if(safe!=npc.config) npc.configure(safe,false,false);
                boolean migrated=world.tasks.migrate(npc.profile(),npc.config);
                e=new Entry(npc.config,npc.revision+(migrated || npc.fromSpawner?1:0),npc.config.unique?npc.getUUID():null);
                world.profiles.put(npc.profile(),e);
                world.setDirty();
            }
            if (e.config.unique && e.uniqueId != null && !e.uniqueId.equals(npc.getUUID())) {
                world.forget(npc);event.setCanceled(true);return;
            }
            if(npc.revision==e.revision && npc.config!=e.config && (NpcActions.hasConsole(npc.config) || NpcActions.hasConsole(e.config)))
                npc.configure(e.config,false,true);
            apply(npc,e);
            if(npc.isAlive()) world.remember(npc);
        }
    }
    static void leave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if(event.getEntity() instanceof CustomNpc npc && npc.owner()==null && event.getLevel() instanceof ServerLevel level) {
            var world=of(level.getServer());
            var reason=npc.getRemovalReason();
            if(reason!=null && reason.shouldDestroy()) world.forget(npc);
            else if(reason!=net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION && npc.getHealth()>0) world.remember(npc);
        }
    }
    void death(CustomNpc npc, ServerLevel level) {
        forget(npc);
        var p = npc.profile(); var e = profiles.get(p); var c = npc.config;
        if (e == null && (c.respawn || c.natural || c.unique)) {
            e = new Entry(c, npc.revision, c.unique ? npc.getUUID() : null); profiles.put(p,e);
        }
        if (c.respawn) waiting.put(npc.getUUID(), new Life(p, level.dimension().location().toString(), (npc.anchor == null ? npc.blockPosition() : npc.anchor).asLong(), level.getGameTime() + c.cooldown * 20L, npc.naturalInstance));
        else if (e != null && npc.getUUID().equals(e.uniqueId)) e.uniqueId = null;
        setDirty();
    }
    static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % 5 == 0) {
            var world=of(level.getServer());
            world.actors.tick(level,world);
            if(level.getGameTime()%20!=0) return;
            world.respawn(level);
            if (level.getGameTime() % 200 == 0 && level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) world.natural(level);
        }
    }
    private void respawn(ServerLevel level) {
        String dim = level.dimension().location().toString();
        var iter = waiting.entrySet().iterator();
        while (iter.hasNext()) {
            var row = iter.next(); var l = row.getValue();
            if (!l.dimension.equals(dim) || level.getGameTime() < l.when) continue;
            var e = profiles.get(l.profile);
            if (e == null || !e.config.respawn || e.config.unique && !row.getKey().equals(e.uniqueId)) {
                if (e != null && row.getKey().equals(e.uniqueId)) e.uniqueId = null;
                iter.remove(); setDirty(); continue;
            }
            var pos = BlockPos.of(l.position);
            if (level.hasChunkAt(pos) && level.getEntity(row.getKey()) == null && spawn(level,e,l.profile,row.getKey(),pos,l.natural)) { iter.remove(); setDirty(); }
        }
    }
    private void natural(ServerLevel level) {
        if (profiles.values().stream().noneMatch(e -> e.config.natural)) return;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || level.random.nextInt(3) != 0) continue;
            var nearby = level.getEntitiesOfClass(CustomNpc.class, p.getBoundingBox().inflate(64), n -> n.naturalInstance && n.isAlive());
            if (nearby.size() >= 4) continue;
            double angle = level.random.nextDouble() * Math.PI * 2; int radius = 24 + level.random.nextInt(24);
            int x = p.getBlockX() + (int)(Math.cos(angle)*radius), z = p.getBlockZ() + (int)(Math.sin(angle)*radius);
            if (!level.hasChunkAt(new BlockPos(x, p.getBlockY(), z))) continue;
            var pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
            if (!level.getWorldBorder().isWithinBounds(pos) || level.getNearestPlayer(pos.getX()+.5, pos.getY(), pos.getZ()+.5, 24, false) != null) continue;
            if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP) || !level.getFluidState(pos).isEmpty()) continue;
            var biome = level.getBiome(pos); int light = level.getMaxLocalRawBrightness(pos);
            var choices = new ArrayList<Map.Entry<UUID,Entry>>(); int total = 0;
            for (var row : profiles.entrySet()) {
                var e = row.getValue(); var c = e.config;
                if (!c.natural || c.unique && e.uniqueId != null || c.light && (light < c.minLight || light > c.maxLight)) continue;
                boolean matches = false;
                for (String token : c.biomes.split("[,;\\s]+")) {
                    var id = ResourceLocation.tryParse(token.startsWith("#") ? token.substring(1) : token);
                    if (id == null) continue;
                    if (token.startsWith("#") ? biome.is(net.minecraft.tags.TagKey.create(Registries.BIOME,id)) : biome.is(id)) { matches = true; break; }
                }
                if (!matches) continue;
                choices.add(row); total += c.weight;
            }
            if (total == 0) continue;
            int roll = level.random.nextInt(total);
            for (var row : choices) if ((roll -= row.getValue().config.weight) < 0) {
                var id = UUID.randomUUID(); var e = row.getValue();
                if (spawn(level,e,row.getKey(),id,pos,true) && e.config.unique) { e.uniqueId = id; setDirty(); }
                break;
            }
        }
    }
    private static boolean spawn(ServerLevel level, Entry e, UUID profile, UUID id, BlockPos pos, boolean natural) {
        var npc = QiyingNpc.NPC.get().create(level); if (npc == null) return false;
        npc.setUUID(id); npc.profile = profile; npc.revision = e.revision; npc.anchor = pos.immutable(); npc.naturalInstance = natural;
        npc.configure(e.config,true,true); var feet=Ground.home(level,pos); npc.moveTo(feet.x,feet.y,feet.z,level.random.nextFloat()*360,0);
        return level.getWorldBorder().isWithinBounds(pos) && level.noCollision(npc) && level.addFreshEntity(npc);
    }
}
