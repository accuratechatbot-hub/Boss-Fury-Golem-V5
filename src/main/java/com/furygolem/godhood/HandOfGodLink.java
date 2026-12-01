package com.furygolem.godhood;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Calls the real Hand of God mod (modid hand_of_god) for the Fury Golem NPC through reflection.
 * Nothing is copied from that mod, and Fury Golem still loads when it is missing.
 *
 * Hand of God's powers run on the server from a ServerPlayer (the Godhood NPC is one), so the NPC just
 * calls the same server entry points the mod's network handlers call, skipping the unlock check.
 */
public final class HandOfGodLink {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String MOD_ID = "hand_of_god";

    private static final Map<String, String> CLASS_NAMES = Map.of(
            "laser", "handofgod.laser.Laser",
            "tk", "handofgod.telecinese.Telecinese",
            "matter", "handofgod.desintegracao.Desintegracao",
            "void", "handofgod.sombra.Sombras",
            "electro", "handofgod.eletro.Eletrocinese",
            "speed", "handofgod.tempo.CameraLenta",
            "reality", "handofgod.realidade.GestoRealidade",
            "time", "handofgod.tempo.Volta",
            "sun", "handofgod.servidor.GerenteSol");
    private static final Map<String, Class<?>> CLASSES = new HashMap<>();
    private static boolean broken;

    private static final Class<?>[] P = {ServerPlayer.class};
    private static final Class<?>[] P_ENTITY = {ServerPlayer.class, Entity.class};

    private HandOfGodLink() {
    }

    public static boolean isLoaded() {
        return !broken && ModList.get().isLoaded(MOD_ID);
    }

    private static Object call(String key, String method, Class<?>[] sig, Object... args) {
        if (broken) {
            return null;
        }
        try {
            Class<?> cls = CLASSES.get(key);
            if (cls == null) {
                cls = Class.forName(CLASS_NAMES.get(key));
                CLASSES.put(key, cls);
            }
            Method m = cls.getMethod(method, sig);
            return m.invoke(null, args);
        } catch (InvocationTargetException ex) {
            LOGGER.warn("Hand of God call {}.{} threw", key, method, ex.getCause());
            return null;
        } catch (ReflectiveOperationException | LinkageError ex) {
            LOGGER.error("Hand of God {}.{} could not be called, disabling Hand of God powers. Is the version 0.1.0?", key, method, ex);
            broken = true;
            return null;
        }
    }

    private static String refusal(String key, ServerPlayer p) {
        Object r = call(key, "motivoRecusa", P, p);
        return r instanceof String s ? s : (broken ? "unavailable" : null);
    }

    private static String badTarget(String key, ServerPlayer p, Entity e) {
        Object r = call(key, "alvoInvalido", P_ENTITY, p, e);
        return r instanceof String s ? s : (broken ? "unavailable" : null);
    }

    // ---- Heat Vision
    public static String laserRefusal(ServerPlayer p) {
        return refusal("laser", p);
    }

    public static void laser(ServerPlayer p, int action) {
        call("laser", "pedido", new Class<?>[]{ServerPlayer.class, byte.class}, p, (byte) action);
    }

    // ---- Telekinesis (0 grab, 1 release/throw, 2 implode, 3 tear apart)
    public static boolean canTelekinesis(ServerPlayer p, Entity target) {
        return refusal("tk", p) == null && badTarget("tk", p, target) == null;
    }

    public static void telekinesis(ServerPlayer p, int action, int targetId) {
        call("tk", "pedido", new Class<?>[]{ServerPlayer.class, byte.class, int.class}, p, (byte) action, targetId);
    }

    public static boolean holding(ServerPlayer p) {
        return Boolean.TRUE.equals(call("tk", "segurando", P, p));
    }

    // ---- Matter (dust snap): 0 single target, 1 area
    public static boolean canMatter(ServerPlayer p, Entity target) {
        return refusal("matter", p) == null && badTarget("matter", p, target) == null;
    }

    public static void matter(ServerPlayer p, boolean area, int targetId) {
        call("matter", "pedido", new Class<?>[]{ServerPlayer.class, byte.class, int.class}, p, (byte) (area ? 1 : 0), targetId);
    }

    // ---- Void (flash that erases a mob): 0 single, 1 cone
    public static boolean canVoid(ServerPlayer p, Entity target) {
        return refusal("void", p) == null && badTarget("void", p, target) == null;
    }

    public static void voidFlash(ServerPlayer p, boolean cone, int targetId, Vec3 sunDirection) {
        call("void", "pedido", new Class<?>[]{ServerPlayer.class, byte.class, int.class, Vec3.class},
                p, (byte) (cone ? 1 : 0), targetId, sunDirection);
    }

    public static Vec3 sunDirection(ServerLevel level) {
        Object r = call("sun", "direcaoSolVanilla", new Class<?>[]{ServerLevel.class}, level);
        return r instanceof Vec3 v ? v : new Vec3(0.0D, 1.0D, 0.0D);
    }

    // ---- Electrokinesis (0 summon storm, 1 bolt, 2 cancel, 3 dive)
    public static String stormRefusal(ServerPlayer p) {
        return refusal("electro", p);
    }

    public static void storm(ServerPlayer p, int action, boolean chain, int targetId, Vec3 direction) {
        call("electro", "pedido", new Class<?>[]{ServerPlayer.class, byte.class, boolean.class, int.class, Vec3.class},
                p, (byte) action, chain, targetId, direction);
    }

    public static boolean stormCharged(ServerPlayer p) {
        return Boolean.TRUE.equals(call("electro", "carregado", P, p));
    }

    // ---- Super Speed (toggle)
    public static String speedRefusal(ServerPlayer p) {
        return refusal("speed", p);
    }

    public static void speedToggle(ServerPlayer p) {
        call("speed", "tecla", P, p);
    }

    public static boolean speedActive(ServerPlayer p) {
        return Boolean.TRUE.equals(call("speed", "ativa", P, p));
    }

    // ---- Reality (0 charge, 1 release, 2 cancel)
    public static void reality(ServerPlayer p, int action) {
        call("reality", "receber", new Class<?>[]{ServerPlayer.class, byte.class}, p, (byte) action);
    }

    // ---- Time: drop a marker, later rewind to it
    /** @return null on success, otherwise the refusal reason. */
    public static String timeMark(ServerPlayer p, int radius) {
        Object r = call("time", "marcar", new Class<?>[]{ServerPlayer.class, int.class}, p, radius);
        return r instanceof String s ? s : (broken ? "unavailable" : null);
    }

    /** @return null on success, otherwise the refusal reason. */
    public static String timeRewind(ServerPlayer p, String reason) {
        Object r = call("time", "rebobinar", new Class<?>[]{ServerPlayer.class, String.class}, p, reason);
        return r instanceof String s ? s : (broken ? "unavailable" : null);
    }
}
