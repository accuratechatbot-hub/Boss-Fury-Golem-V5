package com.furygolem.registry;

import com.furygolem.FuryGolemMod;
import com.furygolem.entity.FuryGolem;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, FuryGolemMod.MOD_ID);

    public static final RegistryObject<EntityType<FuryGolem>> FURY_GOLEM = ENTITIES.register("fury_golem",
            () -> EntityType.Builder.of(FuryGolem::new, MobCategory.MONSTER)
                    .sized(3.0F, 6.0F)
                    .fireImmune()
                    .clientTrackingRange(16)
                    .build(FuryGolemMod.MOD_ID + ":fury_golem"));

    private ModEntities() {
    }
}
