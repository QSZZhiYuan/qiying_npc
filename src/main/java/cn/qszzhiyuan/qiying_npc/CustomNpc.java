package cn.qszzhiyuan.qiying_npc;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;
import java.util.Optional;
import java.util.function.BiPredicate;

public final class CustomNpc extends PathfinderMob implements GeoEntity, Merchant {
    private static final EntityDataAccessor<String> VISUAL = SynchedEntityData.defineId(CustomNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> FORCED_YAW = SynchedEntityData.defineId(CustomNpc.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Byte> PROTECTION = SynchedEntityData.defineId(CustomNpc.class,EntityDataSerializers.BYTE);
    // No viewer until pairing data arrives. A source stays hidden, a shared NPC uses
    // the zero UUID, and a personal actor names exactly one player on both sides.
    private static final EntityDataAccessor<Optional<UUID>> VIEWER = SynchedEntityData.defineId(CustomNpc.class,EntityDataSerializers.OPTIONAL_UUID);
    private static final float FREE_YAW = 1000f;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final ServerBossEvent bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
    NpcConfig config = NpcConfig.fresh();
    UUID profile;
    int revision;
    BlockPos anchor;
    boolean naturalInstance,fromSpawner;
    private String homeDimension="";
    private long returnAt=-1;
    private static final int HOME_TIMEOUT=100;
    private long nextHomePath;
    private final java.util.Set<UUID> listeners=new java.util.HashSet<>();
    private float beforeTalk;
    private RouteGoal routeGoal;
    boolean goingToB;
    void assignOwner(ServerPlayer player) {entityData.set(VIEWER,Optional.of(player.getUUID()));}
    UUID owner() {
        var viewer=entityData.get(VIEWER).orElse(null);
        return NpcNetwork.EMPTY.equals(viewer)?null:viewer;
    }
    boolean isRouteSource() {return !preview && entityData.get(VIEWER).isEmpty();}
    boolean visibleHere() {
        if(isRouteSource()) return false;
        if(!level().isClientSide || owner()==null) return true;
        var player=level().getPlayerByUUID(owner());
        return player!=null && player.isLocalPlayer();
    }
    boolean routePaused() {return isPassenger() || !listeners.isEmpty() || customer!=null || RouteTool.editing(this);}
    boolean visibleTo(Player p) {return !isRouteSource() && (owner()==null || owner().equals(p.getUUID()));}
    @Override public boolean broadcastToPlayer(ServerPlayer p) {return visibleTo(p) && super.broadcastToPlayer(p);}
    @Override public boolean shouldBeSaved() {return owner()==null && super.shouldBeSaved();}
    @Override public boolean canControlVehicle() {return false;}
    @Override public boolean saveAsPassenger(CompoundTag tag) {return owner()==null && super.saveAsPassenger(tag);}
    @Override public boolean canUsePortal(boolean passenger) {return !config.route.enabled() && super.canUsePortal(passenger);}
    @Override public boolean isPickable() {return visibleHere() && super.isPickable();}
    @Override public boolean canBeSeenAsEnemy() {return visibleHere() && !invincible() && super.canBeSeenAsEnemy();}
    @Override public boolean isAttackable() {return visibleHere() && !invincible() && super.isAttackable();}
    @Override public boolean canBeLeashed() {return (entityData.get(PROTECTION)&8)==0 && owner()==null && !isRouteSource() && super.canBeLeashed();}
    private boolean invincible() {return (entityData.get(PROTECTION)&1)!=0;}
    boolean protectedFrom(Player p) {
        return !visibleTo(p) || (entityData.get(PROTECTION)&7)!=0;
    }
    private boolean ignorePush(Entity other) {
        if(!visibleHere() || (entityData.get(PROTECTION)&16)!=0) return true;
        if(other instanceof Player p && (!visibleTo(p) || (entityData.get(PROTECTION)&32)!=0)) return true;
        return other instanceof CustomNpc n && (n.isRouteSource() || !java.util.Objects.equals(n.owner(),owner()));
    }
    @Override public boolean isPushable() {return visibleHere() && (entityData.get(PROTECTION)&16)==0 && super.isPushable();}
    @Override public void push(Entity other) {if(!ignorePush(other)) super.push(other);}
    @Override protected void doPush(Entity other) {if(!ignorePush(other)) super.doPush(other);}
    private boolean blocks(DamageSource src) {
        if(isRouteSource() || invincible() && !src.is(DamageTypes.GENERIC_KILL)) return true;
        if(src.getEntity() instanceof Player p && protectedFrom(p)) return true;
        if(src.getDirectEntity() instanceof Player p && protectedFrom(p)) return true;
        return src.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile shot
            && shot.getOwner() instanceof Player p && protectedFrom(p);
    }
    void writeTravel(CompoundTag t) {routeGoal.save(t);}
    void readTravel(CompoundTag t) {routeGoal.load(t);}
    void beginTalk(ServerPlayer p) {
        if(listeners.isEmpty()) beforeTalk=getYRot();
        if(!isPassenger()) getNavigation().stop();
        listeners.add(p.getUUID());
    }
    private void turn(float yaw) {
        setYRot(yaw);setYBodyRot(yaw);setYHeadRot(yaw);setXRot(0);
    }
    private void facing(ServerLevel level) {
        float yaw=config.rotate?FREE_YAW:(float)config.yaw;
        listeners.removeIf(id->{
            var p=level.getServer().getPlayerList().getPlayer(id);
            return p==null || !NpcNetwork.talking(p,this);
        });
        // The world keeps the pre-dialogue heading. Only the speaking client turns the model.
        if(!listeners.isEmpty()) {
            if(config.rotate) yaw=beforeTalk;
        } else if(routeGoal.moving() || returnAt>=0) yaw=FREE_YAW;
        entityData.set(FORCED_YAW,yaw);
        if(yaw!=FREE_YAW) turn(yaw);
    }
    private void homeTick(ServerLevel level) {
        // A route owns its endpoints and pauses too. Natural copies never follow the manual route.
        if(isPassenger() || !config.returnHome || anchor==null || (!naturalInstance && config.route.enabled())
            || (getTarget()!=null && getTarget().isAlive())) {
            if(!isPassenger() && returnAt>=0 && anchor!=null && anchor.equals(getNavigation().getTargetPos())) getNavigation().stop();
            returnAt=-1;
            return;
        }
        boolean sameLevel=homeDimension.equals(level.dimension().location().toString());
        Vec3 goal=Ground.home(level,anchor);
        Vec3 delta=goal.subtract(position());
        if(sameLevel && delta.lengthSqr()<=.04) {
            if(returnAt>=0) {
                getNavigation().stop();
                setDeltaMovement(0,getDeltaMovement().y,0);
                returnAt=-1;
            }
            return;
        }
        long now=level.getGameTime();
        if(returnAt<0) {
            returnAt=now+HOME_TIMEOUT;
            nextHomePath=now;
        }
        if(now<returnAt) {
            if(!sameLevel) return;
            // Vanilla paths can finish short of the block center. Walk the final step directly.
            if(delta.horizontalDistanceSqr()<.81 && Math.abs(delta.y)<.5) {
                getNavigation().stop();
                getMoveControl().setWantedPosition(goal.x,goal.y,goal.z,Math.min(.65,.14/config.speed));
            } else if(now>=nextHomePath && getNavigation().isDone()) {
                nextHomePath=now+10;
                if(level.hasChunkAt(anchor)) getNavigation().moveTo(goal.x,goal.y,goal.z,0,1.0);
            }
            return;
        }
        if(!resetHome(level)) returnAt=now+20;
    }
    boolean resetHome(ServerLevel level) {
        if(anchor==null) return false;
        var dim=net.minecraft.resources.ResourceLocation.tryParse(homeDimension);
        var home=dim==null?level:level.getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,dim));
        if(home==null || !home.getWorldBorder().isWithinBounds(anchor)) return false;
        Vec3 goal=Ground.home(home,anchor);
        if(!home.noCollision(this,getBoundingBox().move(goal.subtract(position())))) return false;
        getNavigation().stop();setTarget(null);setLastHurtByMob(null);setDeltaMovement(Vec3.ZERO);fallDistance=0;
        stopRiding();
        if(isLeashed()) dropLeash(true,true);
        returnAt=-1;
        routeGoal.reset();
        return teleportTo(home,goal.x,goal.y,goal.z,java.util.Set.of(),config.rotate?getYRot():(float)config.yaw,0);
    }
    void atDestination(boolean atB) {
        var idle=owner()==null?config.idle:config.route.idleAt(atB,config.idle);
        entityData.set(VISUAL,NpcConfig.JSON.toJson(config.visual(idle)));
    }
    private int swingDelay, replan;
    private Player customer;
    private MerchantOffers offers;
    private String cachedVisual;
    private NpcConfig.Visual renderData;
    private boolean preview;
    public String previewAnimation = "";
    private record Cue(String name, int ticks) {}
    private final java.util.ArrayDeque<Cue> cues = new java.util.ArrayDeque<>();
    private int remaining;
    private boolean resetMotion;
    private String strike="";
    private int strikeTicks;
    private double strikeSpeed;
    // Repeated attacks restart immediately. Never queue combat behind dialogue or play it after combat.
    void strike(String clip,double length,int interval) {
        int ticks=Math.clamp((int)Math.ceil(length)+1,2,interval);
        strike=clip;
        strikeTicks=ticks;
        strikeSpeed=Math.max(1,length/(ticks-1));
        idleStart=idleIndex=-1;
        resetMotion=true;
    }
    private int idleStart=-1, idleIndex=-1;
    private java.util.List<String> idleClips=java.util.List.of();
    void enqueue(String name,int duration) {
        if (cues.size()>=24) return;
        cues.addLast(new Cue(name,Math.clamp(duration,1,1200)));
        if(cues.size()==1) startCue();
    }
    private void startCue() {
        resetMotion=true;
        remaining=cues.isEmpty()?0:cues.getFirst().ticks;
        if (cue().equals("@swing")) swing(InteractionHand.MAIN_HAND,false);
    }
    String cue() { return strikeTicks>0?strike:cues.isEmpty()?"":cues.getFirst().name; }
    public static BiPredicate<CustomNpc, String> canAnimate = (npc, motion) -> false;

