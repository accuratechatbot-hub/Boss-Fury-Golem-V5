package com.furygolem.godhood;

import com.furygolem.FuryGolemConfig;
import com.furygolem.FuryGolemMod;
import com.furygolem.registry.ModItems;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Keeps every living Godhood Fury Golem ticking, protected and rewarded. */
@Mod.EventBusSubscriber(modid = FuryGolemMod.MOD_ID)
public final class GodhoodBossEvents {
    private static final Map<UUID, BossState> BOSSES = new HashMap<>();

    private GodhoodBossEvents() {
    }

    static void register(ServerLevel level, ServerPlayer npc) {
        BOSSES.put(npc.getUUID(), new BossState(level.dimension(), npc.getUUID()));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || BOSSES.isEmpty()) {
            return;
        }
        Iterator<BossState> it = BOSSES.values().iterator();
        while (it.hasNext()) {
            BossState state = it.next();
            ServerLevel level = event.getServer().getLevel(state.dimension());
            ServerPlayer npc = level == null ? null : level.getEntity(state.id()) instanceof ServerPlayer p ? p : null;
            if (npc == null || npc.isRemoved()) {
                state.dispose();
                it.remove();
                continue;
            }
            if (npc.isDeadOrDying()) {
                continue;
            }
            state.tick(level, npc);
        }
    }

    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        BossState state = BOSSES.get(event.getEntity().getUUID());
        if (state != null && state.isInvulnerable() && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        BossState hurtState = BOSSES.get(event.getEntity().getUUID());
        if (hurtState == null) {
            return;
        }
        var source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.WITHER)
                || source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.FLY_INTO_WALL)
                || source.getEntity() == event.getEntity()
                || (source.getEntity() != null && source.getEntity().getPersistentData().getBoolean(GodhoodLink.MINION_TAG))) {
            event.setCanceled(true);
            return;
        }
        float amt = Math.max(event.getAmount(), (float) FuryGolemConfig.GODHOOD_MIN_HIT.get().doubleValue());
        event.setAmount(Math.min(amt, (float) FuryGolemConfig.MAX_DAMAGE_PER_HIT.get().doubleValue()));
        hurtState.noteHit();
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        BossState state = BOSSES.remove(event.getEntity().getUUID());
        if (state == null || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        state.dispose();
        Vec3 p = event.getEntity().position();
        level.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("The Fury Golem has fallen.").withStyle(net.minecraft.ChatFormatting.DARK_RED), false);
        drop(level, p, new ItemStack(ModItems.FURY_CORE.get()));
        drop(level, p, new ItemStack(Items.NETHER_STAR, 2 + level.random.nextInt(3)));
        drop(level, p, new ItemStack(Items.NETHERITE_INGOT, 4 + level.random.nextInt(6)));
        drop(level, p, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 2 + level.random.nextInt(4)));
        drop(level, p, new ItemStack(Items.DIAMOND_BLOCK, 4 + level.random.nextInt(9)));
        drop(level, p, new ItemStack(Items.TOTEM_OF_UNDYING));
        ExperienceOrb.award(level, p, 12000);
    }

    private static void drop(ServerLevel level, Vec3 p, ItemStack stack) {
        ItemEntity item = new ItemEntity(level, p.x, p.y + 1.0D, p.z, stack);
        item.setDeltaMovement((level.random.nextDouble() - 0.5D) * 0.3D, 0.4D, (level.random.nextDouble() - 0.5D) * 0.3D);
        item.setUnlimitedLifetime();
        level.addFreshEntity(item);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        BOSSES.values().forEach(BossState::dispose);
        BOSSES.clear();
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("furygolem")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("summon")
                        .executes(ctx -> summon(ctx.getSource(), ctx.getSource().getPosition()))
                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                .executes(ctx -> summon(ctx.getSource(), Vec3Argument.getVec3(ctx, "pos")))))
                .then(Commands.literal("killall").executes(ctx -> {
                    int n = 0;
                    for (BossState state : BOSSES.values().toArray(new BossState[0])) {
                        ServerLevel level = ctx.getSource().getServer().getLevel(state.dimension());
                        if (level != null && level.getEntity(state.id()) != null) {
                            level.getEntity(state.id()).discard();
                            n++;
                        }
                    }
                    final int count = n;
                    ctx.getSource().sendSuccess(() -> Component.literal("Removed " + count + " Fury Golem(s)."), true);
                    return count;
                })));
    }

    private static int summon(CommandSourceStack source, Vec3 pos) {
        if (!GodhoodLink.isLoaded()) {
            source.sendFailure(Component.translatable("message.furygolem.need_godhood"));
            return 0;
        }
        boolean ok = GodhoodLink.spawn(source.getLevel(), pos, source.getRotation().y);
        if (!ok) {
            source.sendFailure(Component.literal("Could not create the Godhood NPC, check the log."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("The Fury Golem descends."), true);
        return 1;
    }
}
