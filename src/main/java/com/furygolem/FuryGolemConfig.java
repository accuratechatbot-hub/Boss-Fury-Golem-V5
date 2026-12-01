package com.furygolem;

import net.minecraftforge.common.ForgeConfigSpec;

public final class FuryGolemConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue BLOCK_DAMAGE;
    public static final ForgeConfigSpec.BooleanValue REALITY_WARP;
    public static final ForgeConfigSpec.BooleanValue SUMMON_MINIONS;
    public static final ForgeConfigSpec.DoubleValue MAX_DAMAGE_PER_HIT;
    public static final ForgeConfigSpec.DoubleValue DAMAGE_MULTIPLIER;

    // Godhood NPC boss (requires GodhoodCore)
    public static final ForgeConfigSpec.ConfigValue<String> GODHOOD_SKIN;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_SCALE;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_BASE_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_DAMAGE_REDUCTION;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_MIN_HIT;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_REGEN;
    public static final ForgeConfigSpec.IntValue GODHOOD_INTELLIGENCE;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_FLY_SPEED;
    public static final ForgeConfigSpec.DoubleValue GODHOOD_THROTTLE;
    public static final ForgeConfigSpec.BooleanValue HOG_POWERS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("fury_golem");
        BLOCK_DAMAGE = b.comment("Allow the Fury Golem's explosions and beams to destroy blocks (still requires the mobGriefing gamerule).")
                .define("blockDamage", true);
        REALITY_WARP = b.comment("Allow Reality Warp to rewrite the terrain into magma, netherrack and blackstone (requires blockDamage and mobGriefing).")
                .define("realityWarp", true);
        SUMMON_MINIONS = b.comment("Allow the Fury Golem to summon its Parademon (Vex) horde.")
                .define("summonMinions", true);
        MAX_DAMAGE_PER_HIT = b.comment("The most raw damage the Fury Golem can take from a single hit. Stops one-shot weapons.")
                .defineInRange("maxDamagePerHit", 60.0D, 1.0D, 100000.0D);
        DAMAGE_MULTIPLIER = b.comment("Multiplier on every ability's damage. 1.0 is default, 0.5 is easier, 2.0 is brutal.")
                .defineInRange("damageMultiplier", 1.0D, 0.0D, 100.0D);
        b.pop();

        b.push("godhood_boss");
        GODHOOD_SKIN = b.comment("GodhoodCore skin name (a png in .minecraft/viltrumitetextures/skins on every client, without .png). 'fury_golem' is included in the repo's extras folder.")
                .define("skin", "skin_viltrumite_1");
        GODHOOD_SCALE = b.comment("Body scale of the Godhood Fury Golem.")
                .defineInRange("scale", 2.2D, 0.5D, 6.0D);
        GODHOOD_BASE_DAMAGE = b.comment("GodhoodCore base damage (punches, chop, barrage scale from this). Grows 1.4x / 1.9x in phase 2 / 3.")
                .defineInRange("baseDamage", 60.0D, 1.0D, 10000.0D);
        GODHOOD_DAMAGE_REDUCTION = b.comment("GodhoodCore damage reduction in percent. Lower is easier to kill. (Old 'damageReduction' key defaulted to 90 and made the boss nearly unkillable, so this is a new key.)")
                .defineInRange("damageReductionPercent", 0.0D, 0.0D, 90.0D);
        GODHOOD_MIN_HIT = b.comment("Every hit on the Godhood Fury Golem deals at least this much damage, so weak weapons still make the boss bar move.")
                .defineInRange("minDamagePerHit", 6.0D, 0.0D, 1000.0D);
        GODHOOD_REGEN = b.comment("HP regenerated per second, only while nobody has hit him for 5 seconds. 0 disables.")
                .defineInRange("regenPerSecond", 1.0D, 0.0D, 100.0D);
        GODHOOD_INTELLIGENCE = b.comment("GodhoodCore NPC intelligence. Above 1 unlocks grab combos and smarter fighting.")
                .defineInRange("intelligence", 5, 1, 10);
        GODHOOD_FLY_SPEED = b.comment("Maximum flight speed.")
                .defineInRange("maxFlightSpeed", 12.0D, 1.0D, 100.0D);
        GODHOOD_THROTTLE = b.comment("Flight throttle acceleration.")
                .defineInRange("throttle", 0.02D, 0.001D, 1.0D);
        HOG_POWERS = b.comment("Use the real Hand of God mod's powers (heat vision, telekinesis, matter, void, storm, speed, reality, time) when it is installed.")
                .define("handOfGodPowers", true);
        b.pop();

        SPEC = b.build();
    }

    private FuryGolemConfig() {
    }
}