    public CustomNpc(EntityType<? extends PathfinderMob> t, Level level) {
        super(t, level);
        setPersistenceRequired();
        if (!level.isClientSide) configure(config, true, true);
    }
    UUID profile() { return profile == null ? getUUID() : profile; }
    public static AttributeSupplier.Builder attributes() {
        var builder=Mob.createMobAttributes().add(Attributes.ATTACK_DAMAGE, 3).add(Attributes.MOVEMENT_SPEED, .25)
            .add(Attributes.FOLLOW_RANGE, 24).add(Attributes.MAX_HEALTH, 20);
        net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.holders().forEach(h->{if(!builder.hasAttribute(h)) builder.add(h);});
        return builder;
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VIEWER,Optional.empty());
        builder.define(PROTECTION,(byte)0);
        builder.define(FORCED_YAW,FREE_YAW);
        builder.define(VISUAL, NpcConfig.JSON.toJson(NpcConfig.fresh().visual()));
    }
    public NpcConfig.Visual visual() {
        String json = entityData.get(VISUAL);
        if (!json.equals(cachedVisual)) { cachedVisual = json; renderData = NpcConfig.JSON.fromJson(json, NpcConfig.Visual.class);
            idleClips=NpcConfig.sequence(renderData.idle());idleIndex=idleStart=-1; }
        return renderData;
    }
    public void preview(NpcConfig config) {
        preview=true;
        // The editor renders every frame. Serialize the skin only when the appearance changes.
        var view=config.visual();
        if(!view.equals(visual())) entityData.set(VISUAL,NpcConfig.JSON.toJson(view));
        equip(config);
    }
    @Override public boolean shouldPlayAnimsWhileGamePaused() { return preview; }
    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar registrar) {
        registrar.add(new AnimationController<>(this, "motion", 3, state -> {
            boolean attacking=strikeTicks>0;
            state.getController().transitionLength(attacking?0:3).setAnimationSpeed(attacking?strikeSpeed:1);
            if(resetMotion) { state.getController().forceAnimationReset(); resetMotion=false; }
            if(!cue().isBlank() && !cue().startsWith("@") && canAnimate.test(this,cue())) {
                idleStart=-1;
                return state.setAndContinue(RawAnimation.begin().thenPlayAndHold(cue()));
            }
            boolean moving=state.isMoving() || cue().equals("@walk");
            String motion=motion(moving);
            if(motion.isBlank() || !canAnimate.test(this,motion)) return PlayState.STOP;
            if(!isPassenger() && !moving && visual().idleSeconds()>0 && !(preview && !previewAnimation.isBlank())) {
                int index=(tickCount-idleStart)/(visual().idleSeconds()*20);
                if(index!=idleIndex) {state.getController().forceAnimationReset();idleIndex=index;}
                return state.setAndContinue(RawAnimation.begin().thenPlayAndHold(motion));
            }
            return state.setAndContinue(RawAnimation.begin().thenLoop(motion));
        }));
    }
    public String motion(boolean moving) {
        var v=visual();
        if(preview && !previewAnimation.isBlank()) return previewAnimation;
        if(isPassenger()) {
            moving=false;
            if(!v.ride().isBlank() && canAnimate.test(this,v.ride())) {idleStart=idleIndex=-1;return v.ride();}
        }
        if(moving) {idleStart=idleIndex=-1;return v.walk();}
        if(idleClips.isEmpty()) return "";
        if(idleStart<0) {idleStart=tickCount;idleIndex=-1;}
        int period=v.idleSeconds()>0?v.idleSeconds():5;
        return idleClips.get(((tickCount-idleStart)/(period*20))%idleClips.size());
    }
    public boolean isPreview() { return preview; }
    public Component label() { return NpcText.styled(config.name); }
    void configure(NpcConfig c, boolean heal, boolean changeEquipment) {
        clearStats();
        if(!naturalInstance && c.route.personal() && owner()==null && !isRouteSource()) unRide();
        config = c;
        if(owner()==null) entityData.set(VIEWER,!naturalInstance && c.route.personal()?Optional.empty():Optional.of(NpcNetwork.EMPTY));
        routeGoal.reset();
        entityData.set(PROTECTION,(byte)((c.protection.equals("INVINCIBLE")?1:c.protection.equals("PLAYERS")?2:0)
            | (NpcConfig.FRIENDLY.equals(c.faction)?4:0) | (c.leashImmune || owner()!=null || isRouteSource()?8:0)
            | ("NONE".equals(c.pushing)?16:"EXCEPT_PLAYERS".equals(c.pushing)?32:0)));
        if(!c.returnHome || c.route.enabled()) returnAt=-1;
        if(!c.rotate) turn((float)c.yaw);
        entityData.set(FORCED_YAW,c.rotate?FREE_YAW:(float)c.yaw);
        atDestination(false);
        setCustomName(c.hideName ? null : label()); setCustomNameVisible(false);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(c.health);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(c.damage);
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(c.speed);
        applyStats();
        setHealth(heal ? getMaxHealth() : Math.min(getHealth(), getMaxHealth()));
        bar.setName(label()); bar.setColor(BossEvent.BossBarColor.valueOf(c.color)); bar.setVisible(c.boss);
        if (changeEquipment) equip(c);
        if (c.noEffects) removeAllEffects();
        getNavigation().stop(); setNoGravity(false); setTarget(null);
    }
    private AttributeInstance stat(NpcConfig.Stat stat) {
        var key=net.minecraft.resources.ResourceLocation.tryParse(stat.id);
        return key==null?null:net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.getHolder(key).map(this::getAttribute).orElse(null);
    }
    private void clearStats() {
        for(int i=0;i<config.attributes.size();i++) {
            var inst=stat(config.attributes.get(i));
            if(inst!=null) inst.removeModifier(QiyingNpc.id("stat_"+i));
        }
    }
    private void applyStats() {
        for(int i=0;i<config.attributes.size();i++) {
            var value=config.attributes.get(i);
            var inst=stat(value);
            if(inst==null) continue;
            inst.addTransientModifier(new AttributeModifier(QiyingNpc.id("stat_"+i),value.percent?value.value/100:value.value,
                value.percent?AttributeModifier.Operation.ADD_MULTIPLIED_BASE:AttributeModifier.Operation.ADD_VALUE));
        }
    }
    private void equip(NpcConfig c) {
        setItemSlot(EquipmentSlot.HEAD, RewardItems.stack(registryAccess(),c.head, 1)); setItemSlot(EquipmentSlot.CHEST, RewardItems.stack(registryAccess(),c.chest, 1));
        setItemSlot(EquipmentSlot.LEGS, RewardItems.stack(registryAccess(),c.legs, 1)); setItemSlot(EquipmentSlot.FEET, RewardItems.stack(registryAccess(),c.feet, 1));
        setItemSlot(EquipmentSlot.MAINHAND, RewardItems.stack(registryAccess(),c.main, 1)); setItemSlot(EquipmentSlot.OFFHAND, RewardItems.stack(registryAccess(),c.off, 1));
    }
    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new Goal() {
            { setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK)); }
            @Override public boolean canUse() { return !isPassenger() && getTarget() != null && isHostile(getTarget()); }
            @Override public boolean canContinueToUse() { return canUse(); }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void stop() { if(!isPassenger()) getNavigation().stop(); setNoGravity(false); }
            @Override public void tick() { pursue(); }
        });
        routeGoal=new RouteGoal(this);
        goalSelector.addGoal(3,routeGoal);
        goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(5, new RandomLookAroundGoal(this));
    }
    boolean isHostile(LivingEntity other) {
        if (isRouteSource() || other instanceof Player player && !visibleTo(player)) return false;
        if(other instanceof CustomNpc n && (n.isRouteSource() || n.invincible() || !java.util.Objects.equals(n.owner(),owner()))) return false;
        if (other == this || !other.isAlive() || other.level() != level() || !(level() instanceof ServerLevel server)) return false;
        var world = NpcWorld.of(server.getServer());
        if (other instanceof Player p) return !p.isCreative() && !p.isSpectator() && world.hostileToPlayers(config);
        if (other instanceof CustomNpc npc) return world.hostile(config, npc.config);
        return other instanceof Mob mob && mob.isAttackable() && !mob.isInvulnerable() && world.hostileToMob(config, mob);
    }
    private void pursue() {
        var target = getTarget(); if (target == null) return;
        double d = distanceToSqr(target);
        getLookControl().setLookAt(target, 30, 30);
        boolean fly = config.movement.equals("FLY") || config.movement.equals("BOTH") && Math.abs(target.getY() - getY()) > 1.15;
        boolean inReach = d <= config.range * config.range && getSensing().hasLineOfSight(target);
        if (fly) {
            getNavigation().stop(); setNoGravity(true);
            Vec3 delta = target.position().add(0, .35, 0).subtract(position());
            setDeltaMovement(inReach ? getDeltaMovement().scale(.45) : getDeltaMovement().scale(.55).add(delta.normalize().scale(getAttributeValue(Attributes.MOVEMENT_SPEED) * .63)));
        } else {
            setNoGravity(false);
            if (inReach) getNavigation().stop();
            else if (--replan <= 0) { getNavigation().moveTo(target, 1.0); replan = 8; }
        }
        if (inReach && swingDelay <= 0) {
            swingDelay = Math.max(2, (int)Math.round(20 / config.attacks));
            NpcNetwork.attack(this,swingDelay);
            swing(InteractionHand.MAIN_HAND); doHurtTarget(target);
        }
    }
    @Override public void tick() {
        if(!level().isClientSide && (entityData.get(PROTECTION)&8)!=0 && isLeashed()) dropLeash(true,true);
        if(!visibleHere()) {setDeltaMovement(Vec3.ZERO);return;}
        super.tick();
        if(strikeTicks>0 && (--strikeTicks==0 || !isAlive())) {
            strikeTicks=0;
            resetMotion=true;
        }
        if (remaining>0 && --remaining==0) { cues.removeFirst(); startCue(); }
        if (!(level() instanceof ServerLevel serverLevel)) {
            float yaw=entityData.get(FORCED_YAW);
            if(!preview && yaw!=FREE_YAW) turn(yaw);
            return;
        }
        if(!isAlive()) return;
        if(homeDimension.isEmpty()) homeDimension=serverLevel.dimension().location().toString();
        if (anchor == null) anchor = blockPosition();
        if (swingDelay > 0) swingDelay--;
        if (tickCount % 10 == 0) {
            if (getTarget() != null && (!isHostile(getTarget()) || distanceToSqr(getTarget()) > 32*32)) setTarget(null);
            if (getTarget() == null && getLastHurtByMob() != null && tickCount - getLastHurtByMobTimestamp() < 160
                && distanceToSqr(getLastHurtByMob()) < 32*32 && isHostile(getLastHurtByMob())) setTarget(getLastHurtByMob());
            if (getTarget() == null && config.aggressive) {
                LivingEntity best = null; double range=Math.min(128,getAttributeValue(Attributes.FOLLOW_RANGE));double bestD=range*range;
                for (LivingEntity other : serverLevel.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(range), this::isHostile)) {
                    double d = distanceToSqr(other);
                    if (d < bestD && getSensing().hasLineOfSight(other)) { bestD = d; best = other; }
                }
                setTarget(best);
            }
        }
        if (config.movement.equals("FLY") && getTarget() == null && !config.route.enabled()) {
            setNoGravity(returnAt<0);
            if(returnAt<0) setDeltaMovement(getDeltaMovement().scale(.72));
        }
        if (config.sunburn && tickCount % 20 == 0 && isSunBurnTick()) {
            if (getItemBySlot(EquipmentSlot.HEAD).isEmpty()) igniteForSeconds(8);
        }
        if (customer != null && (!(customer instanceof ServerPlayer p) || !p.isAlive() || p.level() != level() || p.distanceToSqr(this) > 64 || isHostile(p))) {
            if (customer instanceof ServerPlayer p && p.containerMenu instanceof net.minecraft.world.inventory.MerchantMenu) p.closeContainer();
            customer = null;
        }
        facing(serverLevel);
        homeTick(serverLevel);
        if (config.boss) bar.setProgress(getHealth() / getMaxHealth());
    }
    @Override public boolean canBeAffected(MobEffectInstance effect) {
        return (config == null || !config.noEffects && (!config.creature.equals("UNDEAD") || !effect.is(MobEffects.POISON) && !effect.is(MobEffects.REGENERATION))) && super.canBeAffected(effect);
    }
    @Override public boolean isInvertedHealAndHarm() { return config != null && config.creature.equals("UNDEAD"); }
    @Override protected int decreaseAirSupply(int air) { return config != null && config.creature.equals("AQUATIC") ? getMaxAirSupply() : super.decreaseAirSupply(air); }
    static void creatureDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof CustomNpc npc) || !(npc.level() instanceof ServerLevel level)) return;
        var source = event.getSource();
        if(npc.blocks(source)) {event.setCanceled(true);return;}
        if (source.getEntity() instanceof CustomNpc attacker && !attacker.isHostile(npc)) { event.setCanceled(true); return; }
        var kind = switch (npc.config.creature) {
            case "UNDEAD" -> net.minecraft.world.item.enchantment.Enchantments.SMITE;
            case "ARTHROPOD" -> net.minecraft.world.item.enchantment.Enchantments.BANE_OF_ARTHROPODS;
            case "AQUATIC" -> net.minecraft.world.item.enchantment.Enchantments.IMPALING;
            default -> null;
        };
        if (kind == null) return;
        ItemStack weapon = source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.AbstractArrow projectile ? projectile.getWeaponItem()
            : source.getDirectEntity() instanceof LivingEntity attacker ? attacker.getMainHandItem() : null;
        if (weapon == null || weapon.isEmpty()) return;
        var registered = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getHolder(kind);
        if (registered.isEmpty()) return;
        int power = net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(registered.get(), weapon);
        if (power > 0) event.setAmount(event.getAmount() + 2.5f * power);
    }
    @Override public boolean isInvulnerableTo(DamageSource source) { return blocks(source) || config != null && config.noSuffocate && source.is(DamageTypes.IN_WALL) || super.isInvulnerableTo(source); }
    @Override protected boolean shouldDropLoot() { return config.drops; }
    @Override protected void dropFromLootTable(DamageSource source, boolean recentlyHit) { }
    @Override protected void dropEquipment() { }
    @Override protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) { dropConfigured(level); }
    @Override public void die(DamageSource source) {
        boolean alreadyDead = dead;
        super.die(source);
        if (!alreadyDead && dead && level() instanceof ServerLevel level) {
            if(owner()==null) NpcWorld.of(level.getServer()).death(this, level);
            else RouteActors.died(this,level);
            bar.removeAllPlayers();
            if (customer instanceof ServerPlayer p && p.containerMenu instanceof net.minecraft.world.inventory.MerchantMenu) p.closeContainer();
            customer = null;
        }
    }
    private void dropConfigured(ServerLevel level) {
        for (var entry : config.loot) if (entry.weight == 0 && random.nextInt(100) < entry.chance) drop(entry);
        int total = config.loot.stream().mapToInt(e -> RewardItems.stack(registryAccess(),e.item, e.count).isEmpty() ? 0 : e.weight).sum();
        for (int i = 0; i < config.lootRolls && total > 0; i++) {
            int roll = random.nextInt(total);
            for (var entry : config.loot) if (!RewardItems.stack(registryAccess(),entry.item, entry.count).isEmpty() && (roll -= entry.weight) < 0) {
                if (random.nextInt(100) < entry.chance) drop(entry); break;
            }
        }
        if (config.deathXp > 0) ExperienceOrb.award(level, position(), config.deathXp);
    }
    private void drop(NpcConfig.Loot entry) { ItemStack stack = RewardItems.stack(registryAccess(),entry.item, entry.count); if (!stack.isEmpty()) spawnAtLocation(stack); }
    @Override public void startSeenByPlayer(ServerPlayer p) { super.startSeenByPlayer(p); if(visibleTo(p)) bar.addPlayer(p); }
    @Override public void stopSeenByPlayer(ServerPlayer p) { super.stopSeenByPlayer(p); bar.removePlayer(p); }
    @Override protected InteractionResult mobInteract(Player p, InteractionHand hand) {
        if(!visibleTo(p)) return InteractionResult.FAIL;
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if(p.getItemInHand(hand).is(QiyingNpc.RIDER.get())) return RidingTool.select(p,this);
        if(p.getItemInHand(hand).is(QiyingNpc.COPY.get())) {
            return p instanceof ServerPlayer sp?CopyTool.open(sp,this,null):InteractionResult.SUCCESS;
        }
        if(p.getItemInHand(hand).is(QiyingNpc.ROUTER.get())) {
            return p instanceof ServerPlayer sp ? RouteTool.open(sp,this,null) : InteractionResult.SUCCESS;
        }
        boolean edit = p.getItemInHand(hand).is(QiyingNpc.EDITOR.get());
        if (!edit && !p.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
        if (edit) return p instanceof ServerPlayer sp?NpcNetwork.openEditor(sp,this):InteractionResult.SUCCESS;
        // The server alone knows which opening is visible. Wait for its success before swinging.
        return p instanceof ServerPlayer sp?NpcNetwork.start(sp,this):InteractionResult.CONSUME;
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("QiyingConfig", NpcConfig.JSON.toJson(config));
        tag.putUUID("QiyingProfile", profile()); tag.putInt("QiyingRevision", revision); tag.putBoolean("QiyingNatural", naturalInstance);
        tag.putString("QiyingHomeDimension",homeDimension.isBlank()?level().dimension().location().toString():homeDimension);
        if(config.returnHome && returnAt>=0) tag.putLong("QiyingReturnAt",returnAt);
        if(routeGoal!=null && config.route.enabled()) writeTravel(tag);
        if (anchor != null) tag.putLong("QiyingAnchor", anchor.asLong());
        if (offers != null) MerchantOffers.CODEC.encodeStart(registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), offers).result().ifPresent(nbt -> tag.put("QiyingOffers", nbt));
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        // Install configured max health before vanilla restores current health.
        naturalInstance = tag.getBoolean("QiyingNatural");
        var c = NpcConfig.parse(tag.getString("QiyingConfig"));
        // Spawners construct a client-side display entity from NBT. Mob AI goals
        // exist only on the server, so this instance only needs its appearance.
        if(level().isClientSide) {
            super.readAdditionalSaveData(tag);
            if(c!=null) {config=c;preview(c);}
            return;
        }
        if (c != null) configure(c, false, false);
        super.readAdditionalSaveData(tag);
        fromSpawner=tag.getBoolean("QiyingSpawner");
        if (c != null) configure(c, fromSpawner, fromSpawner);
        if (tag.hasUUID("QiyingProfile")) profile = tag.getUUID("QiyingProfile");
        revision = tag.getInt("QiyingRevision");
        homeDimension=tag.getString("QiyingHomeDimension");
        if(config.returnHome && tag.contains("QiyingReturnAt")) returnAt=tag.getLong("QiyingReturnAt");
        if(config.route.enabled()) readTravel(tag);
        if (tag.contains("QiyingAnchor")) anchor = BlockPos.of(tag.getLong("QiyingAnchor"));
        if (tag.contains("QiyingOffers")) offers = MerchantOffers.CODEC.parse(registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), tag.get("QiyingOffers")).result().orElse(null);
    }
    void saveStock(CompoundTag t) {
        if(offers==null) {t.remove("Stock");return;}
        t.putInt("Trades",NpcConfig.JSON.toJson(config.trades).hashCode());
        MerchantOffers.CODEC.encodeStart(registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), offers)
            .result().ifPresent(tag->t.put("Stock",tag));
    }
    void loadStock(CompoundTag t) {
        if(t.contains("Stock") && t.getInt("Trades")==NpcConfig.JSON.toJson(config.trades).hashCode())
            offers=MerchantOffers.CODEC.parse(registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE),t.get("Stock")).result().orElse(null);
    }
    void resetOffers() { offers = null; }
    @Override public void setTradingPlayer(Player p) { customer = p; }
    @Override public Player getTradingPlayer() { return customer; }
    @Override public MerchantOffers getOffers() {
        if (offers == null) {
            offers = new MerchantOffers();
            for (var row : config.trades) {
                var cost = RewardItems.stack(registryAccess(),row.cost, row.costCount); var result = RewardItems.stack(registryAccess(),row.result, row.resultCount);
                if (!cost.isEmpty() && !result.isEmpty()) {
                    var patch=cost.getComponentsPatch().split();
                    if(!patch.removed().isEmpty()) continue;
                    var price=new ItemCost(cost.getItemHolder(),cost.getCount(),net.minecraft.core.component.DataComponentPredicate.allOf(patch.added()));
                    offers.add(new MerchantOffer(price,result,row.uses,0,0));
                }
            }
        }
        return offers;
    }
    @Override public void overrideOffers(MerchantOffers offers) { this.offers = offers; }
    @Override public void notifyTrade(MerchantOffer offer) { offer.increaseUses(); playSound(SoundEvents.VILLAGER_YES); }
    @Override public void notifyTradeUpdated(ItemStack stack) { }
    @Override public int getVillagerXp() { return 0; }
    @Override public void overrideXp(int xp) { }
    @Override public boolean showProgressBar() { return false; }
    @Override public SoundEvent getNotifyTradeSound() { return SoundEvents.VILLAGER_YES; }
    @Override public boolean isClientSide() { return level().isClientSide; }
}
