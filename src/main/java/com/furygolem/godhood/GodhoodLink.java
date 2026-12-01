package com.furygolem.godhood;

import com.furygolem.FuryGolemConfig;
import com.mojang.logging.LogUtils;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Talks to GodhoodCore's real Godhood NPC (ViltrumiteFakePlayer) through reflection, so nothing from
 * that mod is copied or compiled in, and Fury Golem still loads when GodhoodCore is not installed.
 */
public final class GodhoodLink {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String CORE_MOD_ID = "viltrumitecore";
    public static final String BOSS_TAG = "furygolem_godhood_boss";
    public static final String MINION_TAG = "furygolem_minion";

    private static final String NPC_CLASS = "dev.baranhan.viltrumitecore.entity.ViltrumiteFakePlayer";
    private static final String STATS_CLASS = "dev.baranhan.viltrumitecore.util.ViltrumiteStatHolder";
    private static final String COSMETICS_CLASS = "dev.baranhan.viltrumitecore.util.ViltrumiteCosmeticsPlayer";

    private static Method getTargetMethod;

    private GodhoodLink() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(CORE_MOD_ID);
    }

    public static boolean isBoss(net.minecraft.world.entity.Entity e) {
        return e instanceof ServerPlayer && e.getPersistentData().getBoolean(BOSS_TAG);
    }

    /** Spawns the Fury Golem as a GodhoodCore NPC and registers it with the boss director. */
    public static boolean spawn(ServerLevel level, Vec3 pos, float yaw) {
        if (!isLoaded()) {
            return false;
        }
        try {
            MinecraftServer server = level.getServer();
            Class<?> npcClass = Class.forName(NPC_CLASS);
            Class<?> modeClass = Class.forName(NPC_CLASS + "$TargetMode");
            Object mode = Enum.valueOf(modeClass.asSubclass(Enum.class), "PLAYER_AGGRESSIVE");

            Constructor<?> ctor = npcClass.getConstructor(
                    MinecraftServer.class, ServerLevel.class, String.class,
                    float.class, int.class, modeClass,
                    float.class, float.class, float.class, float.class, float.class, float.class);

            Object created = ctor.newInstance(
                    server, level, "Fury Golem",
                    (float) FuryGolemConfig.GODHOOD_SCALE.get().doubleValue(),
                    FuryGolemConfig.GODHOOD_INTELLIGENCE.get(),
                    mode,
                    (float) FuryGolemConfig.GODHOOD_BASE_DAMAGE.get().doubleValue(),
                    0.0F,
                    (float) FuryGolemConfig.GODHOOD_DAMAGE_REDUCTION.get().doubleValue(),
                    1.0F,
                    (float) FuryGolemConfig.GODHOOD_FLY_SPEED.get().doubleValue(),
                    (float) FuryGolemConfig.GODHOOD_THROTTLE.get().doubleValue());

            ServerPlayer npc = (ServerPlayer) created;
            npc.setPos(pos.x, pos.y, pos.z);
            npc.setYRot(yaw);
            npc.yHeadRot = yaw;

            applyCosmetics(npc);

            npc.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024.0D);
            npc.getAttribute(Attributes.ARMOR).setBaseValue(0.0D);
            npc.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0.0D);
            npc.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0D);
            npc.setHealth(1024.0F);
            npc.getPersistentData().putBoolean(BOSS_TAG, true);

            server.getPlayerList().broadcastAll(
                    new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, npc));
            level.addFreshEntity(npc);

            GodhoodBossEvents.register(level, npc);
            return true;
        } catch (ReflectiveOperationException | ClassCastException | LinkageError ex) {
            LOGGER.error("Fury Golem could not create the GodhoodCore NPC. Is GodhoodCore 1.10.x installed?", ex);
            return false;
        }
    }

    private static void applyCosmetics(ServerPlayer npc) throws ReflectiveOperationException {
        Class<?> cosmetics = Class.forName(COSMETICS_CLASS);
        if (cosmetics.isInstance(npc)) {
            cosmetics.getMethod("setViltrumiteSkin", String.class).invoke(npc, FuryGolemConfig.GODHOOD_SKIN.get());
            cosmetics.getMethod("setViltrumiteCape", String.class).invoke(npc, "");
            cosmetics.getMethod("setViltrumiteModel", String.class).invoke(npc, "default");
        }
    }

    /** Raises or lowers the NPC's punch damage as the fight escalates. */
    public static void setBaseDamage(ServerPlayer npc, float value) {
        try {
            Class<?> stats = Class.forName(STATS_CLASS);
            if (stats.isInstance(npc)) {
                stats.getMethod("setBaseDamage", float.class).invoke(npc, value);
            }
        } catch (ReflectiveOperationException | LinkageError ex) {
            LOGGER.warn("Could not update Godhood base damage", ex);
        }
    }

    /** The target the Godhood AI is currently fighting, or null. */
    public static LivingEntity getTarget(ServerPlayer npc) {
        try {
            if (getTargetMethod == null) {
                getTargetMethod = Class.forName(NPC_CLASS).getMethod("getTarget");
            }
            if (getTargetMethod.getDeclaringClass().isInstance(npc)) {
                return (LivingEntity) getTargetMethod.invoke(npc);
            }
        } catch (ReflectiveOperationException | LinkageError ex) {
            LOGGER.warn("Could not read Godhood NPC target", ex);
        }
        return null;
    }
}
