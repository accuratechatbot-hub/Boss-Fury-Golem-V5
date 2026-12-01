package com.furygolem;

import com.furygolem.registry.ModEntities;
import com.furygolem.registry.ModItems;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(FuryGolemMod.MOD_ID)
public class FuryGolemMod {
    public static final String MOD_ID = "furygolem";

    public FuryGolemMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ModEntities.ENTITIES.register(bus);
        ModItems.ITEMS.register(bus);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, FuryGolemConfig.SPEC);
    }
}
