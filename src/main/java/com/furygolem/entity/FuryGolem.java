package com.furygolem.entity;

import com.furygolem.FuryGolemConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The Fury Golem: a three phase raid boss with a Hand-of-God style power set.
 *
 * Powers (mapped from Hand of God): Omega Beams (heat vision), Telekinetic Slam (telekinesis),
 * Sunfall / Moonfall (celestial), Time Stop (time), Time Rewind (time), Reality Warp (reality),
 * Blitz (super speed), Storm (electrokinesis), Parademon horde, Fury Leap and Omega Stomp.
 */
public class FuryGolem extends IronGolem implements Enemy {

    public enum Ability {
        NONE, BEAM, GRAB, SUNFALL, STOMP, TIME_STOP, LEAP, DASH, LIGHTNING, SUMMON, REALITY, REWIND,
        SONIC_PUNCH, LETHAL_CHOP, THUNDERCLAP, BARRAGE, GUARD, SKY_DIVE, CRUISE, CARRY
    }

    private static final int HISTORY = 100;
    private static final int DEATH_TICKS = 140;
    private static final int BEAM_CHARGE = 28;
    private static final int BEAM_FIRE = 50;

    private static final DustParticleOptions RED_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.08F, 0.05F), 2.4F);
    private static final DustParticleOptions SUN_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.6F, 0.1F), 2.6F);
    private static final DustParticleOptions MOON_DUST = new DustParticleOptions(new Vector3f(0.6F, 0.7F, 1.0F), 2.6F);
    private static final DustParticleOptions BLOOD_DUST = new DustParticleOptions(new Vector3f(0.55F, 0.0F, 0.02F), 1.4F);
    private static final DustParticleOptions BOLT_DUST = new DustParticleOptions(new Vector3f(1.0F, 1.0F, 0.4F), 1.6F);

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            this.getDisplayName(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_20);

    // ability state machine (server only)
    private Ability ability = Ability.NONE;
    private Ability lastAbility = Ability.NONE;
    private int abilityTick;
    private int cooldown = 60;
    private int rewindCooldown = 0;
    private int phase = 1;
    private int transitionTicks = 0;
    private boolean introTransition = false;
    private boolean introDone = false;

    // per ability scratch data
    private Vec3 aim = Vec3.ZERO;
    private final List<Vec3> marks = new ArrayList<>();
    private final Set<UUID> hitSet = new HashSet<>();
    private final List<ServerPlayer> frozen = new ArrayList<>();
    private LivingEntity grabbed;
    private boolean celestialIsSun = true;
    private Vec3 rewindPos;
    private float rewindHealth;
    private Vec3 dashDir = Vec3.ZERO;

    // history used by Time Rewind
    private final Vec3[] posHistory = new Vec3[HISTORY];
    private final float[] hpHistory = new float[HISTORY];
    private int historyIdx = 0;

    public FuryGolem(EntityType<? extends IronGolem> type, Level level) {
        super(type, level);
        this.xpReward = 12000;
        this.setPersistenceRequired();
        this.setMaxUpStep(2.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1024.0D)          // vanilla hard cap
                .add(Attributes.ATTACK_DAMAGE, 45.0D)
                .add(Attributes.ARMOR, 30.0D)                 // vanilla hard cap
                .add(Attributes.ARMOR_TOUGHNESS, 20.0D)       // vanilla hard cap
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.FOLLOW_RANGE, 64.0D)
                .add(Attributes.ATTACK_KNOCKBACK, 2.5D);
    }

    // ------------------------------------------------------------------ goals

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FuryMeleeGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 32.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, false, false, null));
    }

    private static class FuryMeleeGoal extends MeleeAttackGoal {
        private final FuryGolem golem;

        FuryMeleeGoal(FuryGolem golem) {
            super(golem, 1.3D, true);
            this.golem = golem;
        }

        @Override
        public boolean canUse() {
            return !golem.isBusy() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return !golem.isBusy() && super.canContinueToUse();
        }
    }

    public boolean isBusy() {
        return ability != Ability.NONE || transitionTicks > 0 || this.isDeadOrDying();
    }

    public int getPhase() {
        return phase;
    }

    // ------------------------------------------------------------------ boss bar & persistence

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        this.bossEvent.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossEvent.removePlayer(player);
    }

    @Override
    public void setCustomName(net.minecraft.network.chat.Component name) {
        super.setCustomName(name);
        this.bossEvent.setName(this.getDisplayName());
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("IntroDone", introDone);
        tag.putInt("RewindCooldown", rewindCooldown);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.introDone = tag.getBoolean("IntroDone");
        this.rewindCooldown = tag.getInt("RewindCooldown");
        if (this.hasCustomName()) {
            this.bossEvent.setName(this.getDisplayName());
        }
        this.setNoGravity(false);
        this.phase = phaseForHealth();
        applyPhaseStats();
    }

    @Override
    public void checkDespawn() {
        if (this.level().getDifficulty() == Difficulty.PEACEFUL) {
            this.discard();
            return;
        }
        super.checkDespawn();
    }

    // ------------------------------------------------------------------ damage rules

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);
        }
        if (this.isDeadOrDying() || transitionTicks > 0) {
            return false;
        }
        if (source.getEntity() == this || source.getDirectEntity() == this) {
            return false;
        }
        if (source.getEntity() instanceof Vex vex && vex.getOwner() == this) {
            return false;
        }
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.WITHER)
                || source.is(DamageTypes.CRAMMING)) {
            return false;
        }
        if (blocking && source.getEntity() != null) {
            Vec3 look = Vec3.directionFromRotation(0.0F, this.getYRot());
            Vec3 to = source.getEntity().position().subtract(this.position()).multiply(1.0D, 0.0D, 1.0D).normalize();
            if (look.dot(to) > 0.0D) {
                amount *= 0.3F; // absorbs 70% of frontal damage
                blockedHits++;
                playAt(SoundEvents.SHIELD_BLOCK, 3.0F, 0.5F);
            }
        }
        amount = Math.min(amount, (float) FuryGolemConfig.MAX_DAMAGE_PER_HIT.get().doubleValue());
        boolean hit = super.hurt(source, amount);
        if (hit && source.getEntity() instanceof Player && ability == Ability.NONE && cooldown > 12
                && this.random.nextInt(4) == 0) {
            cooldown = 12; // lashes out sooner when somebody lands a hit
        }
        return hit;
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return effect.getEffect().getCategory() != MobEffectCategory.HARMFUL;
    }

    @Override
    public void thunderHit(ServerLevel level, LightningBolt bolt) {
        // lightning is his friend
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity living) {
            Vec3 push = target.position().subtract(this.position()).multiply(1.0D, 0.0D, 1.0D).normalize();
            living.setDeltaMovement(living.getDeltaMovement().add(push.x * 2.0D, 0.9D, push.z * 2.0D));
            living.hurtMarked = true;
        }
        return hit;
    }

    // ------------------------------------------------------------------ main server tick

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(this.level() instanceof ServerLevel sl)) {
            return;
        }
        this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());

        // history for Time Rewind
        posHistory[historyIdx] = this.position();
        hpHistory[historyIdx] = this.getHealth();
        historyIdx = (historyIdx + 1) % HISTORY;

        if (this.tickCount % 20 == 0 && this.getHealth() < this.getMaxHealth()) {
            this.heal(2.0F);
        }
        if (rewindCooldown > 0) {
            rewindCooldown--;
        }

        tickLaunched(sl);
        tickBleed(sl);

        if (!introDone) {
            introDone = true;
            startTransition(true);
        }

        int newPhase = phaseForHealth();
        if (newPhase > phase) {
            phase = newPhase;
            applyPhaseStats();
            startTransition(false);
        }

        if (transitionTicks > 0) {
            tickTransition(sl);
            return;
        }

        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            if (ability != Ability.NONE) {
                endAbility();
            }
            return;
        }

        if (ability == Ability.NONE) {
            if (--cooldown <= 0) {
                chooseAbility(target);
            }
            return;
        }

        this.getNavigation().stop();
        runAbility(sl, target);
        abilityTick++;
    }

    private int phaseForHealth() {
        float ratio = this.getHealth() / this.getMaxHealth();
        if (ratio > 0.66F) {
            return 1;
        }
        return ratio > 0.33F ? 2 : 3;
    }

    private void applyPhaseStats() {
        double speed = phase == 1 ? 0.28D : phase == 2 ? 0.33D : 0.40D;
        double damage = phase == 1 ? 45.0D : phase == 2 ? 62.0D : 85.0D;
        this.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(speed);
        this.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(damage);
        this.bossEvent.setColor(phase == 1 ? BossEvent.BossBarColor.PURPLE
                : phase == 2 ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.WHITE);
    }

    private void startTransition(boolean intro) {
        endAbility();
        this.transitionTicks = intro ? 60 : 70;
        this.introTransition = intro;
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 8.0F, 0.5F);
    }

    private void tickTransition(ServerLevel sl) {
        transitionTicks--;
        this.getNavigation().stop();
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 3, getZ(), 12, 1.5, 2.5, 1.5, 0.02);
        sl.sendParticles(RED_DUST, getX(), getY() + 3, getZ(), 10, 2.0, 3.0, 2.0, 0.0);
        if (transitionTicks % 15 == 0) {
            this.level().playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 6.0F, 0.6F);
        }
        if (transitionTicks == 0) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1, getZ(), 1, 0, 0, 0, 0);
            this.level().playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 8.0F, 0.5F);
            blast(this.position(), 20.0D, introTransition ? 0.0F : scaled(20.0F), 3.0D);
            cooldown = 20;
        }
    }

    // ------------------------------------------------------------------ ability selection

    private void chooseAbility(LivingEntity target) {
        double dist = this.distanceTo(target);
        List<Ability> pool = new ArrayList<>();

        if (phase >= 3 && rewindCooldown <= 0 && hasLostALot()) {
            startAbility(Ability.REWIND, target);
            return;
        }

        add(pool, Ability.BEAM, dist > 6.0D ? 3 : 1);
        add(pool, Ability.STOMP, dist < 10.0D ? 3 : 0);
        add(pool, Ability.LEAP, dist > 9.0D ? 3 : 0);
        add(pool, Ability.GRAB, dist < 30.0D ? 2 : 0);
        if (phase >= 2) {
            add(pool, Ability.LIGHTNING, 2);
            add(pool, Ability.SUNFALL, 2);
            add(pool, Ability.TIME_STOP, dist < 32.0D ? (phase >= 3 ? 2 : 1) : 0);
            add(pool, Ability.REALITY, FuryGolemConfig.REALITY_WARP.get() ? 1 : 0);
            add(pool, Ability.SUMMON, FuryGolemConfig.SUMMON_MINIONS.get() && countMinions() < 5 ? 2 : 0);
        }
        if (phase >= 3) {
            add(pool, Ability.DASH, 3);
        }
        boolean airborne = target.getY() - this.getY() > 6.0D || target.isFallFlying();
        add(pool, Ability.SONIC_PUNCH, dist < 16.0D ? 2 : 0);
        add(pool, Ability.LETHAL_CHOP, dist < 12.0D ? 2 : 0);
        add(pool, Ability.THUNDERCLAP, dist < 20.0D ? 2 : 0);
        add(pool, Ability.GUARD, dist < 10.0D ? 1 : 0);
        add(pool, Ability.SKY_DIVE, airborne ? 5 : 2);
        if (phase >= 2) {
            add(pool, Ability.BARRAGE, dist < 12.0D ? 2 : 0);
            add(pool, Ability.CARRY, dist < 28.0D ? 2 : 0);
            add(pool, Ability.CRUISE, (dist > 18.0D || airborne) ? 4 : 2);
        }
        if (airborne) {
            pool.removeIf(a -> a == Ability.STOMP || a == Ability.LEAP || a == Ability.LETHAL_CHOP
                    || a == Ability.BARRAGE || a == Ability.GUARD || a == Ability.GRAB);
        }
        pool.removeIf(a -> a == lastAbility);
        if (pool.isEmpty()) {
            add(pool, Ability.STOMP, 1);
        }
        startAbility(pool.get(this.random.nextInt(pool.size())), target);
    }

    private static void add(List<Ability> pool, Ability a, int weight) {
        for (int i = 0; i < weight; i++) {
            pool.add(a);
        }
    }

    private boolean hasLostALot() {
        float old = hpHistory[historyIdx];
        return posHistory[historyIdx] != null && old - this.getHealth() > this.getMaxHealth() * 0.08F;
    }

    private int countMinions() {
        return this.level().getEntitiesOfClass(Vex.class, this.getBoundingBox().inflate(48.0D),
                v -> v.getOwner() == this && v.isAlive()).size();
    }

    private void startAbility(Ability a, LivingEntity target) {
        this.ability = a;
        this.abilityTick = 0;
        this.marks.clear();
        this.hitSet.clear();
        this.grabbed = null;
        this.aim = Vec3.ZERO;
    }

    private void endAbility() {
        if (ability == Ability.TIME_STOP) {
            releaseFrozen();
        }
        if (ability != Ability.NONE) {
            lastAbility = ability;
        }
        ability = Ability.NONE;
        abilityTick = 0;
        marks.clear();
        hitSet.clear();
        grabbed = null;
        this.setNoGravity(false);
        blocking = false;
        slamming = false;
        cooldown = (phase == 1 ? 45 : phase == 2 ? 30 : 14) + this.random.nextInt(20);
    }

    private void runAbility(ServerLevel sl, LivingEntity t) {
        this.getLookControl().setLookAt(t, 40.0F, 40.0F);
        switch (ability) {
            case BEAM -> tickBeam(sl, t);
            case GRAB -> tickGrab(sl, t);
            case SUNFALL -> tickSunfall(sl, t);
            case STOMP -> tickStomp(sl);
            case TIME_STOP -> tickTimeStop(sl, t);
            case LEAP -> tickLeap(sl, t);
            case DASH -> tickDash(sl, t);
            case LIGHTNING -> tickLightning(sl, t);
            case SUMMON -> tickSummon(sl, t);
            case REALITY -> tickReality(sl);
            case REWIND -> tickRewind(sl);
            case SONIC_PUNCH -> tickSonicPunch(sl, t);
            case LETHAL_CHOP -> tickChop(sl, t);
            case THUNDERCLAP -> tickThunderclap(sl, t);
            case BARRAGE -> tickBarrage(sl, t);
            case GUARD -> tickGuard(sl, t);
            case SKY_DIVE -> tickSkyDive(sl, t);
            case CRUISE -> tickCruise(sl, t);
            case CARRY -> tickCarry(sl, t);
            default -> endAbility();
        }
    }

    // ------------------------------------------------------------------ OMEGA BEAMS (heat vision)

    private void tickBeam(ServerLevel sl, LivingEntity t) {
        Vec3 eye = this.getEyePosition();
        Vec3 want = t.getEyePosition().subtract(eye).normalize();
        if (abilityTick == 0) {
            aim = want;
            playAt(SoundEvents.WARDEN_SONIC_CHARGE, 6.0F, 0.6F);
        }
        if (abilityTick < BEAM_CHARGE) {
            aim = want;
            sl.sendParticles(RED_DUST, eye.x + aim.x, eye.y + aim.y, eye.z + aim.z, 6, 0.6, 0.6, 0.6, 0.0);
            sl.sendParticles(ParticleTypes.FLAME, eye.x, eye.y, eye.z, 2, 0.3, 0.3, 0.3, 0.02);
        } else {
            if (abilityTick == BEAM_CHARGE) {
                playAt(SoundEvents.WARDEN_SONIC_BOOM, 8.0F, 0.5F);
            }
            aim = aim.lerp(want, 0.07D).normalize();
            fireBeam(sl, eye);
        }
        if (abilityTick >= BEAM_CHARGE + BEAM_FIRE) {
            endAbility();
        }
    }

    private void fireBeam(ServerLevel sl, Vec3 eye) {
        Vec3 end = eye.add(aim.scale(48.0D));
        BlockHitResult hit = sl.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        Vec3 stop = hit.getType() == HitResult.Type.MISS ? end : hit.getLocation();
        double len = eye.distanceTo(stop);
        for (double d = 1.0D; d < len; d += 0.9D) {
            Vec3 p = eye.add(aim.scale(d));
            sl.sendParticles(RED_DUST, p.x, p.y, p.z, 1, 0.06, 0.06, 0.06, 0.0);
        }
        sl.sendParticles(ParticleTypes.FLAME, stop.x, stop.y, stop.z, 8, 0.5, 0.5, 0.5, 0.05);

        if (abilityTick % 5 == 0) {
            AABB box = new AABB(eye, stop).inflate(2.0D);
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, box, this::isHostileTo)) {
                double reach = 1.5D + e.getBbWidth() / 2.0D;
                if (distanceToSegment(e.getBoundingBox().getCenter(), eye, stop) <= reach) {
                    e.hurt(this.damageSources().indirectMagic(this, this), scaled(12.0F));
                    e.setSecondsOnFire(6);
                }
            }
        }
        if (abilityTick % 8 == 0) {
            explodeAt(stop.x, stop.y, stop.z, 2.5F, true);
        }
    }

    // ------------------------------------------------------------------ TELEKINETIC SLAM

    private void tickGrab(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            if (this.distanceTo(t) > 32.0F || !this.hasLineOfSight(t)) {
                endAbility();
                return;
            }
            grabbed = t;
            playAt(SoundEvents.ELDER_GUARDIAN_CURSE, 5.0F, 0.5F);
        }
        if (grabbed == null || !grabbed.isAlive()) {
            endAbility();
            return;
        }
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.getYRot());
        Vec3 hold = this.position().add(fwd.scale(2.5D)).add(0.0D, this.getBbHeight() + 0.5D, 0.0D);

        if (abilityTick < 50) {
            Vec3 to = hold.subtract(grabbed.position());
            grabbed.setDeltaMovement(to.scale(0.25D));
            grabbed.hurtMarked = true;
            grabbed.fallDistance = 0.0F;
            sl.sendParticles(RED_DUST, grabbed.getX(), grabbed.getY() + 1, grabbed.getZ(), 8, 0.5, 0.8, 0.5, 0.0);
            if (abilityTick % 10 == 5) {
                grabbed.hurt(this.damageSources().indirectMagic(this, this), scaled(6.0F));
            }
        } else if (abilityTick == 50) {
            grabbed.setDeltaMovement(fwd.x * 1.2D, -3.0D, fwd.z * 1.2D);
            grabbed.hurtMarked = true;
            playAt(SoundEvents.IRON_GOLEM_ATTACK, 4.0F, 0.5F);
            this.level().broadcastEntityEvent(this, (byte) 4);
        } else if (abilityTick > 52 && (grabbed.onGround() || grabbed.horizontalCollision) || abilityTick > 90) {
            Vec3 p = grabbed.position();
            grabbed.hurt(this.damageSources().indirectMagic(this, this), scaled(35.0F));
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            explodeAt(p.x, p.y, p.z, 3.0F, false);
            blast(p, 7.0D, scaled(15.0F), 1.5D);
            endAbility();
        }
    }

    // ------------------------------------------------------------------ SUNFALL / MOONFALL

    private void tickSunfall(ServerLevel sl, LivingEntity t) {
        final int fall = 60;
        if (abilityTick == 0) {
            celestialIsSun = sl.isDay();
            marks.add(t.position());
            for (int i = 0; i < 2; i++) {
                marks.add(t.position().add((random.nextDouble() - 0.5D) * 14.0D, 0.0D, (random.nextDouble() - 0.5D) * 14.0D));
            }
            playAt(SoundEvents.BEACON_ACTIVATE, 8.0F, 0.5F);
        }
        DustParticleOptions dust = celestialIsSun ? SUN_DUST : MOON_DUST;
        ParticleOptions core = celestialIsSun ? ParticleTypes.FLAME : ParticleTypes.SOUL_FIRE_FLAME;
        double progress = Math.min(1.0D, abilityTick / (double) fall);
        for (Vec3 m : marks) {
            double h = 60.0D * (1.0D - progress * progress);
            if (abilityTick % 2 == 0) {
                for (int i = 0; i < 24; i++) {
                    double a = i / 24.0D * Math.PI * 2.0D;
                    sl.sendParticles(dust, m.x + Math.cos(a) * 9.0D, m.y + 0.2D, m.z + Math.sin(a) * 9.0D, 1, 0, 0, 0, 0);
                }
            }
            sl.sendParticles(core, m.x, m.y + h, m.z, 40, 1.6, 1.6, 1.6, 0.02);
            sl.sendParticles(dust, m.x, m.y + h, m.z, 12, 2.0, 2.0, 2.0, 0.0);
        }
        if (abilityTick == fall) {
            for (Vec3 m : marks) {
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, m.x, m.y + 1, m.z, 1, 0, 0, 0, 0);
                explodeAt(m.x, m.y, m.z, celestialIsSun ? 6.0F : 5.0F, celestialIsSun);
                blast(m, 10.0D, scaled(50.0F), 2.2D);
                if (!celestialIsSun) {
                    for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, new AABB(m, m).inflate(10.0D), this::isHostileTo)) {
                        e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 100, 0));
                    }
                }
            }
            playAt(SoundEvents.GENERIC_EXPLODE, 10.0F, 0.4F);
        }
        if (abilityTick >= fall + 6) {
            endAbility();
        }
    }

    // ------------------------------------------------------------------ OMEGA STOMP

    private void tickStomp(ServerLevel sl) {
        final int windup = 16;
        if (abilityTick == 0 || abilityTick == 8) {
            this.level().broadcastEntityEvent(this, (byte) 4);
        }
        if (abilityTick == windup) {
            playAt(SoundEvents.GENERIC_EXPLODE, 8.0F, 0.5F);
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 0.5, getZ(), 1, 0, 0, 0, 0);
            hitSet.clear();
        }
        if (abilityTick > windup) {
            double r = 1.0D + (abilityTick - windup) * 1.1D;
            for (int i = 0; i < 48; i++) {
                double a = i / 48.0D * Math.PI * 2.0D;
                sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX() + Math.cos(a) * r, getY() + 0.3D, getZ() + Math.sin(a) * r, 1, 0.1, 0.2, 0.1, 0.01);
                if (i % 3 == 0) {
                    sl.sendParticles(RED_DUST, getX() + Math.cos(a) * r, getY() + 0.5D, getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
            }
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(r + 2.0D, 4.0D, r + 2.0D), this::isHostileTo)) {
                if (hitSet.contains(e.getUUID())) {
                    continue;
                }
                double dx = e.getX() - getX();
                double dz = e.getZ() - getZ();
                double d = Math.sqrt(dx * dx + dz * dz);
                // jump over the wave to dodge it
                if (Math.abs(d - r) <= 1.8D && e.getY() - getY() < 1.6D) {
                    hitSet.add(e.getUUID());
                    e.hurt(this.damageSources().indirectMagic(this, this), scaled(28.0F));
                    Vec3 push = new Vec3(dx, 0, dz).normalize();
                    e.setDeltaMovement(push.x * 1.8D, 1.0D, push.z * 1.8D);
                    e.hurtMarked = true;
                }
            }
        }
        if (abilityTick >= windup + 18) {
            endAbility();
        }
    }

    // ------------------------------------------------------------------ TIME STOP

    private void tickTimeStop(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            frozen.clear();
            frozen.addAll(sl.getEntitiesOfClass(ServerPlayer.class, this.getBoundingBox().inflate(48.0D),
                    p -> !p.isCreative() && !p.isSpectator() && p.isAlive()));
            if (frozen.isEmpty()) {
                endAbility();
                return;
            }
            playAt(SoundEvents.ELDER_GUARDIAN_CURSE, 10.0F, 0.4F);
            for (ServerPlayer p : frozen) {
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 9, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 9, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 80, 9, false, false));
            }
        }
        sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 3, getZ(), 40, 6, 4, 6, 0.1);

        if (abilityTick < 62) {
            for (ServerPlayer p : frozen) {
                double vy = p.onGround() ? 0.0D : Math.min(0.0D, p.getDeltaMovement().y);
                p.setDeltaMovement(0.0D, vy, 0.0D);
                p.hurtMarked = true;
                p.setSprinting(false);
            }
        }
        // free hits while time is stopped
        if (abilityTick >= 18 && abilityTick < 60 && abilityTick % 7 == 4 && !frozen.isEmpty()) {
            ServerPlayer victim = frozen.get(this.random.nextInt(frozen.size()));
            if (victim.isAlive()) {
                Vec3 off = Vec3.directionFromRotation(0.0F, victim.getYRot() + 180.0F).scale(2.8D);
                this.moveTo(victim.getX() + off.x, victim.getY(), victim.getZ() + off.z, victim.getYRot(), 0.0F);
                this.level().broadcastEntityEvent(this, (byte) 4);
                victim.hurt(this.damageSources().indirectMagic(this, this), scaled(18.0F));
                sl.sendParticles(ParticleTypes.CRIT, victim.getX(), victim.getY() + 1, victim.getZ(), 25, 0.5, 0.8, 0.5, 0.4);
                playAt(SoundEvents.IRON_GOLEM_ATTACK, 3.0F, 0.6F);
            }
        }
        if (abilityTick == 62) {
            for (ServerPlayer p : frozen) {
                if (!p.isAlive()) {
                    continue;
                }
                p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                p.removeEffect(MobEffects.WEAKNESS);
                p.removeEffect(MobEffects.DIG_SLOWDOWN);
                p.hurt(this.damageSources().indirectMagic(this, this), scaled(40.0F));
                Vec3 push = p.position().subtract(this.position()).multiply(1, 0, 1).normalize();
                p.setDeltaMovement(push.x * 3.5D, 1.4D, push.z * 3.5D);
                p.hurtMarked = true;
            }
            playAt(SoundEvents.GENERIC_EXPLODE, 8.0F, 0.6F);
            endAbility();
        }
    }

    private void releaseFrozen() {
        for (ServerPlayer p : frozen) {
            p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            p.removeEffect(MobEffects.WEAKNESS);
            p.removeEffect(MobEffects.DIG_SLOWDOWN);
        }
        frozen.clear();
    }

    // ------------------------------------------------------------------ FURY LEAP

    private void tickLeap(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            if (!this.onGround()) {
                endAbility();
                return;
            }
            Vec3 flat = t.position().subtract(this.position()).multiply(1, 0, 1);
            double dist = flat.length();
            Vec3 dir = flat.normalize();
            double speed = Math.min(dist / 10.5D, 3.0D);
            this.setDeltaMovement(dir.x * speed, 1.4D, dir.z * speed);
            this.hurtMarked = true;
            playAt(SoundEvents.IRON_GOLEM_ATTACK, 5.0F, 0.5F);
        }
        sl.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.3, getZ(), 6, 0.6, 0.2, 0.6, 0.02);
        if (abilityTick >= 6 && this.onGround()) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 0.5, getZ(), 1, 0, 0, 0, 0);
            explodeAt(getX(), getY(), getZ(), 3.0F, false);
            blast(this.position(), 9.0D, scaled(30.0F), 1.8D);
            endAbility();
        } else if (abilityTick > 70) {
            endAbility();
        }
    }

    // ------------------------------------------------------------------ BLITZ (super speed)

    private void tickDash(ServerLevel sl, LivingEntity t) {
        int seg = abilityTick % 16;
        if (seg == 0) {
            dashDir = t.position().subtract(this.position()).multiply(1, 0, 1).normalize();
            hitSet.clear();
            playAt(SoundEvents.PHANTOM_SWOOP, 6.0F, 0.5F);
        }
        if (seg >= 1 && seg <= 7) {
            this.setDeltaMovement(dashDir.x * 2.6D, this.getDeltaMovement().y, dashDir.z * 2.6D);
            this.hurtMarked = true;
            sl.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 2, getZ(), 10, 0.8, 1.5, 0.8, 0.02);
            sl.sendParticles(RED_DUST, getX(), getY() + 3, getZ(), 6, 0.8, 1.5, 0.8, 0.0);
            smashBlocks(sl, this.position().add(0.0D, 1.5D, 0.0D), 2.5D);
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(0.9D), this::isHostileTo)) {
                if (hitSet.add(e.getUUID())) {
                    e.hurt(this.damageSources().indirectMagic(this, this), scaled(26.0F));
                    e.setDeltaMovement(dashDir.x * 2.2D, 0.8D, dashDir.z * 2.2D);
                    e.hurtMarked = true;
                    this.level().broadcastEntityEvent(this, (byte) 4);
                }
            }
        }
        if (abilityTick >= 47) {
            endAbility();
        }
    }

    // ------------------------------------------------------------------ STORM (electrokinesis)

    private void tickLightning(ServerLevel sl, LivingEntity t) {
        int wave = abilityTick / 20;
        int w = abilityTick % 20;
        if (wave >= 3) {
            endAbility();
            return;
        }
        if (w == 0) {
            marks.clear();
            marks.add(t.position().add(t.getDeltaMovement().scale(10.0D)));
            for (int i = 0; i < 5; i++) {
                marks.add(t.position().add((random.nextDouble() - 0.5D) * 16.0D, 0.0D, (random.nextDouble() - 0.5D) * 16.0D));
            }
            playAt(SoundEvents.LIGHTNING_BOLT_THUNDER, 4.0F, 1.4F);
        }
        if (w < 14) {
            if (w % 3 == 0) {
                for (Vec3 m : marks) {
                    for (int i = 0; i < 12; i++) {
                        double a = i / 12.0D * Math.PI * 2.0D;
                        sl.sendParticles(BOLT_DUST, m.x + Math.cos(a) * 3.0D, m.y + 0.2D, m.z + Math.sin(a) * 3.0D, 1, 0, 0, 0, 0);
                    }
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, m.x, m.y + 1, m.z, 4, 0.4, 0.8, 0.4, 0.2);
                }
            }
        } else if (w == 14) {
            for (Vec3 m : marks) {
                BlockPos ground = sl.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(m));
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(sl);
                if (bolt != null) {
                    bolt.moveTo(Vec3.atBottomCenterOf(ground));
                    bolt.setDamage(scaled(15.0F));
                    sl.addFreshEntity(bolt);
                }
            }
        }
    }

    // ------------------------------------------------------------------ PARADEMON HORDE

    private void tickSummon(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            playAt(SoundEvents.EVOKER_PREPARE_SUMMON, 8.0F, 0.5F);
        }
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 3, getZ(), 12, 2.0, 2.5, 2.0, 0.03);
        if (abilityTick == 25) {
            int count = phase == 2 ? 3 : 5;
            for (int i = 0; i < count; i++) {
                Vex vex = EntityType.VEX.create(sl);
                if (vex == null) {
                    continue;
                }
                BlockPos at = this.blockPosition().offset(random.nextInt(9) - 4, 2 + random.nextInt(3), random.nextInt(9) - 4);
                vex.moveTo(at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
                vex.setOwner(this);
                vex.setBoundOrigin(this.blockPosition());
                vex.setLimitedLife(20 * 45);
                vex.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40.0D);
                vex.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(14.0D);
                vex.setHealth(40.0F);
                vex.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                vex.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
                sl.addFreshEntity(vex);
                vex.setTarget(t);
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, vex.getX(), vex.getY() + 0.5, vex.getZ(), 20, 0.4, 0.4, 0.4, 0.05);
            }
            playAt(SoundEvents.EVOKER_CAST_SPELL, 8.0F, 0.5F);
        }
        if (abilityTick >= 40) {
            endAbility();
        }
    }

    // ------------------------------------------------------------------ REALITY WARP

    private void tickReality(ServerLevel sl) {
        if (abilityTick == 0) {
            playAt(SoundEvents.END_PORTAL_SPAWN, 8.0F, 0.6F);
            for (ServerPlayer p : sl.getEntitiesOfClass(ServerPlayer.class, this.getBoundingBox().inflate(28.0D),
                    pl -> !pl.isCreative() && !pl.isSpectator())) {
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 160, 0));
                p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0));
            }
        }
        sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 1, getZ(), 30, 8, 2, 8, 0.2);
        if (canGrief() && FuryGolemConfig.REALITY_WARP.get()) {
            double maxR = Math.min(20.0D, 4.0D + abilityTick * 0.3D);
            for (int i = 0; i < 40; i++) {
                double a = random.nextDouble() * Math.PI * 2.0D;
                double r = 2.0D + random.nextDouble() * maxR;
                BlockPos col = BlockPos.containing(getX() + Math.cos(a) * r, getY(), getZ() + Math.sin(a) * r);
                BlockPos top = sl.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col).below();
                if (Math.abs(top.getY() - getY()) <= 8.0D) {
                    warpBlock(sl, top);
                }
            }
        }
        if (abilityTick >= 70) {
            endAbility();
        }
    }

    private void warpBlock(ServerLevel sl, BlockPos pos) {
        BlockState state = sl.getBlockState(pos);
        if (state.isAir() || state.hasBlockEntity() || state.is(BlockTags.WITHER_IMMUNE)
                || !state.getFluidState().isEmpty() || state.getDestroySpeed(sl, pos) < 0.0F) {
            return;
        }
        double r = random.nextDouble();
        Block block = r < 0.42D ? Blocks.NETHERRACK
                : r < 0.68D ? Blocks.MAGMA_BLOCK
                : r < 0.85D ? Blocks.BLACKSTONE
                : r < 0.94D ? Blocks.CRYING_OBSIDIAN
                : Blocks.SOUL_SAND;
        sl.setBlock(pos, block.defaultBlockState(), 3);
        BlockPos above = pos.above();
        if (block == Blocks.NETHERRACK && sl.isEmptyBlock(above) && random.nextInt(4) == 0) {
            sl.setBlock(above, Blocks.FIRE.defaultBlockState(), 3);
        }
    }

    // ------------------------------------------------------------------ TIME REWIND

    private void tickRewind(ServerLevel sl) {
        if (abilityTick == 0) {
            rewindPos = posHistory[historyIdx];
            rewindHealth = hpHistory[historyIdx];
            if (rewindPos == null) {
                rewindCooldown = 200;
                endAbility();
                return;
            }
            playAt(SoundEvents.BEACON_DEACTIVATE, 8.0F, 0.5F);
        }
        double a = abilityTick * 0.6D;
        for (int i = 0; i < 3; i++) {
            double aa = a + i * Math.PI * 2.0D / 3.0D;
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX() + Math.cos(aa) * 2.5D, getY() + abilityTick * 0.2D, getZ() + Math.sin(aa) * 2.5D, 3, 0.1, 0.1, 0.1, 0.0);
        }
        if (abilityTick == 20) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1, getZ(), 1, 0, 0, 0, 0);
            this.moveTo(rewindPos.x, rewindPos.y, rewindPos.z, this.getYRot(), this.getXRot());
            float healed = Math.min(rewindHealth, this.getHealth() + this.getMaxHealth() * 0.15F);
            this.setHealth(Math.min(this.getMaxHealth(), Math.max(this.getHealth(), healed)));
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1, getZ(), 1, 0, 0, 0, 0);
            blast(this.position(), 10.0D, scaled(15.0F), 2.0D);
            rewindCooldown = 20 * 40;
            endAbility();
        }
    }

    // ------------------------------------------------------------------ GODHOOD (Viltrumite) POWER SET

    private static final class Launched {
        final LivingEntity entity;
        final float impact;
        int age;

        Launched(LivingEntity entity, float impact) {
            this.entity = entity;
            this.impact = impact;
        }
    }

    private static final class Bleed {
        final LivingEntity entity;
        final float perSecond;
        int ticks;

        Bleed(LivingEntity entity, int ticks, float perSecond) {
            this.entity = entity;
            this.ticks = ticks;
            this.perSecond = perSecond;
        }
    }

    private final List<Launched> launched = new ArrayList<>();
    private final List<Bleed> bleeding = new ArrayList<>();
    private boolean blocking = false;
    private int blockedHits = 0;
    private boolean slamming = false;
    private Vec3 diveDir = Vec3.ZERO;

    private boolean breakable(ServerLevel sl, BlockPos p, BlockState s) {
        return !s.isAir() && !s.hasBlockEntity() && s.getFluidState().isEmpty()
                && s.getDestroySpeed(sl, p) >= 0.0F && !s.is(BlockTags.WITHER_IMMUNE);
    }

    /** Deletes blocks in a sphere (supersonic flight / take-off / dive smash). */
    private void smashBlocks(ServerLevel sl, Vec3 c, double r) {
        if (!canGrief()) {
            return;
        }
        int ir = (int) Math.ceil(r);
        BlockPos base = BlockPos.containing(c);
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-ir, -ir, -ir), base.offset(ir, ir, ir))) {
            if (p.distToCenterSqr(c.x, c.y, c.z) > r * r) {
                continue;
            }
            if (breakable(sl, p, sl.getBlockState(p))) {
                sl.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
                if (++n >= 220) {
                    break;
                }
            }
        }
        if (n > 0) {
            sl.sendParticles(ParticleTypes.POOF, c.x, c.y, c.z, 6, r * 0.4, r * 0.4, r * 0.4, 0.05);
        }
    }

    /** Launches an entity "like a meteor": it explodes for extra damage when it hits something. */
    private void launch(LivingEntity e, Vec3 velocity, float impactDamage) {
        e.setDeltaMovement(velocity);
        e.hurtMarked = true;
        launched.removeIf(l -> l.entity == e);
        launched.add(new Launched(e, impactDamage));
    }

    private void tickLaunched(ServerLevel sl) {
        Iterator<Launched> it = launched.iterator();
        while (it.hasNext()) {
            Launched l = it.next();
            LivingEntity e = l.entity;
            l.age++;
            if (!e.isAlive() || l.age > 80) {
                it.remove();
                continue;
            }
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 1, e.getZ(), 3, 0.2, 0.2, 0.2, 0.01);
            sl.sendParticles(ParticleTypes.FLAME, e.getX(), e.getY() + 1, e.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
            if (l.age > 3 && (e.onGround() || e.horizontalCollision || e.verticalCollision)) {
                Vec3 p = e.position();
                e.hurt(this.damageSources().indirectMagic(this, this), l.impact);
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.x, p.y + 0.5, p.z, 1, 0, 0, 0, 0);
                explodeAt(p.x, p.y, p.z, 2.5F, false);
                it.remove();
            }
        }
    }

    private void tickBleed(ServerLevel sl) {
        Iterator<Bleed> it = bleeding.iterator();
        while (it.hasNext()) {
            Bleed b = it.next();
            if (!b.entity.isAlive() || --b.ticks <= 0) {
                it.remove();
                continue;
            }
            sl.sendParticles(BLOOD_DUST, b.entity.getX(), b.entity.getY() + 1.0D, b.entity.getZ(), 3, 0.25, 0.4, 0.25, 0.0);
            if (b.ticks % 20 == 0) {
                b.entity.hurt(this.damageSources().indirectMagic(this, this), b.perSecond);
            }
        }
    }

    /** Cone-shaped shockwave: damages, launches and (optionally) tears blocks out of the cone. */
    private void coneBlast(ServerLevel sl, Vec3 origin, Vec3 dir, double length, double cosHalf,
                           float damage, double launchSpeed, double up, float impact, boolean breakBlocks) {
        AABB box = new AABB(origin, origin.add(dir.scale(length))).inflate(length * 0.6D);
        for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, box, this::isHostileTo)) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(origin);
            double d = to.length();
            if (d > length || d < 1.0E-3D || to.scale(1.0D / d).dot(dir) < cosHalf) {
                continue;
            }
            e.hurt(this.damageSources().indirectMagic(this, this), damage);
            launch(e, new Vec3(dir.x * launchSpeed, up + dir.y * launchSpeed * 0.5D, dir.z * launchSpeed), impact);
        }
        if (breakBlocks && canGrief()) {
            int reach = (int) Math.min(length, 16.0D);
            BlockPos base = BlockPos.containing(origin);
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(base.offset(-reach, -reach, -reach), base.offset(reach, reach, reach))) {
                Vec3 v = Vec3.atCenterOf(p).subtract(origin);
                double d = v.length();
                if (d < 1.0D || d > reach || v.scale(1.0D / d).dot(dir) < cosHalf) {
                    continue;
                }
                if (breakable(sl, p, sl.getBlockState(p))) {
                    sl.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
                    if (++n >= 700) {
                        break;
                    }
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            Vec3 q = origin.add(dir.scale(this.random.nextDouble() * length));
            sl.sendParticles(ParticleTypes.EXPLOSION, q.x, q.y, q.z, 1,
                    length * 0.12D, length * 0.12D, length * 0.12D, 0.0D);
        }
        for (int i = 2; i < length; i += 4) {
            Vec3 q = origin.add(dir.scale(i));
            sl.sendParticles(ParticleTypes.SONIC_BOOM, q.x, q.y, q.z, 1, 0, 0, 0, 0);
        }
    }

    private Vec3 aimAt(LivingEntity t, Vec3 from) {
        return t.getBoundingBox().getCenter().subtract(from).normalize();
    }

    // --- Sonic Punch

    private void tickSonicPunch(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            this.level().broadcastEntityEvent(this, (byte) 4);
            playAt(SoundEvents.WARDEN_SONIC_CHARGE, 6.0F, 0.9F);
        }
        if (abilityTick < 12) {
            sl.sendParticles(RED_DUST, getX(), getY() + 3.5, getZ(), 8, 0.7, 0.7, 0.7, 0.0);
        }
        if (abilityTick == 12) {
            Vec3 origin = this.getEyePosition().add(0.0D, -1.0D, 0.0D);
            Vec3 dir = aimAt(t, origin);
            playAt(SoundEvents.WARDEN_SONIC_BOOM, 10.0F, 0.6F);
            coneBlast(sl, origin, dir, 18.0D, 0.87D, scaled(40.0F), 3.6D, 0.5D, scaled(25.0F), true);
        }
        if (abilityTick >= 20) {
            endAbility();
        }
    }

    // --- Lethal Chop (bleeds for 4 seconds)

    private void tickChop(ServerLevel sl, LivingEntity t) {
        if (abilityTick < 10 && this.distanceTo(t) > 4.5F) {
            Vec3 dir = t.position().subtract(this.position()).multiply(1, 0, 1).normalize();
            this.setDeltaMovement(dir.x * 1.5D, this.getDeltaMovement().y, dir.z * 1.5D);
            this.hurtMarked = true;
            sl.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.3, getZ(), 5, 0.6, 0.2, 0.6, 0.02);
        }
        if (abilityTick == 10) {
            this.level().broadcastEntityEvent(this, (byte) 4);
        }
        if (abilityTick == 12) {
            Vec3 fwd = Vec3.directionFromRotation(0.0F, this.getYRot());
            playAt(SoundEvents.PLAYER_ATTACK_SWEEP, 8.0F, 0.5F);
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(6.0D, 2.0D, 6.0D), this::isHostileTo)) {
                Vec3 to = e.position().subtract(this.position()).multiply(1, 0, 1);
                if (to.length() > 7.0D || (to.length() > 1.0D && to.normalize().dot(fwd) < 0.1D)) {
                    continue;
                }
                e.hurt(this.damageSources().indirectMagic(this, this), scaled(45.0F));
                bleeding.removeIf(b -> b.entity == e);
                bleeding.add(new Bleed(e, 80, scaled(18.0F)));
                sl.sendParticles(BLOOD_DUST, e.getX(), e.getY() + 1.2, e.getZ(), 30, 0.4, 0.6, 0.4, 0.0);
            }
            for (int i = -3; i <= 3; i++) {
                Vec3 q = this.position().add(0, 3.0D, 0).add(Vec3.directionFromRotation(0.0F, this.getYRot() + i * 22.0F).scale(3.5D));
                sl.sendParticles(ParticleTypes.SWEEP_ATTACK, q.x, q.y, q.z, 1, 0, 0, 0, 0);
            }
        }
        if (abilityTick >= 20) {
            endAbility();
        }
    }

    // --- Thunderclap

    private void tickThunderclap(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0 || abilityTick == 8) {
            this.level().broadcastEntityEvent(this, (byte) 4);
        }
        if (abilityTick < 14) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 3, getZ(), 10, 1.5, 1.0, 1.5, 0.2);
        }
        if (abilityTick == 14) {
            Vec3 origin = this.position().add(0.0D, 1.5D, 0.0D);
            Vec3 dir = aimAt(t, origin);
            playAt(SoundEvents.LIGHTNING_BOLT_THUNDER, 10.0F, 0.6F);
            playAt(SoundEvents.GENERIC_EXPLODE, 10.0F, 0.5F);
            coneBlast(sl, origin, dir, 20.0D, 0.71D, scaled(35.0F), 1.2D, 3.0D, scaled(20.0F), true);
        }
        if (abilityTick >= 24) {
            endAbility();
        }
    }

    // --- Barrage

    private void tickBarrage(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            playAt(SoundEvents.IRON_GOLEM_ATTACK, 5.0F, 0.6F);
        }
        if (this.distanceTo(t) > 4.0F) {
            this.getNavigation().moveTo(t, 1.9D);
        } else if (abilityTick % 2 == 0) {
            t.invulnerableTime = 0;
            t.hurt(this.damageSources().mobAttack(this), scaled(6.0F));
            Vec3 hold = this.position().subtract(t.position()).multiply(1, 0, 1).normalize().scale(-0.25D);
            t.setDeltaMovement(hold.x, Math.max(0.0D, t.getDeltaMovement().y), hold.z);
            t.hurtMarked = true;
            sl.sendParticles(ParticleTypes.CRIT, t.getX(), t.getY() + 1.2, t.getZ(), 10, 0.4, 0.5, 0.4, 0.3);
            if (abilityTick % 4 == 0) {
                this.level().broadcastEntityEvent(this, (byte) 4);
                playAt(SoundEvents.PLAYER_ATTACK_STRONG, 4.0F, 0.6F);
            }
        }
        if (abilityTick >= 70) {
            endAbility();
        }
    }

    // --- Block (70% of frontal damage absorbed, counters with a chop)

    private void tickGuard(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            blocking = true;
            blockedHits = 0;
            playAt(SoundEvents.SHIELD_BLOCK, 4.0F, 0.5F);
        }
        Vec3 f = Vec3.directionFromRotation(0.0F, this.getYRot()).scale(2.0D);
        sl.sendParticles(ParticleTypes.ENCHANTED_HIT, getX() + f.x, getY() + 3, getZ() + f.z, 6, 0.8, 1.5, 0.8, 0.1);
        if (blockedHits >= 2 && this.distanceTo(t) < 10.0F) {
            blocking = false;
            startAbility(Ability.LETHAL_CHOP, t);
            return;
        }
        if (abilityTick >= 40) {
            endAbility();
        }
    }

    // --- Fast Take-Off and supersonic dive bomb (flight)

    private void tickSkyDive(ServerLevel sl, LivingEntity t) {
        final int rise = 20;
        final int hover = 36;
        if (abilityTick == 0) {
            this.setNoGravity(true);
            this.getNavigation().stop();
            playAt(SoundEvents.FIREWORK_ROCKET_LAUNCH, 10.0F, 0.5F);
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 0.5, getZ(), 1, 0, 0, 0, 0);
            blast(this.position(), 7.0D, scaled(12.0F), 1.5D);
        }
        if (abilityTick < rise) {
            Vec3 flat = t.position().subtract(this.position()).multiply(1, 0, 1).normalize().scale(0.15D);
            this.setDeltaMovement(flat.x, 1.6D, flat.z);
            smashBlocks(sl, this.position().add(0.0D, this.getBbHeight() + 1.0D, 0.0D), 2.6D);
            sl.sendParticles(ParticleTypes.CLOUD, getX(), getY(), getZ(), 12, 1.0, 0.3, 1.0, 0.05);
        } else if (abilityTick < hover) {
            this.setDeltaMovement(this.getDeltaMovement().scale(0.55D));
            if (abilityTick == rise) {
                playAt(SoundEvents.WARDEN_SONIC_CHARGE, 8.0F, 0.6F);
            }
            sl.sendParticles(RED_DUST, getX(), getY() + 3, getZ(), 10, 1.2, 1.2, 1.2, 0.0);
        } else {
            if (abilityTick == hover) {
                diveDir = aimAt(t, this.position().add(0.0D, this.getBbHeight() / 2.0D, 0.0D));
                hitSet.clear();
                playAt(SoundEvents.WARDEN_SONIC_BOOM, 10.0F, 0.6F);
            }
            this.setDeltaMovement(diveDir.scale(3.2D));
            Vec3 mid = this.position().add(0.0D, this.getBbHeight() / 2.0D, 0.0D);
            smashBlocks(sl, mid, 2.6D);
            sl.sendParticles(ParticleTypes.CLOUD, mid.x, mid.y, mid.z, 14, 1.0, 1.2, 1.0, 0.05);
            sl.sendParticles(RED_DUST, mid.x, mid.y, mid.z, 8, 1.0, 1.2, 1.0, 0.0);
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(2.2D), this::isHostileTo)) {
                if (hitSet.add(e.getUUID())) {
                    e.hurt(this.damageSources().indirectMagic(this, this), scaled(60.0F));
                    launch(e, diveDir.scale(2.5D).add(0.0D, 0.4D, 0.0D), scaled(20.0F));
                }
            }
            boolean crash = abilityTick > hover + 2 && (this.verticalCollision || this.horizontalCollision || this.onGround());
            if (crash || abilityTick >= hover + 34) {
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 1, getZ(), 2, 1, 1, 1, 0);
                explodeAt(getX(), getY(), getZ(), 6.0F, false);
                blast(this.position(), 12.0D, scaled(40.0F), 2.5D);
                endAbility();
            }
        }
    }

    // --- Supersonic cruise: three passes that tear through blocks

    private void tickCruise(ServerLevel sl, LivingEntity t) {
        int pass = abilityTick / 34;
        int seg = abilityTick % 34;
        if (pass >= 3) {
            endAbility();
            return;
        }
        if (abilityTick == 0) {
            this.setNoGravity(true);
            this.getNavigation().stop();
            playAt(SoundEvents.FIREWORK_ROCKET_LAUNCH, 10.0F, 0.5F);
        }
        if (seg == 0) {
            diveDir = aimAt(t, this.position().add(0.0D, this.getBbHeight() / 2.0D, 0.0D));
            hitSet.clear();
            playAt(SoundEvents.WARDEN_SONIC_BOOM, 8.0F, 0.8F);
        }
        Vec3 mid = this.position().add(0.0D, this.getBbHeight() / 2.0D, 0.0D);
        if (seg < 6) {
            this.setDeltaMovement(0.0D, 1.0D, 0.0D);
            sl.sendParticles(ParticleTypes.CLOUD, getX(), getY(), getZ(), 8, 0.8, 0.2, 0.8, 0.05);
        } else if (seg < 28) {
            this.setDeltaMovement(diveDir.scale(2.8D));
            smashBlocks(sl, mid, 2.4D);
            sl.sendParticles(ParticleTypes.CLOUD, mid.x, mid.y, mid.z, 12, 1.0, 1.2, 1.0, 0.05);
            sl.sendParticles(RED_DUST, mid.x, mid.y, mid.z, 6, 1.0, 1.2, 1.0, 0.0);
            if (seg % 6 == 0) {
                sl.sendParticles(ParticleTypes.SONIC_BOOM, mid.x, mid.y, mid.z, 1, 0, 0, 0, 0);
            }
            for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, this.getBoundingBox().inflate(2.0D), this::isHostileTo)) {
                if (hitSet.add(e.getUUID())) {
                    e.hurt(this.damageSources().indirectMagic(this, this), scaled(35.0F));
                    launch(e, diveDir.scale(2.2D).add(0.0D, 0.3D, 0.0D), scaled(15.0F));
                }
            }
        } else {
            this.setDeltaMovement(this.getDeltaMovement().scale(0.5D));
        }
    }

    // --- Grab & Carry: fly the victim into the sky, then drive them into the ground

    private void tickCarry(ServerLevel sl, LivingEntity t) {
        if (abilityTick == 0) {
            if (this.distanceTo(t) > 28.0F || !this.hasLineOfSight(t)) {
                endAbility();
                return;
            }
            grabbed = t;
            slamming = false;
            this.setNoGravity(true);
            this.getNavigation().stop();
            playAt(SoundEvents.ELDER_GUARDIAN_CURSE, 5.0F, 0.5F);
        }
        if (grabbed == null || !grabbed.isAlive() || abilityTick > 140) {
            endAbility();
            return;
        }
        Vec3 fwd = Vec3.directionFromRotation(0.0F, this.getYRot());
        Vec3 hold = this.position().add(fwd.scale(1.8D)).add(0.0D, this.getBbHeight() * 0.55D, 0.0D);
        grabbed.setDeltaMovement(hold.subtract(grabbed.position()));
        grabbed.hurtMarked = true;
        sl.sendParticles(RED_DUST, grabbed.getX(), grabbed.getY() + 1, grabbed.getZ(), 6, 0.4, 0.6, 0.4, 0.0);

        if (!slamming) {
            Vec3 toVictim = grabbed.position().subtract(this.position());
            if (abilityTick < 10 && toVictim.length() > 4.0D) {
                this.setDeltaMovement(toVictim.normalize().scale(1.6D));
            } else {
                this.setDeltaMovement(0.0D, 1.5D, 0.0D);
                if (abilityTick % 10 == 0) {
                    grabbed.hurt(this.damageSources().indirectMagic(this, this), scaled(5.0F));
                }
                smashBlocks(sl, this.position().add(0.0D, this.getBbHeight() + 1.0D, 0.0D), 2.6D);
            }
            if (abilityTick >= 46 || (abilityTick > 12 && this.verticalCollision)
                    || this.getY() > sl.getMaxBuildHeight() - 8) {
                slamming = true;
                this.setDeltaMovement(Vec3.ZERO);
                playAt(SoundEvents.WARDEN_SONIC_BOOM, 8.0F, 0.6F);
            }
        } else {
            this.setDeltaMovement(0.0D, -3.2D, 0.0D);
            sl.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 2, getZ(), 12, 1.0, 1.5, 1.0, 0.05);
            smashBlocks(sl, this.position(), 2.4D);
            if (this.onGround() || this.verticalCollision) {
                Vec3 p = this.position();
                grabbed.hurt(this.damageSources().indirectMagic(this, this), scaled(60.0F));
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.x, p.y + 1, p.z, 2, 1, 1, 1, 0);
                smashBlocks(sl, p, 4.0D);
                explodeAt(p.x, p.y, p.z, 5.0F, false);
                blast(p, 12.0D, scaled(35.0F), 2.4D);
                endAbility();
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private float scaled(float base) {
        double phaseMult = 1.0D + 0.2D * (phase - 1);
        return (float) (base * phaseMult * FuryGolemConfig.DAMAGE_MULTIPLIER.get());
    }

    private boolean isHostileTo(LivingEntity e) {
        if (e == this || e instanceof FuryGolem || !e.isAlive() || e.isSpectator()) {
            return false;
        }
        if (e instanceof Vex vex && vex.getOwner() == this) {
            return false;
        }
        return !(e instanceof Player p && p.isCreative());
    }

    private boolean canGrief() {
        return FuryGolemConfig.BLOCK_DAMAGE.get() && ForgeEventFactory.getMobGriefingEvent(this.level(), this);
    }

    private void explodeAt(double x, double y, double z, float power, boolean fire) {
        boolean grief = canGrief();
        this.level().explode(this, x, y, z, power, fire && grief,
                grief ? Level.ExplosionInteraction.MOB : Level.ExplosionInteraction.NONE);
    }

    /** Armour-piercing area hit with outward knockback. */
    private void blast(Vec3 centre, double radius, float damage, double knock) {
        AABB box = new AABB(centre, centre).inflate(radius);
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, box, this::isHostileTo)) {
            double d = e.position().distanceTo(centre);
            if (d > radius) {
                continue;
            }
            if (damage > 0.0F) {
                float falloff = (float) (1.0D - (d / radius) * 0.6D);
                e.hurt(this.damageSources().indirectMagic(this, this), damage * falloff);
            }
            Vec3 push = e.position().subtract(centre).multiply(1.0D, 0.0D, 1.0D).normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(push.x * knock, 0.8D, push.z * knock));
            e.hurtMarked = true;
        }
    }

    private void playAt(SoundEvent sound, float volume, float pitch) {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), sound, SoundSource.HOSTILE, volume, pitch);
    }

    private static double distanceToSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double len2 = ab.lengthSqr();
        if (len2 < 1.0E-6D) {
            return p.distanceTo(a);
        }
        double t = Math.max(0.0D, Math.min(1.0D, p.subtract(a).dot(ab) / len2));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    // ------------------------------------------------------------------ death cinematic

    @Override
    public void die(DamageSource source) {
        super.die(source);
        this.bossEvent.setProgress(0.0F);
        this.setNoGravity(false);
        releaseFrozen();
        if (this.level() instanceof ServerLevel sl) {
            for (Vex vex : sl.getEntitiesOfClass(Vex.class, this.getBoundingBox().inflate(64.0D), v -> v.getOwner() == this)) {
                vex.kill();
            }
        }
    }

    @Override
    protected void tickDeath() {
        ++this.deathTime;
        if (this.level() instanceof ServerLevel sl) {
            for (int i = 0; i < 4; i++) {
                sl.sendParticles(ParticleTypes.EXPLOSION,
                        getX() + (random.nextDouble() - 0.5D) * getBbWidth(),
                        getY() + random.nextDouble() * getBbHeight(),
                        getZ() + (random.nextDouble() - 0.5D) * getBbWidth(), 1, 0, 0, 0, 0);
            }
            sl.sendParticles(RED_DUST, getX(), getY() + 3, getZ(), 15, 1.5, 3.0, 1.5, 0.0);
            if (this.deathTime % 12 == 0) {
                playAt(SoundEvents.GENERIC_EXPLODE, 4.0F, 0.6F + random.nextFloat() * 0.4F);
            }
            if (this.deathTime == DEATH_TICKS - 1) {
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, getX(), getY() + 2, getZ(), 3, 1.5, 1.5, 1.5, 0);
                playAt(SoundEvents.ENDER_DRAGON_DEATH, 10.0F, 0.5F);
            }
        }
        if (this.deathTime >= DEATH_TICKS && !this.level().isClientSide() && !this.isRemoved()) {
            this.level().broadcastEntityEvent(this, (byte) 60);
            this.remove(Entity.RemovalReason.KILLED);
        }
    }
}
