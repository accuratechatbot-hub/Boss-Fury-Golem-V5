package com.furygolem.godhood;

import com.furygolem.FuryGolemConfig;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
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
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Boss director for one Godhood Fury Golem. GodhoodCore's NPC AI keeps doing the Godhood melee and
 * flight (punch, chop, block, grab, dash, barrage, thunderclap, flight); this class layers the boss
 * on top: phases, health bar, regeneration and the Hand-of-God style powers.
 */
final class BossState {
    private enum Ability {
        NONE, BEAM, SUNFALL, LIGHTNING, TIME_STOP, REALITY, SUMMON, REWIND,
        H_BEAM, H_TELEKINESIS, H_SNAP, H_VOID, H_STORM, H_SPEED, H_REALITY, H_TIME
    }

    private static final int HISTORY = 100;
    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(1.0F, 0.08F, 0.05F), 2.4F);
    private static final DustParticleOptions SUN = new DustParticleOptions(new Vector3f(1.0F, 0.6F, 0.1F), 2.6F);
    private static final DustParticleOptions MOON = new DustParticleOptions(new Vector3f(0.6F, 0.7F, 1.0F), 2.6F);
    private static final DustParticleOptions BOLT = new DustParticleOptions(new Vector3f(1.0F, 1.0F, 0.4F), 1.6F);

    private final ResourceKey<Level> dimension;
    private final UUID id;
    private final ServerBossEvent bar = new ServerBossEvent(
            Component_name(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_20);
    private final Random rng = new Random();

    private int age;
    private int phase = 1;
    private int transition = 60;
    private boolean intro = true;
    private Ability ability = Ability.NONE;
    private Ability last = Ability.NONE;
    private int abilityTick;
    private int cooldown = 100;
    private int rewindCooldown;

    private Vec3 aim = Vec3.ZERO;
    private boolean sun = true;
    private final List<Vec3> marks = new ArrayList<>();
    private final List<ServerPlayer> frozen = new ArrayList<>();
    private final Vec3[] posHistory = new Vec3[HISTORY];
    private final float[] hpHistory = new float[HISTORY];
    private int historyIdx;
    private Vec3 rewindPos;
    private float rewindHp;
    private ServerPlayer npcRef;
    private boolean hogMarked;
    private int hogMarkAge;
    private float hogMarkHp;
    private int stormBolts;

    BossState(ResourceKey<Level> dimension, UUID id) {
        this.dimension = dimension;
        this.id = id;
    }

    private static net.minecraft.network.chat.Component Component_name() {
        return net.minecraft.network.chat.Component.literal("Fury Golem");
    }

    ResourceKey<Level> dimension() {
        return dimension;
    }

    UUID id() {
        return id;
    }

    boolean isInvulnerable() {
        return transition > 0;
    }

    void dispose() {
        releaseFrozen();
        cleanupHog();
        bar.removeAllPlayers();
    }

    // ------------------------------------------------------------------ main tick

    private int lastHitAge = -1000;

    void noteHit() {
        lastHitAge = age;
    }

    void tick(ServerLevel sl, ServerPlayer npc) {
        age++;
        npcRef = npc;
        hogMarkAge++;
        if (hogMarked && hogMarkAge > 900) {
            hogMarked = false;
        }
        bar.setProgress(Math.max(0.0F, npc.getHealth() / npc.getMaxHealth()));
        if (age % 10 == 0) {
            for (ServerPlayer p : sl.players()) {
                if (p.distanceToSqr(npc) < 128.0D * 128.0D) {
                    bar.addPlayer(p);
                } else {
                    bar.removePlayer(p);
                }
            }
        }
        posHistory[historyIdx] = npc.position();
        hpHistory[historyIdx] = npc.getHealth();
        historyIdx = (historyIdx + 1) % HISTORY;

        float regen = (float) FuryGolemConfig.GODHOOD_REGEN.get().doubleValue();
        if (regen > 0.0F && age % 20 == 0 && age - lastHitAge > 100 && npc.getHealth() < npc.getMaxHealth()) {
            npc.heal(regen);
        }
        if (rewindCooldown > 0) {
            rewindCooldown--;
        }

        int p = npc.getHealth() / npc.getMaxHealth() > 0.66F ? 1 : npc.getHealth() / npc.getMaxHealth() > 0.33F ? 2 : 3;
        if (p > phase) {
            phase = p;
            applyPhase(npc);
            end();
            transition = 70;
            intro = false;
            play(sl, npc, SoundEvents.ENDER_DRAGON_GROWL, 8.0F, 0.5F);
        }

        if (transition > 0) {
            transition--;
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, npc.getX(), npc.getY() + 3, npc.getZ(), 12, 1.5, 2.5, 1.5, 0.02);
            sl.sendParticles(RED, npc.getX(), npc.getY() + 3, npc.getZ(), 10, 2.0, 3.0, 2.0, 0.0);
            if (transition == 0) {
                sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, npc.getX(), npc.getY() + 1, npc.getZ(), 1, 0, 0, 0, 0);
                play(sl, npc, SoundEvents.GENERIC_EXPLODE, 8.0F, 0.5F);
                blast(sl, npc, npc.position(), 20.0D, intro ? 0.0F : scaled(20.0F), 3.0D);
                cooldown = 40;
            }
            return;
        }

        LivingEntity target = GodhoodLink.getTarget(npc);
        if (target == null || !target.isAlive()) {
            if (ability != Ability.NONE) {
                end();
            }
            return;
        }
        if (ability == Ability.NONE) {
            if (--cooldown <= 0) {
                choose(sl, npc, target);
            }
            return;
        }
        run(sl, npc, target);
        abilityTick++;
    }

    private void applyPhase(ServerPlayer npc) {
        float mult = phase == 1 ? 1.0F : phase == 2 ? 1.4F : 1.9F;
        GodhoodLink.setBaseDamage(npc, (float) FuryGolemConfig.GODHOOD_BASE_DAMAGE.get().doubleValue() * mult);
        bar.setColor(phase == 1 ? BossEvent.BossBarColor.PURPLE
                : phase == 2 ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.WHITE);
    }

    private void choose(ServerLevel sl, ServerPlayer npc, LivingEntity target) {
        List<Ability> pool = new ArrayList<>();
        float lost = hpHistory[historyIdx] - npc.getHealth();
        if (phase >= 3 && rewindCooldown <= 0 && posHistory[historyIdx] != null && lost > npc.getMaxHealth() * 0.08F) {
            start(Ability.REWIND);
            return;
        }
        add(pool, Ability.BEAM, 3);
        if (phase >= 2) {
            add(pool, Ability.SUNFALL, 2);
            add(pool, Ability.LIGHTNING, 2);
            add(pool, Ability.REALITY, FuryGolemConfig.REALITY_WARP.get() ? 1 : 0);
            add(pool, Ability.SUMMON, FuryGolemConfig.SUMMON_MINIONS.get() && countMinions(sl, npc) < 5 ? 2 : 0);
        }
        if (phase >= 3) {
            add(pool, Ability.TIME_STOP, 2);
        }
        if (FuryGolemConfig.HOG_POWERS.get() && HandOfGodLink.isLoaded()) {
            add(pool, Ability.H_BEAM, HandOfGodLink.laserRefusal(npc) == null ? 3 : 0);
            add(pool, Ability.H_TELEKINESIS, HandOfGodLink.canTelekinesis(npc, target) ? 2 : 0);
            add(pool, Ability.H_VOID, HandOfGodLink.canVoid(npc, target) ? 1 : 0);
            if (phase >= 2) {
                add(pool, Ability.H_SNAP, HandOfGodLink.canMatter(npc, target) ? 2 : 0);
                add(pool, Ability.H_STORM, HandOfGodLink.stormRefusal(npc) == null ? 2 : 0);
                add(pool, Ability.H_REALITY, 1);
                boolean worthRewinding = hogMarked && hogMarkAge > 100 && hogMarkHp - npc.getHealth() > npc.getMaxHealth() * 0.05F;
                add(pool, Ability.H_TIME, worthRewinding ? 5 : (hogMarked ? 0 : 1));
            }
            if (phase >= 3) {
                add(pool, Ability.H_SPEED, HandOfGodLink.speedRefusal(npc) == null ? 2 : 0);
            }
        }
        pool.removeIf(a -> a == last);
        if (pool.isEmpty()) {
            pool.add(Ability.BEAM);
        }
        start(pool.get(rng.nextInt(pool.size())));
    }

    private static void add(List<Ability> pool, Ability a, int weight) {
        for (int i = 0; i < weight; i++) {
            pool.add(a);
        }
    }

    private void start(Ability a) {
        ability = a;
        abilityTick = 0;
        marks.clear();
        aim = Vec3.ZERO;
    }

    private void end() {
        if (ability == Ability.TIME_STOP) {
            releaseFrozen();
        }
        cleanupHog();
        if (ability != Ability.NONE) {
            last = ability;
        }
        ability = Ability.NONE;
        abilityTick = 0;
        marks.clear();
        cooldown = (phase == 1 ? 140 : phase == 2 ? 100 : 70) + rng.nextInt(40);
    }

    private void run(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        switch (ability) {
            case BEAM -> beam(sl, npc, t);
            case SUNFALL -> sunfall(sl, npc, t);
            case LIGHTNING -> lightning(sl, npc, t);
            case TIME_STOP -> timeStop(sl, npc);
            case REALITY -> reality(sl, npc);
            case SUMMON -> summon(sl, npc, t);
            case REWIND -> rewind(sl, npc);
            case H_BEAM -> hogBeam(sl, npc, t);
            case H_TELEKINESIS -> hogTelekinesis(sl, npc, t);
            case H_SNAP -> hogSnap(sl, npc, t);
            case H_VOID -> hogVoid(sl, npc, t);
            case H_STORM -> hogStorm(sl, npc, t);
            case H_SPEED -> hogSpeed(sl, npc);
            case H_REALITY -> hogReality(sl, npc);
            case H_TIME -> hogTime(sl, npc);
            default -> end();
        }
    }

    // ------------------------------------------------------------------ powers

    private void beam(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        final int charge = 24;
        Vec3 eye = npc.getEyePosition();
        Vec3 want = t.getEyePosition().subtract(eye).normalize();
        if (abilityTick == 0) {
            aim = want;
            play(sl, npc, SoundEvents.WARDEN_SONIC_CHARGE, 6.0F, 0.6F);
        }
        if (abilityTick < charge) {
            aim = want;
            sl.sendParticles(RED, eye.x + aim.x, eye.y + aim.y, eye.z + aim.z, 6, 0.6, 0.6, 0.6, 0.0);
        } else {
            if (abilityTick == charge) {
                play(sl, npc, SoundEvents.WARDEN_SONIC_BOOM, 8.0F, 0.5F);
            }
            aim = aim.lerp(want, 0.07D).normalize();
            Vec3 end = eye.add(aim.scale(48.0D));
            BlockHitResult hit = sl.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc));
            Vec3 stop = hit.getType() == HitResult.Type.MISS ? end : hit.getLocation();
            double len = eye.distanceTo(stop);
            for (double d = 1.0D; d < len; d += 0.9D) {
                Vec3 q = eye.add(aim.scale(d));
                sl.sendParticles(RED, q.x, q.y, q.z, 1, 0.06, 0.06, 0.06, 0.0);
            }
            if (abilityTick % 5 == 0) {
                for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, new AABB(eye, stop).inflate(2.0D), x -> hostile(npc, x))) {
                    if (segmentDistance(e.getBoundingBox().getCenter(), eye, stop) <= 1.5D + e.getBbWidth() / 2.0D) {
                        e.hurt(sl.damageSources().indirectMagic(npc, npc), scaled(12.0F));
                        e.setSecondsOnFire(6);
                    }
                }
            }
            if (abilityTick % 8 == 0) {
                explode(sl, npc, stop.x, stop.y, stop.z, 2.5F, true);
            }
        }
        if (abilityTick >= charge + 40) {
            end();
        }
    }

    private void sunfall(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        final int fall = 60;
        if (abilityTick == 0) {
            sun = sl.isDay();
            marks.add(t.position());
            for (int i = 0; i < 2; i++) {
                marks.add(t.position().add((rng.nextDouble() - 0.5D) * 14.0D, 0.0D, (rng.nextDouble() - 0.5D) * 14.0D));
            }
            play(sl, npc, SoundEvents.BEACON_ACTIVATE, 8.0F, 0.5F);
        }
        DustParticleOptions dust = sun ? SUN : MOON;
        ParticleOptions core = sun ? ParticleTypes.FLAME : ParticleTypes.SOUL_FIRE_FLAME;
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
                explode(sl, npc, m.x, m.y, m.z, sun ? 6.0F : 5.0F, sun);
                blast(sl, npc, m, 10.0D, scaled(50.0F), 2.2D);
                if (!sun) {
                    for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, new AABB(m, m).inflate(10.0D), x -> hostile(npc, x))) {
                        e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 100, 0));
                    }
                }
            }
            play(sl, npc, SoundEvents.GENERIC_EXPLODE, 10.0F, 0.4F);
        }
        if (abilityTick >= fall + 6) {
            end();
        }
    }

    private void lightning(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        int wave = abilityTick / 20;
        int w = abilityTick % 20;
        if (wave >= 3) {
            end();
            return;
        }
        if (w == 0) {
            marks.clear();
            marks.add(t.position().add(t.getDeltaMovement().scale(10.0D)));
            for (int i = 0; i < 5; i++) {
                marks.add(t.position().add((rng.nextDouble() - 0.5D) * 16.0D, 0.0D, (rng.nextDouble() - 0.5D) * 16.0D));
            }
            play(sl, npc, SoundEvents.LIGHTNING_BOLT_THUNDER, 4.0F, 1.4F);
        }
        if (w < 14) {
            if (w % 3 == 0) {
                for (Vec3 m : marks) {
                    for (int i = 0; i < 12; i++) {
                        double a = i / 12.0D * Math.PI * 2.0D;
                        sl.sendParticles(BOLT, m.x + Math.cos(a) * 3.0D, m.y + 0.2D, m.z + Math.sin(a) * 3.0D, 1, 0, 0, 0, 0);
                    }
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

    private void timeStop(ServerLevel sl, ServerPlayer npc) {
        if (abilityTick == 0) {
            frozen.clear();
            frozen.addAll(sl.getEntitiesOfClass(ServerPlayer.class, npc.getBoundingBox().inflate(48.0D),
                    p -> p != npc && !p.isCreative() && !p.isSpectator() && p.isAlive()));
            if (frozen.isEmpty()) {
                end();
                return;
            }
            play(sl, npc, SoundEvents.ELDER_GUARDIAN_CURSE, 10.0F, 0.4F);
            for (ServerPlayer p : frozen) {
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 70, 9, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 70, 9, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 70, 9, false, false));
            }
        }
        sl.sendParticles(ParticleTypes.REVERSE_PORTAL, npc.getX(), npc.getY() + 3, npc.getZ(), 40, 6, 4, 6, 0.1);
        if (abilityTick < 55) {
            for (ServerPlayer p : frozen) {
                double vy = p.onGround() ? 0.0D : Math.min(0.0D, p.getDeltaMovement().y);
                p.setDeltaMovement(0.0D, vy, 0.0D);
                p.hurtMarked = true;
                p.setSprinting(false);
            }
        }
        if (abilityTick == 55) {
            for (ServerPlayer p : frozen) {
                if (!p.isAlive()) {
                    continue;
                }
                p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                p.removeEffect(MobEffects.WEAKNESS);
                p.removeEffect(MobEffects.DIG_SLOWDOWN);
                p.hurt(sl.damageSources().indirectMagic(npc, npc), scaled(40.0F));
                Vec3 push = p.position().subtract(npc.position()).multiply(1, 0, 1).normalize();
                p.setDeltaMovement(push.x * 3.5D, 1.4D, push.z * 3.5D);
                p.hurtMarked = true;
            }
            play(sl, npc, SoundEvents.GENERIC_EXPLODE, 8.0F, 0.6F);
            end();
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

    private void reality(ServerLevel sl, ServerPlayer npc) {
        if (abilityTick == 0) {
            play(sl, npc, SoundEvents.END_PORTAL_SPAWN, 8.0F, 0.6F);
            for (ServerPlayer p : sl.getEntitiesOfClass(ServerPlayer.class, npc.getBoundingBox().inflate(28.0D),
                    pl -> pl != npc && !pl.isCreative() && !pl.isSpectator())) {
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 160, 0));
                p.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 0));
            }
        }
        sl.sendParticles(ParticleTypes.REVERSE_PORTAL, npc.getX(), npc.getY() + 1, npc.getZ(), 30, 8, 2, 8, 0.2);
        if (canGrief(sl, npc) && FuryGolemConfig.REALITY_WARP.get()) {
            double maxR = Math.min(20.0D, 4.0D + abilityTick * 0.3D);
            for (int i = 0; i < 40; i++) {
                double a = rng.nextDouble() * Math.PI * 2.0D;
                double r = 2.0D + rng.nextDouble() * maxR;
                BlockPos col = BlockPos.containing(npc.getX() + Math.cos(a) * r, npc.getY(), npc.getZ() + Math.sin(a) * r);
                BlockPos top = sl.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col).below();
                if (Math.abs(top.getY() - npc.getY()) <= 8.0D) {
                    warp(sl, top);
                }
            }
        }
        if (abilityTick >= 70) {
            end();
        }
    }

    private void warp(ServerLevel sl, BlockPos pos) {
        BlockState state = sl.getBlockState(pos);
        if (state.isAir() || state.hasBlockEntity() || state.is(BlockTags.WITHER_IMMUNE)
                || !state.getFluidState().isEmpty() || state.getDestroySpeed(sl, pos) < 0.0F) {
            return;
        }
        double r = rng.nextDouble();
        Block block = r < 0.42D ? Blocks.NETHERRACK
                : r < 0.68D ? Blocks.MAGMA_BLOCK
                : r < 0.85D ? Blocks.BLACKSTONE
                : r < 0.94D ? Blocks.CRYING_OBSIDIAN
                : Blocks.SOUL_SAND;
        sl.setBlock(pos, block.defaultBlockState(), 3);
        if (block == Blocks.NETHERRACK && sl.isEmptyBlock(pos.above()) && rng.nextInt(4) == 0) {
            sl.setBlock(pos.above(), Blocks.FIRE.defaultBlockState(), 3);
        }
    }

    private void summon(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        if (abilityTick == 0) {
            play(sl, npc, SoundEvents.EVOKER_PREPARE_SUMMON, 8.0F, 0.5F);
        }
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, npc.getX(), npc.getY() + 3, npc.getZ(), 12, 2.0, 2.5, 2.0, 0.03);
        if (abilityTick == 25) {
            int count = phase == 2 ? 3 : 5;
            for (int i = 0; i < count; i++) {
                Vex vex = EntityType.VEX.create(sl);
                if (vex == null) {
                    continue;
                }
                BlockPos at = npc.blockPosition().offset(rng.nextInt(9) - 4, 3 + rng.nextInt(3), rng.nextInt(9) - 4);
                vex.moveTo(at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D, rng.nextFloat() * 360.0F, 0.0F);
                vex.setBoundOrigin(npc.blockPosition());
                vex.setLimitedLife(20 * 45);
                vex.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40.0D);
                vex.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(14.0D);
                vex.setHealth(40.0F);
                vex.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                vex.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
                vex.getPersistentData().putBoolean(GodhoodLink.MINION_TAG, true);
                sl.addFreshEntity(vex);
                vex.setTarget(t);
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, vex.getX(), vex.getY() + 0.5, vex.getZ(), 20, 0.4, 0.4, 0.4, 0.05);
            }
            play(sl, npc, SoundEvents.EVOKER_CAST_SPELL, 8.0F, 0.5F);
        }
        if (abilityTick >= 40) {
            end();
        }
    }

    private int countMinions(ServerLevel sl, ServerPlayer npc) {
        return sl.getEntitiesOfClass(Vex.class, npc.getBoundingBox().inflate(48.0D),
                v -> v.getPersistentData().getBoolean(GodhoodLink.MINION_TAG) && v.isAlive()).size();
    }

    private void rewind(ServerLevel sl, ServerPlayer npc) {
        if (abilityTick == 0) {
            rewindPos = posHistory[historyIdx];
            rewindHp = hpHistory[historyIdx];
            if (rewindPos == null) {
                rewindCooldown = 200;
                end();
                return;
            }
            play(sl, npc, SoundEvents.BEACON_DEACTIVATE, 8.0F, 0.5F);
        }
        double a = abilityTick * 0.6D;
        for (int i = 0; i < 3; i++) {
            double aa = a + i * Math.PI * 2.0D / 3.0D;
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL, npc.getX() + Math.cos(aa) * 2.5D, npc.getY() + abilityTick * 0.2D,
                    npc.getZ() + Math.sin(aa) * 2.5D, 3, 0.1, 0.1, 0.1, 0.0);
        }
        if (abilityTick == 20) {
            npc.teleportTo(rewindPos.x, rewindPos.y, rewindPos.z);
            float healed = Math.min(rewindHp, npc.getHealth() + npc.getMaxHealth() * 0.15F);
            npc.setHealth(Math.min(npc.getMaxHealth(), Math.max(npc.getHealth(), healed)));
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, npc.getX(), npc.getY() + 1, npc.getZ(), 1, 0, 0, 0, 0);
            blast(sl, npc, npc.position(), 10.0D, scaled(15.0F), 2.0D);
            rewindCooldown = 20 * 40;
            end();
        }
    }

    // ------------------------------------------------------------------ REAL Hand of God powers
    // These call the Hand of God mod itself (see HandOfGodLink). Only offered when it is installed.

    private void cleanupHog() {
        ServerPlayer npc = npcRef;
        if (npc == null || !HandOfGodLink.isLoaded()) {
            return;
        }
        switch (ability) {
            case H_BEAM -> HandOfGodLink.laser(npc, 1);
            case H_TELEKINESIS -> HandOfGodLink.telekinesis(npc, 1, 0);
            case H_STORM -> HandOfGodLink.storm(npc, 2, false, 0, Vec3.ZERO);
            case H_SPEED -> {
                if (HandOfGodLink.speedActive(npc)) {
                    HandOfGodLink.speedToggle(npc);
                }
            }
            case H_REALITY -> {
                if (abilityTick < 56) {
                    HandOfGodLink.reality(npc, 2);
                }
            }
            default -> {
            }
        }
    }

    private void face(ServerPlayer npc, LivingEntity t) {
        npc.lookAt(EntityAnchorArgument.Anchor.EYES, t.getEyePosition());
    }

    private void warn(ServerLevel sl, ServerPlayer npc, LivingEntity t, SoundEvent sound) {
        if (abilityTick == 0) {
            play(sl, npc, sound, 8.0F, 0.6F);
            t.addEffect(new MobEffectInstance(MobEffects.GLOWING, 40, 0, false, false));
        }
        sl.sendParticles(RED, t.getX(), t.getY() + 1.0D, t.getZ(), 6, 0.5, 1.0, 0.5, 0.0);
    }

    /** Heat Vision. */
    private void hogBeam(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        face(npc, t);
        warn(sl, npc, t, SoundEvents.WARDEN_SONIC_CHARGE);
        if (abilityTick < 20) {
            Vec3 eye = npc.getEyePosition();
            sl.sendParticles(RED, eye.x, eye.y, eye.z, 6, 0.5, 0.5, 0.5, 0.0);
        }
        if (abilityTick == 20) {
            if (HandOfGodLink.laserRefusal(npc) != null) {
                end();
                return;
            }
            HandOfGodLink.laser(npc, 0);
        }
        if (abilityTick >= 75) {
            end();
        }
    }

    /** Telekinesis: grab, hold, then throw, implode or tear apart. */
    private void hogTelekinesis(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        face(npc, t);
        if (abilityTick == 0) {
            if (!HandOfGodLink.canTelekinesis(npc, t)) {
                end();
                return;
            }
            HandOfGodLink.telekinesis(npc, 0, t.getId());
        }
        if (abilityTick == 12 && !HandOfGodLink.holding(npc)) {
            end();
            return;
        }
        if (abilityTick == 60) {
            int pick = rng.nextInt(phase >= 3 ? 3 : 2);
            HandOfGodLink.telekinesis(npc, pick == 0 ? 1 : pick == 1 ? 2 : 3, 0);
        }
        if (abilityTick > 60 && (!HandOfGodLink.holding(npc) || abilityTick > 160)) {
            end();
        }
    }

    /** Matter Manipulation: a snap turns the target to dust. */
    private void hogSnap(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        face(npc, t);
        warn(sl, npc, t, SoundEvents.ELDER_GUARDIAN_CURSE);
        if (abilityTick == 32) {
            if (HandOfGodLink.canMatter(npc, t)) {
                int near = sl.getEntitiesOfClass(ServerPlayer.class, npc.getBoundingBox().inflate(12.0D),
                        p -> p != npc && !p.isCreative() && !p.isSpectator()).size();
                HandOfGodLink.matter(npc, phase >= 3 && near >= 2, t.getId());
            }
        }
        if (abilityTick >= 45) {
            end();
        }
    }

    /** Void: a flash erases the target and burns its silhouette into the surfaces. */
    private void hogVoid(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        face(npc, t);
        warn(sl, npc, t, SoundEvents.WARDEN_SONIC_CHARGE);
        if (abilityTick == 32) {
            if (HandOfGodLink.canVoid(npc, t)) {
                HandOfGodLink.voidFlash(npc, false, t.getId(), HandOfGodLink.sunDirection(sl));
            }
        }
        if (abilityTick >= 45) {
            end();
        }
    }

    /** Electrokinesis: call down the storm, then throw bolts at the target. */
    private void hogStorm(ServerLevel sl, ServerPlayer npc, LivingEntity t) {
        if (abilityTick == 0) {
            if (HandOfGodLink.stormRefusal(npc) != null) {
                end();
                return;
            }
            stormBolts = 0;
            HandOfGodLink.storm(npc, 0, false, 0, Vec3.ZERO);
        }
        if (abilityTick > 0 && HandOfGodLink.stormCharged(npc)) {
            face(npc, t);
            if (abilityTick % 18 == 0 && stormBolts < 4) {
                Vec3 dir = t.getEyePosition().subtract(npc.getEyePosition()).normalize();
                HandOfGodLink.storm(npc, 1, phase >= 3, t.getId(), dir);
                stormBolts++;
            }
        }
        if (stormBolts >= 4 || abilityTick > 220) {
            end();
        }
    }

    /** Super Speed: everything around the golem slows to a crawl. */
    private void hogSpeed(ServerLevel sl, ServerPlayer npc) {
        if (abilityTick == 0 && HandOfGodLink.speedRefusal(npc) != null) {
            end();
            return;
        }
        if (abilityTick == 0) {
            HandOfGodLink.speedToggle(npc);
        }
        if (abilityTick >= 110) {
            end();
        }
    }

    /** Reality Manipulation: rewrites the biome, ground and plants in a wave. */
    private void hogReality(ServerLevel sl, ServerPlayer npc) {
        if (abilityTick < 55) {
            npc.setXRot(70.0F);
        }
        if (abilityTick == 0) {
            HandOfGodLink.reality(npc, 0);
        }
        if (abilityTick == 55) {
            HandOfGodLink.reality(npc, 1);
        }
        if (abilityTick >= 90) {
            end();
        }
    }

    /** Time Manipulation: drop a marker, later rewind the arena (and the golem) back to it. */
    private void hogTime(ServerLevel sl, ServerPlayer npc) {
        if (!hogMarked) {
            if (HandOfGodLink.timeMark(npc, 48) == null) {
                hogMarked = true;
                hogMarkAge = 0;
                hogMarkHp = npc.getHealth();
                play(sl, npc, SoundEvents.BEACON_ACTIVATE, 6.0F, 1.4F);
            }
        } else {
            if (HandOfGodLink.timeRewind(npc, "fury golem") == null) {
                play(sl, npc, SoundEvents.BEACON_DEACTIVATE, 8.0F, 0.5F);
            }
            hogMarked = false;
        }
        end();
    }

    // ------------------------------------------------------------------ helpers

    private float scaled(float base) {
        return (float) (base * (1.0D + 0.2D * (phase - 1)) * FuryGolemConfig.DAMAGE_MULTIPLIER.get());
    }

    private boolean hostile(ServerPlayer npc, LivingEntity e) {
        if (e == npc || !e.isAlive() || e.isSpectator() || GodhoodLink.isBoss(e)
                || e.getPersistentData().getBoolean(GodhoodLink.MINION_TAG)) {
            return false;
        }
        return !(e instanceof Player p && p.isCreative());
    }

    private boolean canGrief(ServerLevel sl, ServerPlayer npc) {
        return FuryGolemConfig.BLOCK_DAMAGE.get() && ForgeEventFactory.getMobGriefingEvent(sl, npc);
    }

    private void explode(ServerLevel sl, ServerPlayer npc, double x, double y, double z, float power, boolean fire) {
        boolean grief = canGrief(sl, npc);
        sl.explode(npc, x, y, z, power, fire && grief, grief ? Level.ExplosionInteraction.MOB : Level.ExplosionInteraction.NONE);
    }

    private void blast(ServerLevel sl, ServerPlayer npc, Vec3 centre, double radius, float damage, double knock) {
        for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, new AABB(centre, centre).inflate(radius), x -> hostile(npc, x))) {
            double d = e.position().distanceTo(centre);
            if (d > radius) {
                continue;
            }
            if (damage > 0.0F) {
                e.hurt(sl.damageSources().indirectMagic(npc, npc), damage * (float) (1.0D - (d / radius) * 0.6D));
            }
            Vec3 push = e.position().subtract(centre).multiply(1.0D, 0.0D, 1.0D).normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(push.x * knock, 0.8D, push.z * knock));
            e.hurtMarked = true;
        }
    }

    private void play(ServerLevel sl, ServerPlayer npc, SoundEvent sound, float volume, float pitch) {
        sl.playSound(null, npc.getX(), npc.getY(), npc.getZ(), sound, SoundSource.HOSTILE, volume, pitch);
    }

    private static double segmentDistance(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double len2 = ab.lengthSqr();
        if (len2 < 1.0E-6D) {
            return p.distanceTo(a);
        }
        double t = Math.max(0.0D, Math.min(1.0D, p.subtract(a).dot(ab) / len2));
        return p.distanceTo(a.add(ab.scale(t)));
    }
}
