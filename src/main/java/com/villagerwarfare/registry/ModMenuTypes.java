package com.villagerwarfare.registry;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.menu.MechModMenu;
import com.villagerwarfare.menu.WeaponModMenu;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenuTypes {
    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(Registries.MENU, VillagerWarfareMod.MOD_ID);

    public static final Supplier<MenuType<WeaponModMenu>> WEAPON_MOD_MENU = MENU_TYPES.register(
            "weapon_mod",
            () -> IMenuTypeExtension.create((windowId, inv, buf) -> new WeaponModMenu(windowId, inv, buf.readVarInt()))
    );

    public static final Supplier<MenuType<MechModMenu>> MECH_MOD_MENU = MENU_TYPES.register(
            "mech_mod",
            () -> IMenuTypeExtension.create((windowId, inv, buf) -> new MechModMenu(windowId, inv, buf.readVarInt()))
    );

    private ModMenuTypes() {
    }
}
