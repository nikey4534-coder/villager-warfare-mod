package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import com.villagerwarfare.entity.infantry.ShotgunVillagerEntity;
import com.villagerwarfare.entity.mech.BastionMechEntity;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import com.villagerwarfare.entity.projectile.BaseShellEntity;
import com.villagerwarfare.entity.projectile.GuidedMissileEntity;
import com.villagerwarfare.entity.turret.CannonTurretEntity;
import com.villagerwarfare.entity.turret.QuadMgTurretEntity;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, VillagerWarfareMod.MOD_ID);

    public static final Supplier<EntityType<BaseShellEntity>> BASE_SHELL = ENTITIES.register(
            "base_shell",
            () -> EntityType.Builder.<BaseShellEntity>of(BaseShellEntity::new, MobCategory.MISC)
                    .sized(0.25F, 0.25F)
                    .clientTrackingRange(16)
                    .updateInterval(1)
                    .build("base_shell")
    );

    public static final Supplier<EntityType<GuidedMissileEntity>> GUIDED_MISSILE = ENTITIES.register(
            "guided_missile",
            () -> EntityType.Builder.<GuidedMissileEntity>of(GuidedMissileEntity::new, MobCategory.MISC)
                    .sized(0.32F, 0.32F)
                    .clientTrackingRange(16)
                    .updateInterval(1)
                    .build("guided_missile")
    );

    public static final Supplier<EntityType<QuadMgTurretEntity>> QUAD_MG_TURRET = ENTITIES.register(
            "quad_mg_turret",
            () -> EntityType.Builder.of(QuadMgTurretEntity::new, MobCategory.CREATURE)
                    .sized(2.0F, 2.0F)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("quad_mg_turret")
    );

    public static final Supplier<EntityType<CannonTurretEntity>> CANNON_TURRET = ENTITIES.register(
            "cannon_turret",
            () -> EntityType.Builder.of(CannonTurretEntity::new, MobCategory.CREATURE)
                    .sized(3.0F, 4.0F)
                    .clientTrackingRange(14)
                    .updateInterval(2)
                    .build("cannon_turret")
    );

    public static final Supplier<EntityType<ShotgunVillagerEntity>> SHOTGUN_VILLAGER = ENTITIES.register(
            "shotgun_villager",
            () -> EntityType.Builder.of(ShotgunVillagerEntity::new, MobCategory.CREATURE)
                    .sized(0.65F, 1.95F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("shotgun_villager")
    );

    public static final Supplier<EntityType<ShieldVillagerEntity>> SHIELD_VILLAGER = ENTITIES.register(
            "shield_villager",
            () -> EntityType.Builder.of(ShieldVillagerEntity::new, MobCategory.CREATURE)
                    .sized(0.75F, 1.98F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("shield_villager")
    );

    public static final Supplier<EntityType<HeavyMechEntity>> HEAVY_MECH = ENTITIES.register(
            "heavy_mech",
            () -> EntityType.Builder.of(HeavyMechEntity::new, MobCategory.CREATURE)
                    .sized(1.55F, 2.95F)
                    .clientTrackingRange(14)
                    .updateInterval(2)
                    .build("heavy_mech")
    );

    public static final Supplier<EntityType<BastionMechEntity>> BASTION_MECH = ENTITIES.register(
            "bastion_mech",
            () -> EntityType.Builder.of(BastionMechEntity::new, MobCategory.CREATURE)
                    .sized(2.45F, 4.55F)
                    .clientTrackingRange(16)
                    .updateInterval(2)
                    .build("bastion_mech")
    );

    public static final Supplier<EntityType<MainBattleTankEntity>> MAIN_BATTLE_TANK = ENTITIES.register(
            "main_battle_tank",
            () -> EntityType.Builder.of(MainBattleTankEntity::new, MobCategory.CREATURE)
                    .sized(4.8F, 4.4F)
                    .clientTrackingRange(18)
                    .updateInterval(2)
                    .build("main_battle_tank")
    );

    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(QUAD_MG_TURRET.get(), QuadMgTurretEntity.createAttributes().build());
        event.put(CANNON_TURRET.get(), CannonTurretEntity.createAttributes().build());
        event.put(SHOTGUN_VILLAGER.get(), ShotgunVillagerEntity.createAttributes().build());
        event.put(SHIELD_VILLAGER.get(), ShieldVillagerEntity.createAttributes().build());
        event.put(HEAVY_MECH.get(), HeavyMechEntity.createAttributes().build());
        event.put(BASTION_MECH.get(), BastionMechEntity.createAttributes().build());
        event.put(MAIN_BATTLE_TANK.get(), MainBattleTankEntity.createAttributes().build());
    }

    private ModEntities() {
    }
}
